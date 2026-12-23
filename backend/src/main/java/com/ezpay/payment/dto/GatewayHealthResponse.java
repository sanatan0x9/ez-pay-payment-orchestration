package com.ezpay.payment.dto;

import com.ezpay.payment.entity.ChaosMode;
import com.ezpay.payment.gateway.CircuitBreakerRegistry;

import java.time.Instant;

public record GatewayHealthResponse(
        String gatewayCode,
        String displayName,
        int priority,
        int feeBps,
        String supportedMethods,
        boolean enabled,
        ChaosMode chaosMode,
        int simulatedLatencyMs,
        CircuitBreakerRegistry.State circuitState,
        int consecutiveFailures,
        long totalRequests,
        long totalFailures,
        double successRatePct,
        int avgLatencyMs,
        Instant updatedAt
) {
}
