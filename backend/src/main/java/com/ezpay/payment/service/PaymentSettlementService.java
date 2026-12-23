package com.ezpay.payment.service;

import com.ezpay.admin.service.AuditService;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.util.MoneyFormat;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.entity.Payment;
import com.ezpay.payment.entity.PaymentStatus;
import com.ezpay.payment.repository.GatewayConfigRepository;
import com.ezpay.payment.repository.PaymentRepository;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.webhook.service.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentSettlementService {

    private final PaymentRepository paymentRepository;
    private final GatewayConfigRepository gatewayConfigRepository;
    private final PaymentStateMachine stateMachine;
    private final LedgerService ledgerService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final PaymentTraceService traceService;

    @Transactional
    public Payment settleSucceeded(UUID paymentId, String gatewayCode, String gatewayReference, String source) {
        long start = System.currentTimeMillis();
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        stateMachine.assertTransition(payment.getStatus(), PaymentStatus.SUCCEEDED);

        int feeBps = gatewayConfigRepository.findById(gatewayCode)
                .map(GatewayConfig::getFeeBps)
                .orElse(150);
        // Exact integer arithmetic with half-up rounding in paise (no float/double!)
        long feePaise = Math.floorDiv(Math.addExact(Math.multiplyExact(payment.getAmountPaise(), feeBps), 5000L), 10000L);
        long merchantNetPaise = payment.getAmountPaise() - feePaise;

        List<PostingLine> lines = new ArrayList<>(3);
        lines.add(new PostingLine(Wallet.SYSTEM_ESCROW_ID, EntryDirection.DEBIT, payment.getAmountPaise()));
        if (merchantNetPaise > 0) {
            lines.add(new PostingLine(Wallet.SYSTEM_SETTLEMENT_ID, EntryDirection.CREDIT, merchantNetPaise));
        }
        if (feePaise > 0) {
            lines.add(new PostingLine(Wallet.SYSTEM_FEE_ID, EntryDirection.CREDIT, feePaise));
        }

        JournalEntry journal = ledgerService.postJournal(
                ReferenceType.PAYMENT_CAPTURE,
                payment.getId(),
                "Capture " + MoneyFormat.formatInr(payment.getAmountPaise()) + " via " + gatewayCode
                        + " (fee " + MoneyFormat.formatInr(feePaise) + ")",
                payment.getUserId(),
                lines
        );

        payment.setStatus(PaymentStatus.SUCCEEDED);
        payment.setSelectedGateway(gatewayCode);
        payment.setGatewayReference(gatewayReference);
        payment.setCapturedPaise(payment.getAmountPaise());
        payment.setFeePaise(feePaise);
        payment.setSettlementJournalId(journal.getId());
        payment.setFailureCode(null);
        payment.setFailureMessage(null);
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);

        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("paymentId", payment.getId().toString());
        evt.put("userId", payment.getUserId().toString());
        evt.put("amountPaise", payment.getAmountPaise());
        evt.put("feePaise", feePaise);
        evt.put("gatewayCode", gatewayCode);
        evt.put("gatewayReference", gatewayReference);
        evt.put("source", source);
        evt.put("journalEntryId", journal.getId().toString());
        outboxService.enqueue("PAYMENT", payment.getId(), "PAYMENT_SUCCEEDED", evt);

        traceService.recordSpan(payment.getId(), payment.getCorrelationId(),
                "WEBHOOK".equalsIgnoreCase(source) ? "WEBHOOK_SETTLED" : "LEDGER_SETTLEMENT",
                "SUCCEEDED",
                (int) Math.max(1, System.currentTimeMillis() - start),
                "DR SYSTEM_ESCROW / CR SYSTEM_SETTLEMENT + SYSTEM_FEE (" + MoneyFormat.formatInr(feePaise) + ") journal=" + journal.getId(),
                null);

        auditService.record(payment.getUserId(), null, "PAYMENT_SUCCEEDED",
                "PAYMENT", payment.getId().toString(),
                "Settled via " + gatewayCode + " (" + source + ") ref=" + gatewayReference);
        return payment;
    }

    @Transactional
    public Payment settleFailed(UUID paymentId, String gatewayCode, String failureCode, String failureMessage, String source) {
        Payment payment = paymentRepository.findByIdForUpdate(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        stateMachine.assertTransition(payment.getStatus(), PaymentStatus.FAILED);

        JournalEntry releaseJournal = ledgerService.postJournal(
                ReferenceType.PAYMENT_RELEASE,
                payment.getId(),
                "Release escrow " + MoneyFormat.formatInr(payment.getAmountPaise()) + " — " + failureCode,
                payment.getUserId(),
                List.of(
                        new PostingLine(Wallet.SYSTEM_ESCROW_ID, EntryDirection.DEBIT, payment.getAmountPaise()),
                        new PostingLine(payment.getSourceWalletId(), EntryDirection.CREDIT, payment.getAmountPaise())
                )
        );

        payment.setStatus(PaymentStatus.FAILED);
        payment.setSelectedGateway(gatewayCode);
        payment.setFailureCode(failureCode);
        payment.setFailureMessage(failureMessage != null && failureMessage.length() > 290
                ? failureMessage.substring(0, 290) : failureMessage);
        payment.setSettlementJournalId(releaseJournal.getId());
        payment.setUpdatedAt(Instant.now());
        paymentRepository.save(payment);

        Map<String, Object> evt = new LinkedHashMap<>();
        evt.put("paymentId", payment.getId().toString());
        evt.put("userId", payment.getUserId().toString());
        evt.put("amountPaise", payment.getAmountPaise());
        evt.put("gatewayCode", gatewayCode);
        evt.put("failureCode", failureCode);
        evt.put("source", source);
        evt.put("journalEntryId", releaseJournal.getId().toString());
        outboxService.enqueue("PAYMENT", payment.getId(), "PAYMENT_FAILED", evt);

        traceService.recordSpan(payment.getId(), payment.getCorrelationId(),
                "WEBHOOK".equalsIgnoreCase(source) ? "WEBHOOK_FAILED" : "LEDGER_RELEASE",
                "FAILED",
                1,
                "Released escrow back to userWallet journal=" + releaseJournal.getId(),
                failureCode + ": " + failureMessage);

        auditService.record(payment.getUserId(), null, "PAYMENT_FAILED",
                "PAYMENT", payment.getId().toString(),
                "Failed via " + gatewayCode + " (" + source + "): " + failureCode);
        return payment;
    }
}
