package com.ezpay.admin.service;

import com.ezpay.admin.dto.*;
import com.ezpay.admin.repository.AuditLogRepository;
import com.ezpay.auth.repository.UserRepository;
import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.web.PageResponse;
import com.ezpay.ledger.dto.ReconciliationReportResponse;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.ledger.service.ReconciliationService;
import com.ezpay.payment.dto.GatewayHealthResponse;
import com.ezpay.payment.dto.PaymentResponse;
import com.ezpay.payment.dto.UpdateGatewayConfigRequest;
import com.ezpay.payment.entity.ChaosMode;
import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.gateway.CircuitBreakerRegistry;
import com.ezpay.payment.repository.GatewayConfigRepository;
import com.ezpay.payment.repository.PaymentRepository;
import com.ezpay.payment.service.PaymentOrchestrationService;
import com.ezpay.payment.web.GatewaySimulatorController;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.repository.TransferRepository;
import com.ezpay.wallet.repository.WalletRepository;
import com.ezpay.webhook.dto.DeadLetterResponse;
import com.ezpay.webhook.dto.OutboxEventResponse;
import com.ezpay.webhook.entity.OutboxStatus;
import com.ezpay.webhook.repository.DeadLetterRecordRepository;
import com.ezpay.webhook.repository.OutboxEventRepository;
import com.ezpay.webhook.service.ChaosControlService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AdminDashboardService {

    private final UserRepository userRepository;
    private final WalletRepository walletRepository;
    private final PaymentRepository paymentRepository;
    private final TransferRepository transferRepository;
    private final GatewayConfigRepository gatewayConfigRepository;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final GatewaySimulatorController gatewayMapper;
    private final PaymentOrchestrationService paymentOrchestrationService;
    private final LedgerService ledgerService;
    private final OutboxEventRepository outboxEventRepository;
    private final DeadLetterRecordRepository deadLetterRecordRepository;
    private final ChaosControlService chaosControlService;
    private final EzPayProperties properties;
    private final AuditLogRepository auditLogRepository;
    private final AuditService auditService;
    private final ReconciliationService reconciliationService;
    private final TransactionTemplate transactionTemplate;

    @Transactional(readOnly = true)
    public AdminOverviewResponse overview() {
        ReconciliationReportResponse rec = reconciliationService.reconcile();
        List<GatewayHealthResponse> gateways = gatewayConfigRepository.findAllByOrderByPriorityAscGatewayCodeAsc()
                .stream()
                .map(gatewayMapper::toHealth)
                .toList();

        return new AdminOverviewResponse(
                properties.getEnvironmentMode(),
                properties.kafkaMode(),
                chaosControlService.isKafkaPublishPaused(),
                chaosControlService.getKafkaPauseExpiresAt(),
                userRepository.count(),
                walletRepository.count(),
                paymentRepository.count(),
                transferRepository.count(),
                outboxEventRepository.countByStatus(OutboxStatus.PENDING),
                outboxEventRepository.countByStatus(OutboxStatus.PUBLISHED),
                outboxEventRepository.countByStatus(OutboxStatus.FAILED),
                deadLetterRecordRepository.count(),
                rec.healthy(),
                rec.totalDebitsPaise(),
                rec.totalCreditsPaise(),
                balanceOf(Wallet.SYSTEM_CLEARING_ID),
                balanceOf(Wallet.SYSTEM_ESCROW_ID),
                balanceOf(Wallet.SYSTEM_SETTLEMENT_ID),
                balanceOf(Wallet.SYSTEM_FEE_ID),
                gateways
        );
    }

    @Transactional(readOnly = true)
    public PageResponse<PaymentResponse> searchPayments(String filter, String query, int page, int size) {
        return paymentOrchestrationService.searchAdminPayments(filter, query, page, size);
    }

    public ChaosStatusResponse chaosStatus() {
        return new ChaosStatusResponse(
                properties.kafkaMode(),
                chaosControlService.isKafkaPublishPaused(),
                chaosControlService.getKafkaPauseExpiresAt()
        );
    }

    public ChaosStatusResponse updateChaos(AuthPrincipal admin, UpdateChaosRequest req) {
        if (req.kafkaPublishPaused() != null) {
            chaosControlService.setKafkaPublishPaused(
                    req.kafkaPublishPaused(),
                    req.autoResetSeconds() != null ? req.autoResetSeconds() : ChaosControlService.DEFAULT_AUTO_RESET_SECONDS
            );
            auditService.record(admin.userId(), admin.email(), "CHAOS_UPDATED",
                    "OUTBOX", "kafka-publisher",
                    "kafkaPublishPaused=" + chaosControlService.isKafkaPublishPaused());
        }
        return chaosStatus();
    }

    @Transactional
    public ChaosStatusResponse resetChaos(AuthPrincipal admin) {
        chaosControlService.resetAll();
        for (GatewayConfig cfg : gatewayConfigRepository.findAll()) {
            cfg.setEnabled(true);
            cfg.setChaosMode(ChaosMode.NORMAL);
            cfg.setUpdatedAt(Instant.now());
            gatewayConfigRepository.save(cfg);
            circuitBreakerRegistry.reset(cfg.getGatewayCode());
        }
        auditService.record(admin.userId(), admin.email(), "CHAOS_RESET_ALL",
                "SYSTEM", "all", "Reset all gateways to NORMAL, breakers CLOSED, Kafka publishing resumed");
        return chaosStatus();
    }

    /**
     * Executes a real ledger posting between system accounts inside a transaction and throws an exception
     * mid-transaction, proving PostgreSQL rolls back atomically with zero drift or partial writes.
     */
    public RollbackSimulationResponse simulateRollback(AuthPrincipal admin) {
        ReconciliationReportResponse before = reconciliationService.reconcile();
        boolean rolledBack = false;
        try {
            transactionTemplate.executeWithoutResult(status -> {
                ledgerService.postJournal(
                        ReferenceType.SEED,
                        UUID.randomUUID(),
                        "Chaos rollback probe (MUST ROLL BACK)",
                        admin.userId(),
                        List.of(
                                new PostingLine(Wallet.SYSTEM_CLEARING_ID, EntryDirection.DEBIT, 100L),
                                new PostingLine(Wallet.SYSTEM_ESCROW_ID, EntryDirection.CREDIT, 100L)
                        )
                );
                throw new IllegalStateException("Injected mid-transaction chaos failure");
            });
        } catch (IllegalStateException expected) {
            rolledBack = true;
        }
        ReconciliationReportResponse after = reconciliationService.reconcile();
        boolean unchanged = before.totalDebitsPaise() == after.totalDebitsPaise()
                && before.totalCreditsPaise() == after.totalCreditsPaise()
                && after.healthy();
        auditService.record(admin.userId(), admin.email(), "CHAOS_ROLLBACK_SIMULATION",
                "LEDGER", "atomicity-probe",
                "rolledBack=" + rolledBack + " unchanged=" + unchanged);
        return new RollbackSimulationResponse(
                rolledBack && unchanged,
                before.totalDebitsPaise(),
                after.totalDebitsPaise(),
                before.totalCreditsPaise(),
                after.totalCreditsPaise(),
                after.healthy(),
                unchanged
                        ? "Transaction threw mid-flight after posting DR/CR 100 paise; PostgreSQL rolled back atomically with 0 drift."
                        : "Unexpected discrepancy detected after rollback simulation!"
        );
    }

    @Transactional
    public GatewayHealthResponse updateGateway(AuthPrincipal admin, String gatewayCode, UpdateGatewayConfigRequest req) {
        String code = gatewayCode.trim().toUpperCase();
        GatewayConfig cfg = gatewayConfigRepository.findById(code)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Gateway not found: " + code));
        if (req.enabled() != null) cfg.setEnabled(req.enabled());
        if (req.priority() != null) cfg.setPriority(req.priority());
        if (req.feeBps() != null) cfg.setFeeBps(req.feeBps());
        if (req.chaosMode() != null) cfg.setChaosMode(req.chaosMode());
        if (req.simulatedLatencyMs() != null) cfg.setSimulatedLatencyMs(req.simulatedLatencyMs());
        cfg.setUpdatedAt(Instant.now());
        gatewayConfigRepository.save(cfg);

        if (Boolean.TRUE.equals(req.resetCircuitBreaker())) {
            circuitBreakerRegistry.reset(code);
        }

        auditService.record(admin.userId(), admin.email(), "GATEWAY_CONFIG_UPDATED",
                "GATEWAY", code,
                "enabled=" + cfg.isEnabled() + " priority=" + cfg.getPriority()
                        + " chaos=" + cfg.getChaosMode() + " feeBps=" + cfg.getFeeBps());
        return gatewayMapper.toHealth(cfg);
    }

    @Transactional(readOnly = true)
    public PageResponse<OutboxEventResponse> listOutbox(int page, int size) {
        var p = outboxEventRepository.findAllByOrderByCreatedAtDesc(
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        return new PageResponse<>(
                p.getContent().stream().map(e -> new OutboxEventResponse(
                        e.getId(), e.getAggregateType(), e.getAggregateId(), e.getEventType(),
                        e.getTopic(), e.getPartitionKey(), e.getCorrelationId(), e.getStatus(), e.getRetryCount(),
                        e.getLastError(), e.getCreatedAt(), e.getPublishedAt())).toList(),
                p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }

    @Transactional(readOnly = true)
    public PageResponse<DeadLetterResponse> listDeadLetters(int page, int size) {
        var p = deadLetterRecordRepository.findAllByOrderByFailedAtDesc(
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        return new PageResponse<>(
                p.getContent().stream().map(d -> new DeadLetterResponse(
                        d.getId(), d.getOriginalTopic(), d.getDltTopic(), d.getEventKey(),
                        d.getPayload(), d.getErrorMessage(), d.getFailedAt())).toList(),
                p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }

    @Transactional(readOnly = true)
    public PageResponse<AuditLogResponse> listAuditLogs(int page, int size) {
        var p = auditLogRepository.findAllByOrderByCreatedAtDesc(
                PageRequest.of(Math.max(page, 0), Math.min(Math.max(size, 1), 100)));
        return new PageResponse<>(
                p.getContent().stream().map(a -> new AuditLogResponse(
                        a.getId(), a.getActorUserId(), a.getActorEmail(), a.getAction(),
                        a.getResourceType(), a.getResourceId(), a.getDetails(), a.getTraceId(), a.getCreatedAt())).toList(),
                p.getNumber(), p.getSize(), p.getTotalElements(), p.getTotalPages());
    }

    private long balanceOf(UUID walletId) {
        return walletRepository.findById(walletId).map(Wallet::getBalancePaise).orElse(0L);
    }
}
