package com.ezpay.payment.web;

import com.ezpay.common.security.SecurityUtils;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.payment.dto.RefundRequest;
import com.ezpay.payment.service.RefundService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/payments/{paymentId}/refunds")
@RequiredArgsConstructor
@Tag(name = "Refunds", description = "Partial and full refunds with compensating ledger entries")
public class RefundController {

    private final RefundService refundService;

    @PostMapping
    @Operation(summary = "Refund a succeeded or partially refunded payment (mandatory Idempotency-Key)")
    public ResponseEntity<String> refund(
            @PathVariable UUID paymentId,
            @RequestHeader(IdempotencyService.HEADER_NAME) String idempotencyKey,
            @Valid @RequestBody RefundRequest req
    ) {
        return refundService.refund(SecurityUtils.requirePrincipal(), paymentId, idempotencyKey, req);
    }
}
