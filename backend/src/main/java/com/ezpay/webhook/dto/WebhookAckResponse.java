package com.ezpay.webhook.dto;

import com.ezpay.webhook.entity.WebhookStatus;

import java.time.Instant;
import java.util.UUID;

public record WebhookAckResponse(
        UUID webhookRecordId,
        String gatewayCode,
        String gatewayEventId,
        WebhookStatus status,
        String message,
        Instant processedAt
) {
}
