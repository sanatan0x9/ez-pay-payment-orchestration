package com.ezpay.payment.web;

import com.ezpay.common.security.SecurityUtils;
import com.ezpay.common.web.PageResponse;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.payment.dto.InitiatePaymentRequest;
import com.ezpay.payment.dto.PaymentResponse;
import com.ezpay.payment.dto.PaymentTraceResponse;
import com.ezpay.payment.service.PaymentOrchestrationService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Tag(name = "Payments", description = "Orchestrated payment initiation, gateway failover, and tracking")
public class PaymentController {

    private final PaymentOrchestrationService orchestrationService;

    @PostMapping
    @Operation(summary = "Initiate payment with Idempotency-Key, escrow reserve, and gateway failover")
    public ResponseEntity<String> initiate(
            @RequestHeader(IdempotencyService.HEADER_NAME) String idempotencyKey,
            @RequestHeader(value = "X-Chaos-Mode", required = false) String chaosMode,
            @Valid @RequestBody InitiatePaymentRequest req
    ) {
        return orchestrationService.initiatePayment(
                SecurityUtils.requirePrincipal(), idempotencyKey, chaosMode, req);
    }

    @GetMapping
    @Operation(summary = "List payments for authenticated user (or all for Admin)")
    public PageResponse<PaymentResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return orchestrationService.listPayments(SecurityUtils.requirePrincipal(), page, size);
    }

    @GetMapping("/{paymentId}")
    @Operation(summary = "Get payment details including attempts and refunds (owner or Admin)")
    public PaymentResponse get(@PathVariable UUID paymentId) {
        return orchestrationService.getPayment(SecurityUtils.requirePrincipal(), paymentId);
    }

    @GetMapping("/{paymentId}/trace")
    @Operation(summary = "Get distributed transaction trace spans and smart routing decision (owner or Admin)")
    public PaymentTraceResponse trace(@PathVariable UUID paymentId) {
        return orchestrationService.getTrace(SecurityUtils.requirePrincipal(), paymentId);
    }
}
