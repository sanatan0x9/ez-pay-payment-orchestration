package com.ezpay.admin.web;

import com.ezpay.admin.dto.*;
import com.ezpay.admin.service.AdminDashboardService;
import com.ezpay.common.security.SecurityUtils;
import com.ezpay.common.web.PageResponse;
import com.ezpay.ledger.dto.ReconciliationReportResponse;
import com.ezpay.ledger.service.ReconciliationService;
import com.ezpay.payment.dto.GatewayHealthResponse;
import com.ezpay.payment.dto.PaymentResponse;
import com.ezpay.payment.dto.UpdateGatewayConfigRequest;
import com.ezpay.webhook.dto.DeadLetterResponse;
import com.ezpay.webhook.dto.OutboxEventResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/admin")
@PreAuthorize("hasRole('ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin & Reconciliation", description = "Ledger reconciliation, chaos simulator, filtered payments, outbox/DLT, and audit logs")
public class AdminController {

    private final AdminDashboardService dashboardService;
    private final ReconciliationService reconciliationService;

    @GetMapping("/overview")
    @Operation(summary = "Platform overview metrics, system pool balances, kafkaMode, outbox counts, and gateway health")
    public AdminOverviewResponse overview() {
        return dashboardService.overview();
    }

    @GetMapping("/payments")
    @Operation(summary = "Search & filter payments (ALL, FAILED, PENDING, REFUNDED, SUCCEEDED) plus correlation/trace query")
    public PageResponse<PaymentResponse> payments(
            @RequestParam(defaultValue = "ALL") String filter,
            @RequestParam(required = false) String q,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return dashboardService.searchPayments(filter, q, page, size);
    }

    @GetMapping("/reconciliation")
    @Operation(summary = "Verify double-entry invariant: SUM(debits)==SUM(credits), cached==ledger per wallet, global sum==0")
    public ReconciliationReportResponse reconcile() {
        return reconciliationService.reconcile();
    }

    @GetMapping("/chaos")
    @Operation(summary = "Inspect active bounded chaos simulation flags")
    public ChaosStatusResponse chaosStatus() {
        return dashboardService.chaosStatus();
    }

    @PostMapping("/chaos")
    @Operation(summary = "Toggle safe bounded chaos simulation (e.g. pause Kafka publishing to build outbox backlog)")
    public ChaosStatusResponse updateChaos(@Valid @RequestBody UpdateChaosRequest req) {
        return dashboardService.updateChaos(SecurityUtils.requirePrincipal(), req);
    }

    @PostMapping("/chaos/reset")
    @Operation(summary = "Auto-reset all gateways to NORMAL, breakers CLOSED, and resume Kafka publishing")
    public ChaosStatusResponse resetChaos() {
        return dashboardService.resetChaos(SecurityUtils.requirePrincipal());
    }

    @PostMapping("/chaos/simulate-rollback")
    @Operation(summary = "Execute a controlled mid-transaction failure proving PostgreSQL rolls back atomically with 0 drift")
    public RollbackSimulationResponse simulateRollback() {
        return dashboardService.simulateRollback(SecurityUtils.requirePrincipal());
    }

    @PatchMapping("/gateways/{gatewayCode}")
    @Operation(summary = "Update gateway priority, fee, enabled flag, chaos mode, or reset circuit breaker")
    public GatewayHealthResponse updateGateway(
            @PathVariable String gatewayCode,
            @Valid @RequestBody UpdateGatewayConfigRequest req
    ) {
        return dashboardService.updateGateway(SecurityUtils.requirePrincipal(), gatewayCode, req);
    }

    @GetMapping("/outbox")
    @Operation(summary = "Inspect transactional outbox events")
    public PageResponse<OutboxEventResponse> outbox(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return dashboardService.listOutbox(page, size);
    }

    @GetMapping("/dlt")
    @Operation(summary = "Inspect Kafka dead-letter records")
    public PageResponse<DeadLetterResponse> deadLetters(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return dashboardService.listDeadLetters(page, size);
    }

    @GetMapping("/audit-logs")
    @Operation(summary = "Inspect security & financial audit trail")
    public PageResponse<AuditLogResponse> auditLogs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        return dashboardService.listAuditLogs(page, size);
    }
}
