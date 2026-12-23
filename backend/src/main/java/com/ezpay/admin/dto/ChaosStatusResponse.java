package com.ezpay.admin.dto;

import java.time.Instant;

public record ChaosStatusResponse(
        String kafkaMode,
        boolean kafkaPublishPaused,
        Instant kafkaPauseExpiresAt
) {
}
