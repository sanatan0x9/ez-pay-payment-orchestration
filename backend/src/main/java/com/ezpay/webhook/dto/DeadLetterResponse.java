package com.ezpay.webhook.dto;

import java.time.Instant;
import java.util.UUID;

public record DeadLetterResponse(
        UUID id,
        String originalTopic,
        String dltTopic,
        String eventKey,
        String payload,
        String errorMessage,
        Instant failedAt
) {
}
