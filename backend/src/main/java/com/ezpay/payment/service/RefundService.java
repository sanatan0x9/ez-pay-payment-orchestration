package com.ezpay.payment.service;

import com.ezpay.admin.service.AuditService;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.util.MoneyFormat;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.payment.dto.RefundRequest;
import com.ezpay.payment.dto.RefundResponse;
import com.ezpay.payment.entity.Payment;
import com.ezpay.payment.entity.PaymentStatus;
import com.ezpay.payment.entity.Refund;
import com.ezpay.payment.entity.RefundStatus;
import com.ezpay.payment.repository.PaymentRepository;
import com.ezpay.payment.repository.RefundRepository;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.webhook.service.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class RefundService {

    private final PaymentRepository paymentRepository;
    private final RefundRepository refundRepository;
    private final PaymentStateMachine stateMachine;
    private final LedgerService ledgerService;
    private final IdempotencyService idempotencyService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final PaymentTraceService traceService;
    private final TransactionTemplate transactionTemplate;

    public ResponseEntity<String> refund(
            AuthPrincipal principal,
            UUID paymentId,
            String idempotencyKey,
            RefundRequest req
    ) {
        String endpoint = "POST /api/v1/payments/" + paymentId + "/refunds";
        var claim = idempotencyService.begin(principal.userId(), endpoint, idempotencyKey, req);
        if (claim.replay()) {
            return idempotencyService.buildResponse(claim);
        }
        try {
            RefundResponse resp = transactionTemplate.execute(status -> {
                Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
                if (!principal.isAdmin() && !Objects.equals(payment.getUserId(), principal.userId())) {
                    throw new ApiException(ErrorCode.FORBIDDEN, "You do not have permission to refund this payment");
                }
                if (payment.getStatus() != PaymentStatus.SUCCEEDED
                        && payment.getStatus() != PaymentStatus.PARTIALLY_REFUNDED) {
                    throw new ApiException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                            "Payment in status " + payment.getStatus() + " cannot be refunded");
                }

                long remaining = payment.getCapturedPaise() - payment.getRefundedPaise();
                if (req.amountPaise() > remaining) {
                    throw new ApiException(ErrorCode.REFUND_EXCEEDS_CAPTURED,
                            "Refund exceeds remaining refundable amount (" + MoneyFormat.formatInr(remaining) + ")");
                }

                long newRefundedPaise = payment.getRefundedPaise() + req.amountPaise();
                PaymentStatus nextStatus = (newRefundedPaise == payment.getCapturedPaise())
                        ? PaymentStatus.REFUNDED
                        : PaymentStatus.PARTIALLY_REFUNDED;
                stateMachine.assertTransition(payment.getStatus(), nextStatus);

                // Proportional fee unwind with exact zero-remainder on full refund
                long cumulativeFeeRefund = (newRefundedPaise == payment.getCapturedPaise())
                        ? payment.getFeePaise()
                        : (payment.getFeePaise() == 0 ? 0
                                : Math.floorDiv(Math.multiplyExact(newRefundedPaise, payment.getFeePaise()),
                                        payment.getCapturedPaise()));
                long feeRefundPaise = cumulativeFeeRefund - payment.getRefundedFeePaise();
                long settlementRefundPaise = req.amountPaise() - feeRefundPaise;

                List<PostingLine> lines = new ArrayList<>(3);
                if (settlementRefundPaise > 0) {
                    lines.add(new PostingLine(Wallet.SYSTEM_SETTLEMENT_ID, EntryDirection.DEBIT, settlementRefundPaise));
                }
                if (feeRefundPaise > 0) {
                    lines.add(new PostingLine(Wallet.SYSTEM_FEE_ID, EntryDirection.DEBIT, feeRefundPaise));
                }
                lines.add(new PostingLine(payment.getSourceWalletId(), EntryDirection.CREDIT, req.amountPaise()));

                UUID refundId = UUID.randomUUID();
                String reason = req.reason() != null && !req.reason().isBlank() ? req.reason().trim() : "Customer refund";

                JournalEntry journal = ledgerService.postJournal(
                        ReferenceType.REFUND,
                        refundId,
                        "Refund " + MoneyFormat.formatInr(req.amountPaise()) + " for payment " + paymentId,
                        principal.userId(),
                        lines
                );

                Refund refund = Refund.builder()
                        .id(refundId)
                        .paymentId(paymentId)
                        .requestedByUserId(principal.userId())
                        .amountPaise(req.amountPaise())
                        .feeRefundPaise(feeRefundPaise)
                        .settlementRefundPaise(settlementRefundPaise)
                        .reason(reason)
                        .status(RefundStatus.COMPLETED)
                        .journalEntryId(journal.getId())
                        .createdAt(Instant.now())
                        .build();
                refundRepository.save(refund);

                payment.setRefundedPaise(newRefundedPaise);
                payment.setRefundedFeePaise(cumulativeFeeRefund);
                payment.setStatus(nextStatus);
                payment.setUpdatedAt(Instant.now());
                paymentRepository.save(payment);

                Map<String, Object> evt = new LinkedHashMap<>();
                evt.put("refundId", refundId.toString());
                evt.put("paymentId", paymentId.toString());
                evt.put("amountPaise", req.amountPaise());
                evt.put("paymentStatus", nextStatus.name());
                evt.put("journalEntryId", journal.getId().toString());
                outboxService.enqueue("PAYMENT", paymentId, "REFUND_COMPLETED", evt);

                traceService.recordSpan(paymentId, payment.getCorrelationId(), "REFUND_COMPLETED",
                        nextStatus.name(), 1,
                        "Refunded " + MoneyFormat.formatInr(req.amountPaise())
                                + " (fee unwind=" + MoneyFormat.formatInr(feeRefundPaise) + ") journal=" + journal.getId(),
                        null);

                auditService.record(principal.userId(), principal.email(), "REFUND_COMPLETED",
                        "PAYMENT", paymentId.toString(),
                        "Refunded " + MoneyFormat.formatInr(req.amountPaise()) + " -> status " + nextStatus);

                RefundResponse r = new RefundResponse(
                        refund.getId(), refund.getPaymentId(), refund.getRequestedByUserId(),
                        refund.getAmountPaise(), refund.getFeeRefundPaise(), refund.getSettlementRefundPaise(),
                        refund.getReason(), refund.getStatus(), refund.getJournalEntryId(), refund.getCreatedAt()
                );
                idempotencyService.complete(claim.recordId(), 201, r);
                return r;
            });
            return idempotencyService.buildFreshResponse(201, resp);
        } catch (RuntimeException ex) {
            idempotencyService.release(claim.recordId());
            throw ex;
        }
    }
}
