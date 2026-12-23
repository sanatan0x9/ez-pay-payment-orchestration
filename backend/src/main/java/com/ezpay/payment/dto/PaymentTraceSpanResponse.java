package com.ezpay.payment.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentTraceSpanResponse(
        UUID id,
        String stage,
        String status,
        int latencyMs,
        String detail,
        String error,
        Instant occurredAt
) {
}
