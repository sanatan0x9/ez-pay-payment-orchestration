package com.ezpay.webhook.service;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.trace.TraceIdFilter;
import com.ezpay.webhook.entity.OutboxEvent;
import com.ezpay.webhook.entity.OutboxStatus;
import com.ezpay.webhook.repository.OutboxEventRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class OutboxService {

    private final OutboxEventRepository outboxEventRepository;
    private final ObjectMapper objectMapper;
    private final EzPayProperties properties;

    /** Must be called inside the same @Transactional method as the business/ledger write. */
    @Transactional
    public OutboxEvent enqueue(String aggregateType, UUID aggregateId, String eventType, Map<String, Object> data) {
        UUID eventId = UUID.randomUUID();
        Instant now = Instant.now();

        String correlationId = MDC.get(TraceIdFilter.CORRELATION_ID_KEY);
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("eventId", eventId.toString());
        envelope.put("eventType", eventType);
        envelope.put("aggregateType", aggregateType);
        envelope.put("aggregateId", aggregateId.toString());
        envelope.put("correlationId", correlationId);
        envelope.put("occurredAt", now.toString());
        envelope.put("data", data);

        String payload;
        try {
            payload = objectMapper.writeValueAsString(envelope);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to serialize outbox event payload", ex);
        }

        OutboxEvent event = OutboxEvent.builder()
                .id(eventId)
                .aggregateType(aggregateType)
                .aggregateId(aggregateId)
                .eventType(eventType)
                .topic(properties.getKafka().getTopic())
                .partitionKey(aggregateId.toString())
                .correlationId(correlationId)
                .payload(payload)
                .status(OutboxStatus.PENDING)
                .retryCount(0)
                .nextAttemptAt(now)
                .createdAt(now)
                .build();
        return outboxEventRepository.save(event);
    }
}
