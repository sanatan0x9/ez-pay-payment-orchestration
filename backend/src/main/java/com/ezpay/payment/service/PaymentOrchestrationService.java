package com.ezpay.payment.service;

import com.ezpay.admin.service.AuditService;
import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.trace.TraceIdFilter;
import com.ezpay.common.util.MoneyFormat;
import com.ezpay.common.web.PageResponse;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.payment.dto.*;
import com.ezpay.payment.entity.*;
import com.ezpay.payment.gateway.*;
import com.ezpay.payment.repository.PaymentAttemptRepository;
import com.ezpay.payment.repository.PaymentRepository;
import com.ezpay.payment.repository.RefundRepository;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.entity.WalletType;
import com.ezpay.wallet.repository.WalletRepository;
import com.ezpay.wallet.service.WalletService;
import com.ezpay.webhook.service.OutboxService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
public class PaymentOrchestrationService {

    private final PaymentRepository paymentRepository;
    private final PaymentAttemptRepository attemptRepository;
    private final RefundRepository refundRepository;
    private final WalletRepository walletRepository;
    private final WalletService walletService;
    private final LedgerService ledgerService;
    private final PaymentStateMachine stateMachine;
    private final PaymentSettlementService settlementService;
    private final PaymentTraceService traceService;
    private final GatewayRouter gatewayRouter;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final IdempotencyService idempotencyService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final EzPayProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public ResponseEntity<String> initiatePayment(
            AuthPrincipal principal,
            String idempotencyKey,
            String chaosHeader,
            InitiatePaymentRequest req
    ) {
        long apiStartMs = System.currentTimeMillis();
        String requestId = MDC.get(TraceIdFilter.REQUEST_ID_KEY);
        String correlationId = MDC.get(TraceIdFilter.CORRELATION_ID_KEY);
        ChaosMode chaosOverride = parseChaosHeader(chaosHeader);

        String endpoint = "POST /api/v1/payments";
        Map<String, Object> hashBasis = new LinkedHashMap<>();
        hashBasis.put("request", req);
        hashBasis.put("chaosMode", chaosOverride != null ? chaosOverride.name() : "NONE");

        var claim = idempotencyService.begin(principal.userId(), endpoint, idempotencyKey, hashBasis);
        if (claim.replay()) {
            return idempotencyService.buildResponse(claim);
        }

        UUID createdPaymentId = null;
        try {
            // Phase 1: Smart routing decision + escrow reserve in DB tx
            GatewayRouter.RoutePlan plan = gatewayRouter.plan(req.paymentMethod(), req.preferredGateway());
            List<GatewayConfig> candidates = plan.candidates();
            if (candidates.isEmpty()) {
                throw new ApiException(ErrorCode.GATEWAY_UNAVAILABLE,
                        "No healthy payment gateways available for method " + req.paymentMethod());
            }

            RoutingDecision initialDecision = plan.decision();
            String routingJson = serializeDecision(initialDecision);

            Payment reserved = transactionTemplate.execute(status -> {
                List<Wallet> locked = walletRepository.findAllByIdInForUpdateOrdered(
                        List.of(Wallet.SYSTEM_ESCROW_ID, req.sourceWalletId()));
                Wallet wallet = locked.stream()
                        .filter(w -> w.getId().equals(req.sourceWalletId()))
                        .findFirst()
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Source wallet not found"));
                walletService.ensureCanAccess(principal, wallet);
                if (wallet.getWalletType() != WalletType.USER) {
                    throw new ApiException(ErrorCode.BAD_REQUEST, "Payments must be funded from a user wallet");
                }

                UUID paymentId = UUID.randomUUID();
                Instant now = Instant.now();

                long reserveStart = System.currentTimeMillis();
                JournalEntry reserveJournal = ledgerService.postJournal(
                        ReferenceType.PAYMENT_RESERVE,
                        paymentId,
                        "Reserve escrow " + MoneyFormat.formatInr(req.amountPaise()) + " for " + req.merchantName().trim(),
                        principal.userId(),
                        List.of(
                                new PostingLine(wallet.getId(), EntryDirection.DEBIT, req.amountPaise()),
                                new PostingLine(Wallet.SYSTEM_ESCROW_ID, EntryDirection.CREDIT, req.amountPaise())
                        )
                );

                stateMachine.assertTransition(PaymentStatus.INITIATED, PaymentStatus.PENDING_GATEWAY);
                Payment payment = Payment.builder()
                        .id(paymentId)
                        .merchantRef(req.merchantRef().trim())
                        .merchantName(req.merchantName().trim())
                        .userId(principal.userId())
                        .sourceWalletId(wallet.getId())
                        .amountPaise(req.amountPaise())
                        .capturedPaise(0L)
                        .refundedPaise(0L)
                        .feePaise(0L)
                        .refundedFeePaise(0L)
                        .currency("INR")
                        .paymentMethod(req.paymentMethod())
                        .upiVpa(req.upiVpa() != null && !req.upiVpa().isBlank() ? req.upiVpa().trim() : null)
                        .status(PaymentStatus.PENDING_GATEWAY)
                        .requestedChaosMode(chaosOverride != null ? chaosOverride.name() : null)
                        .reserveJournalId(reserveJournal.getId())
                        .correlationId(correlationId)
                        .requestId(requestId)
                        .routingDecision(routingJson)
                        .createdAt(now)
                        .updatedAt(now)
                        .build();
                paymentRepository.saveAndFlush(payment);

                traceService.recordSpan(paymentId, correlationId, "API_RECEIVED", "OK",
                        (int) Math.max(0, System.currentTimeMillis() - apiStartMs),
                        "POST /api/v1/payments method=" + req.paymentMethod() + " amount=" + MoneyFormat.formatInr(req.amountPaise()),
                        null);
                traceService.recordSpan(paymentId, correlationId, "IDEMPOTENCY_CHECK", "CLAIMED", 1,
                        "Key claimed in PostgreSQL (UNIQUE user_id, endpoint, idempotency_key)", null);
                traceService.recordSpan(paymentId, correlationId, "ROUTER_DECISION", "OK", 1,
                        initialDecision.reason(), null);
                traceService.recordSpan(paymentId, correlationId, "ESCROW_RESERVE", "OK",
                        (int) Math.max(1, System.currentTimeMillis() - reserveStart),
                        "DR userWallet / CR SYSTEM_ESCROW journal=" + reserveJournal.getId(), null);

                Map<String, Object> evt = new LinkedHashMap<>();
                evt.put("paymentId", paymentId.toString());
                evt.put("userId", principal.userId().toString());
                evt.put("amountPaise", req.amountPaise());
                evt.put("paymentMethod", req.paymentMethod().name());
                evt.put("merchantRef", payment.getMerchantRef());
                outboxService.enqueue("PAYMENT", paymentId, "PAYMENT_CREATED", evt);

                traceService.recordSpan(paymentId, correlationId, "OUTBOX_ENQUEUED", "OK", 0,
                        "PAYMENT_CREATED committed atomically (mode=" + properties.kafkaMode() + ")", null);

                auditService.record(principal.userId(), principal.email(), "PAYMENT_INITIATED",
                        "PAYMENT", paymentId.toString(),
                        "Reserved " + MoneyFormat.formatInr(req.amountPaise()) + " for " + payment.getMerchantName());
                return payment;
            });

            createdPaymentId = reserved.getId();

            // Phase 2 (NO DB lock held!): invoke gateway adapters with upstream idempotency token + safe failover
            GatewayResult finalResult = null;
            String lastGateway = candidates.get(0).getGatewayCode();
            boolean failoverAttempted = false;
            int attemptNum = 0;

            for (GatewayConfig candidate : candidates) {
                attemptNum++;
                if (attemptNum > 1) {
                    failoverAttempted = true;
                }
                lastGateway = candidate.getGatewayCode();
                PaymentGatewayAdapter adapter = gatewayRouter.adapterFor(candidate.getGatewayCode())
                        .orElseThrow(() -> new IllegalStateException("Missing adapter for " + candidate.getGatewayCode()));

                String gwIdemToken = "ezpay-pay-" + reserved.getId();
                ChaosMode effectiveOverride = (attemptNum == 1) ? chaosOverride : null;
                GatewayRequest gwReq = new GatewayRequest(
                        reserved.getId(),
                        reserved.getAmountPaise(),
                        reserved.getCurrency(),
                        reserved.getPaymentMethod(),
                        reserved.getUpiVpa(),
                        reserved.getMerchantRef(),
                        gwIdemToken,
                        candidate,
                        effectiveOverride
                );

                GatewayResult result = adapter.charge(gwReq);
                recordAttempt(reserved.getId(), attemptNum, gwIdemToken, result);
                finalResult = result;

                final int currentAttempt = attemptNum;
                transactionTemplate.executeWithoutResult(s -> traceService.recordSpan(
                        reserved.getId(),
                        correlationId,
                        "GATEWAY_ATTEMPT",
                        result.outcome().name(),
                        result.latencyMs(),
                        "Attempt #" + currentAttempt + " via " + candidate.getGatewayCode()
                                + " (idemKey=" + gwIdemToken + ")"
                                + (result.gatewayReference() != null ? " ref=" + result.gatewayReference() : ""),
                        result.errorCode() != null ? result.errorCode() + ": " + result.errorMessage() : null
                ));

                if (result.outcome() == GatewayOutcome.SUCCEEDED || result.outcome() == GatewayOutcome.PENDING) {
                    circuitBreakerRegistry.recordSuccess(candidate.getGatewayCode(), result.latencyMs());
                    break;
                }
                if (result.outcome() == GatewayOutcome.DECLINED || !result.retryable()) {
                    circuitBreakerRegistry.recordBusinessDecline(candidate.getGatewayCode());
                    break;
                }
                circuitBreakerRegistry.recordRetryableFailure(candidate.getGatewayCode(), result.latencyMs());
                log.warn("Payment {} failed on {} ({}), attempting failover if available [corr={}]",
                        reserved.getId(), candidate.getGatewayCode(), result.errorCode(), correlationId);
            }

            final GatewayResult outcome = finalResult;
            final String settledGateway = lastGateway;
            final UUID paymentId = createdPaymentId;
            final boolean didFailover = failoverAttempted;
            RoutingDecision finalDecision = new RoutingDecision(
                    settledGateway,
                    didFailover
                            ? initialDecision.reason() + " -> failed over to " + settledGateway
                            : initialDecision.reason(),
                    didFailover,
                    initialDecision.candidatesConsidered()
            );
            String finalRoutingJson = serializeDecision(finalDecision);

            // Phase 3: settle outcome + update routing decision + complete idempotency atomically
            PaymentResponse response = transactionTemplate.execute(status -> {
                if (outcome.outcome() == GatewayOutcome.SUCCEEDED) {
                    settlementService.settleSucceeded(paymentId, outcome.gatewayCode(), outcome.gatewayReference(), "SYNC_ORCHESTRATOR");
                } else if (outcome.outcome() == GatewayOutcome.PENDING) {
                    Payment p = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
                    p.setSelectedGateway(outcome.gatewayCode());
                    p.setGatewayReference(outcome.gatewayReference());
                    p.setRoutingDecision(finalRoutingJson);
                    p.setUpdatedAt(Instant.now());
                    paymentRepository.save(p);
                } else {
                    settlementService.settleFailed(
                            paymentId,
                            settledGateway,
                            outcome.errorCode() != null ? outcome.errorCode() : "GATEWAY_ERROR",
                            outcome.errorMessage() != null ? outcome.errorMessage() : "Payment failed across candidate gateways",
                            "SYNC_ORCHESTRATOR"
                    );
                }
                Payment refreshed = paymentRepository.findByIdForUpdate(paymentId).orElseThrow();
                refreshed.setRoutingDecision(finalRoutingJson);
                paymentRepository.save(refreshed);

                PaymentResponse full = loadPaymentResponse(paymentId);
                idempotencyService.complete(claim.recordId(), 201, full);
                return full;
            });

            return idempotencyService.buildFreshResponse(201, response);
        } catch (RuntimeException ex) {
            if (createdPaymentId != null) {
                try {
                    UUID pid = createdPaymentId;
                    transactionTemplate.executeWithoutResult(status -> {
                        Payment p = paymentRepository.findByIdForUpdate(pid).orElse(null);
                        if (p != null && p.getStatus() == PaymentStatus.PENDING_GATEWAY) {
                            settlementService.settleFailed(pid, "ORCHESTRATOR", "INTERNAL_ERROR",
                                    "Unexpected orchestration failure", "FAILSAFE");
                        }
                    });
                } catch (Exception releaseEx) {
                    log.error("Failed to release escrow for payment {}", createdPaymentId, releaseEx);
                }
            }
            idempotencyService.release(claim.recordId());
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public PaymentResponse getPayment(AuthPrincipal principal, UUID paymentId) {
        Payment p = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        if (!principal.isAdmin() && !Objects.equals(p.getUserId(), principal.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have permission to view this payment");
        }
        return toResponse(p,
                attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(paymentId),
                refundRepository.findByPaymentIdOrderByCreatedAtAsc(paymentId));
    }

    @Transactional(readOnly = true)
    public PaymentTraceResponse getTrace(AuthPrincipal principal, UUID paymentId) {
        Payment p = paymentRepository.findById(paymentId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        if (!principal.isAdmin() && !Objects.equals(p.getUserId(), principal.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have permission to view this payment trace");
        }
        return new PaymentTraceResponse(
                p.getId(),
                p.getCorrelationId(),
                p.getRequestId(),
                p.getStatus().name(),
                properties.kafkaMode(),
                deserializeDecision(p.getRoutingDecision()),
                traceService.getSpans(paymentId)
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> listPayments(AuthPrincipal principal, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        PageRequest pr = PageRequest.of(Math.max(page, 0), safeSize);
        Page<Payment> res = principal.isAdmin()
                ? paymentRepository.findAllByOrderByCreatedAtDesc(pr)
                : paymentRepository.findByUserIdOrderByCreatedAtDesc(principal.userId(), pr);
        return toPageResponse(res);
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> searchAdminPayments(String filter, String query, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        PageRequest pr = PageRequest.of(Math.max(page, 0), safeSize);
        List<PaymentStatus> statuses = switch (filter == null ? "ALL" : filter.trim().toUpperCase(Locale.ROOT)) {
            case "FAILED" -> List.of(PaymentStatus.FAILED);
            case "PENDING" -> List.of(PaymentStatus.INITIATED, PaymentStatus.PENDING_GATEWAY);
            case "REFUNDED" -> List.of(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED);
            case "SUCCEEDED" -> List.of(PaymentStatus.SUCCEEDED);
            default -> List.of();
        };
        boolean hasStatuses = !statuses.isEmpty();
        String q = (query == null || query.isBlank()) ? null : query.trim();
        Page<Payment> res = paymentRepository.searchAdmin(
                hasStatuses,
                hasStatuses ? statuses : List.of(PaymentStatus.SUCCEEDED),
                q,
                pr
        );
        return toPageResponse(res);
    }

    public PaymentResponse loadPaymentResponse(UUID paymentId) {
        Payment p = paymentRepository.findById(paymentId).orElseThrow();
        return toResponse(p,
                attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(paymentId),
                refundRepository.findByPaymentIdOrderByCreatedAtAsc(paymentId));
    }

    private PageResponse<PaymentResponse> toPageResponse(Page<Payment> res) {
        List<PaymentResponse> items = res.getContent().stream()
                .map(p -> toResponse(p,
                        attemptRepository.findByPaymentIdOrderByAttemptNumberAsc(p.getId()),
                        refundRepository.findByPaymentIdOrderByCreatedAtAsc(p.getId())))
                .toList();
        return new PageResponse<>(items, res.getNumber(), res.getSize(),
                res.getTotalElements(), res.getTotalPages());
    }

    private void recordAttempt(UUID paymentId, int attemptNumber, String gwIdemToken, GatewayResult result) {
        transactionTemplate.executeWithoutResult(status -> {
            AttemptStatus attemptStatus = switch (result.outcome()) {
                case SUCCEEDED -> AttemptStatus.SUCCEEDED;
                case PENDING -> AttemptStatus.PENDING;
                case RETRYABLE_FAILURE -> AttemptStatus.RETRYABLE_FAILURE;
                case DECLINED -> AttemptStatus.DECLINED;
            };
            attemptRepository.save(PaymentAttempt.builder()
                    .id(UUID.randomUUID())
                    .paymentId(paymentId)
                    .attemptNumber(attemptNumber)
                    .gatewayCode(result.gatewayCode())
                    .status(attemptStatus)
                    .retryable(result.retryable())
                    .latencyMs(result.latencyMs())
                    .gatewayReference(result.gatewayReference())
                    .errorCode(result.errorCode())
                    .errorMessage(result.errorMessage())
                    .gatewayIdempotencyKey(gwIdemToken)
                    .createdAt(Instant.now())
                    .build());
        });
    }

    private ChaosMode parseChaosHeader(String header) {
        if (header == null || header.isBlank()) {
            return null;
        }
        try {
            return ChaosMode.valueOf(header.trim().toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.BAD_REQUEST,
                    "Invalid X-Chaos-Mode header. Allowed: NORMAL, PENDING_ASYNC, TIMEOUT, SERVER_ERROR, DECLINED");
        }
    }

    private String serializeDecision(RoutingDecision decision) {
        if (decision == null) return null;
        try {
            return objectMapper.writeValueAsString(decision);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    private RoutingDecision deserializeDecision(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            return objectMapper.readValue(json, RoutingDecision.class);
        } catch (JsonProcessingException ex) {
            return null;
        }
    }

    public PaymentResponse toResponse(Payment p, List<PaymentAttempt> attempts, List<Refund> refunds) {
        return new PaymentResponse(
                p.getId(), p.getMerchantRef(), p.getMerchantName(), p.getUserId(), p.getSourceWalletId(),
                p.getAmountPaise(), p.getCapturedPaise(), p.getRefundedPaise(), p.getFeePaise(), p.getRefundedFeePaise(),
                p.getCurrency(), p.getPaymentMethod(), p.getUpiVpa(), p.getStatus(),
                p.getSelectedGateway(), p.getGatewayReference(), p.getFailureCode(), p.getFailureMessage(),
                p.getRequestedChaosMode(), p.getReserveJournalId(), p.getSettlementJournalId(),
                p.getCorrelationId(), p.getRequestId(), deserializeDecision(p.getRoutingDecision()),
                p.getCreatedAt(), p.getUpdatedAt(),
                attempts.stream().map(a -> new PaymentAttemptResponse(
                        a.getId(), a.getAttemptNumber(), a.getGatewayCode(), a.getStatus(),
                        a.isRetryable(), a.getLatencyMs(), a.getGatewayReference(),
                        a.getErrorCode(), a.getErrorMessage(), a.getGatewayIdempotencyKey(), a.getCreatedAt())).toList(),
                refunds.stream().map(r -> new RefundResponse(
                        r.getId(), r.getPaymentId(), r.getRequestedByUserId(), r.getAmountPaise(),
                        r.getFeeRefundPaise(), r.getSettlementRefundPaise(), r.getReason(),
                        r.getStatus(), r.getJournalEntryId(), r.getCreatedAt())).toList()
        );
    }
}
