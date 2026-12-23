package com.ezpay.payment.dto;

import com.ezpay.payment.entity.ChaosMode;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record UpdateGatewayConfigRequest(
        Boolean enabled,
        @Min(1) @Max(100) Integer priority,
        @Min(0) @Max(1000) Integer feeBps,
        ChaosMode chaosMode,
        @Min(0) @Max(1500) Integer simulatedLatencyMs,
        Boolean resetCircuitBreaker
) {
}
