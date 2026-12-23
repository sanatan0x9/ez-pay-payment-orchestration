package com.ezpay.admin.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

public record UpdateChaosRequest(
        Boolean kafkaPublishPaused,
        @Min(10) @Max(600) Integer autoResetSeconds
) {
}
