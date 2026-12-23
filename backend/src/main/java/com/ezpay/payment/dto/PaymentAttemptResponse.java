package com.ezpay.payment.dto;

import com.ezpay.payment.entity.AttemptStatus;

import java.time.Instant;
import java.util.UUID;

public record PaymentAttemptResponse(
        UUID id,
        int attemptNumber,
        String gatewayCode,
        AttemptStatus status,
        boolean retryable,
        int latencyMs,
        String gatewayReference,
        String errorCode,
        String errorMessage,
        String gatewayIdempotencyKey,
        Instant createdAt
) {
}
