package com.ezpay.webhook.service;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.util.HmacUtil;
import com.ezpay.payment.service.PaymentSettlementService;
import com.ezpay.webhook.dto.WebhookAckResponse;
import com.ezpay.webhook.entity.WebhookEvent;
import com.ezpay.webhook.entity.WebhookStatus;
import com.ezpay.webhook.repository.WebhookEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookService {

    private final WebhookEventRepository webhookEventRepository;
    private final PaymentSettlementService settlementService;
    private final EzPayProperties properties;
    private final ObjectMapper objectMapper;
    private final TransactionTemplate transactionTemplate;

    public WebhookAckResponse processWebhook(
            String gatewayCode,
            String signatureHeader,
            String timestampHeader,
            String rawBody
    ) {
        String normalizedGateway = gatewayCode.trim().toUpperCase();
        String secret = properties.getWebhook().getSecrets().get(normalizedGateway);
        if (secret == null || secret.isBlank()) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Unknown webhook gateway: " + normalizedGateway);
        }

        // 1. Validate timestamp freshness (replay window protection)
        long eventEpoch = parseTimestamp(timestampHeader);
        long nowEpoch = Instant.now().getEpochSecond();
        long maxSkew = properties.getWebhook().getMaxSkewSeconds();
        if (Math.abs(nowEpoch - eventEpoch) > maxSkew) {
            throw new ApiException(ErrorCode.STALE_WEBHOOK_TIMESTAMP,
                    "Webhook timestamp is outside the allowed ±" + maxSkew + "s window");
        }

        // 2. Verify HMAC-SHA256 over "{timestamp}.{rawBody}" in constant time
        String signedPayload = timestampHeader.trim() + "." + rawBody;
        if (!HmacUtil.verifyConstantTime(secret, signedPayload, signatureHeader)) {
            log.warn("Rejected webhook from {} due to invalid HMAC signature", normalizedGateway);
            throw new ApiException(ErrorCode.INVALID_WEBHOOK_SIGNATURE, "Invalid HMAC-SHA256 webhook signature");
        }

        // 3. Parse JSON payload
        JsonNode root;
        try {
            root = objectMapper.readTree(rawBody);
        } catch (Exception ex) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "Malformed webhook JSON body");
        }

        String gatewayEventId = root.path("eventId").asText(null);
        String eventType = root.path("eventType").asText(null);
        String paymentIdStr = root.path("paymentId").asText(null);
        if (gatewayEventId == null || gatewayEventId.isBlank()
                || eventType == null || eventType.isBlank()
                || paymentIdStr == null || paymentIdStr.isBlank()) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR,
                    "Webhook payload must include eventId, eventType, and paymentId");
        }
        UUID paymentId;
        try {
            paymentId = UUID.fromString(paymentIdStr);
        } catch (IllegalArgumentException ex) {
            throw new ApiException(ErrorCode.VALIDATION_ERROR, "Invalid paymentId UUID in webhook");
        }

        // 4. Deduplicate by UNIQUE(gateway_code, gateway_event_id) inside transaction
        Optional<WebhookEvent> existing = webhookEventRepository
                .findByGatewayCodeAndGatewayEventId(normalizedGateway, gatewayEventId);
        if (existing.isPresent()) {
            WebhookEvent prev = existing.get();
            return new WebhookAckResponse(prev.getId(), normalizedGateway, gatewayEventId,
                    WebhookStatus.DUPLICATE, "Event already processed earlier", prev.getProcessedAt());
        }

        String gatewayRef = root.path("gatewayReference").asText("WH-" + gatewayEventId);
        String failureCode = root.path("failureCode").asText("GATEWAY_ASYNC_FAILURE");
        String failureMessage = root.path("failureMessage").asText("Marked failed by gateway webhook");

        try {
            return transactionTemplate.execute(status -> {
                Instant now = Instant.now();
                WebhookStatus outcomeStatus = WebhookStatus.PROCESSED;
                String outcomeMessage;

                try {
                    if ("PAYMENT_SUCCEEDED".equalsIgnoreCase(eventType)) {
                        settlementService.settleSucceeded(paymentId, normalizedGateway, gatewayRef, "WEBHOOK");
                        outcomeMessage = "Payment settled as SUCCEEDED via webhook";
                    } else if ("PAYMENT_FAILED".equalsIgnoreCase(eventType)) {
                        settlementService.settleFailed(paymentId, normalizedGateway, failureCode, failureMessage, "WEBHOOK");
                        outcomeMessage = "Payment settled as FAILED and escrow released via webhook";
                    } else {
                        outcomeStatus = WebhookStatus.IGNORED;
                        outcomeMessage = "Unhandled eventType ignored: " + eventType;
                    }
                } catch (ApiException apiEx) {
                    if (apiEx.getErrorCode() == ErrorCode.ILLEGAL_STATE_TRANSITION) {
                        outcomeStatus = WebhookStatus.IGNORED;
                        outcomeMessage = "Ignored: " + apiEx.getMessage();
                    } else {
                        throw apiEx;
                    }
                }

                WebhookEvent record = WebhookEvent.builder()
                        .id(UUID.randomUUID())
                        .gatewayCode(normalizedGateway)
                        .gatewayEventId(gatewayEventId)
                        .paymentId(paymentId)
                        .eventType(eventType.toUpperCase())
                        .payload(rawBody)
                        .signatureHeader(signatureHeader.trim())
                        .signatureValid(true)
                        .status(outcomeStatus)
                        .eventTimestamp(Instant.ofEpochSecond(eventEpoch))
                        .receivedAt(now)
                        .processedAt(now)
                        .build();
                webhookEventRepository.saveAndFlush(record);

                return new WebhookAckResponse(record.getId(), normalizedGateway, gatewayEventId,
                        outcomeStatus, outcomeMessage, now);
            });
        } catch (DataIntegrityViolationException dup) {
            WebhookEvent prev = webhookEventRepository
                    .findByGatewayCodeAndGatewayEventId(normalizedGateway, gatewayEventId)
                    .orElseThrow(() -> dup);
            return new WebhookAckResponse(prev.getId(), normalizedGateway, gatewayEventId,
                    WebhookStatus.DUPLICATE, "Concurrent duplicate event ignored", prev.getProcessedAt());
        }
    }

    private long parseTimestamp(String timestampHeader) {
        if (timestampHeader == null || timestampHeader.isBlank()) {
            throw new ApiException(ErrorCode.STALE_WEBHOOK_TIMESTAMP, "Missing X-Timestamp header");
        }
        try {
            return Long.parseLong(timestampHeader.trim());
        } catch (NumberFormatException ex) {
            throw new ApiException(ErrorCode.STALE_WEBHOOK_TIMESTAMP, "X-Timestamp must be Unix epoch seconds");
        }
    }
}
