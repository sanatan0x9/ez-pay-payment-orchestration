package com.ezpay.webhook.dto;

import com.ezpay.webhook.entity.OutboxStatus;

import java.time.Instant;
import java.util.UUID;

public record OutboxEventResponse(
        UUID id,
        String aggregateType,
        UUID aggregateId,
        String eventType,
        String topic,
        String partitionKey,
        String correlationId,
        OutboxStatus status,
        int retryCount,
        String lastError,
        Instant createdAt,
        Instant publishedAt
) {
}
