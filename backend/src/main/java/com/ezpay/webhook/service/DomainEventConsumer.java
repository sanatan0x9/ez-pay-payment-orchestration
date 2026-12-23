package com.ezpay.webhook.service;

import com.ezpay.webhook.entity.DeadLetterRecord;
import com.ezpay.webhook.entity.ProcessedEvent;
import com.ezpay.webhook.repository.DeadLetterRecordRepository;
import com.ezpay.webhook.repository.ProcessedEventRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "ezpay.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class DomainEventConsumer {

    private static final String GROUP_ID = "ezpay-events-consumer";

    private final ProcessedEventRepository processedEventRepository;
    private final DeadLetterRecordRepository deadLetterRecordRepository;
    private final ObjectMapper objectMapper;

    @KafkaListener(topics = "${ezpay.kafka.topic:ezpay.events}", groupId = GROUP_ID)
    @Transactional
    public void onEvent(ConsumerRecord<String, String> record) {
        JsonNode root;
        try {
            root = objectMapper.readTree(record.value());
        } catch (Exception ex) {
            throw new IllegalArgumentException("Malformed JSON domain event payload", ex);
        }
        String eventIdStr = root.path("eventId").asText(null);
        String eventType = root.path("eventType").asText("UNKNOWN");
        if (eventIdStr == null || eventIdStr.isBlank()) {
            throw new IllegalArgumentException("Domain event missing eventId");
        }
        UUID eventId = UUID.fromString(eventIdStr);
        if (processedEventRepository.existsById(eventId)) {
            log.debug("Skipping duplicate Kafka event {} ({})", eventId, eventType);
            return;
        }
        processedEventRepository.save(ProcessedEvent.builder()
                .eventId(eventId)
                .eventType(eventType)
                .consumerGroup(GROUP_ID)
                .processedAt(Instant.now())
                .build());
        log.info("Consumed domain event id={} type={} key={} partition={} offset={}",
                eventId, eventType, record.key(), record.partition(), record.offset());
    }

    @KafkaListener(topics = "${ezpay.kafka.dlt-topic:ezpay.events.DLT}", groupId = "ezpay-dlt-recorder")
    @Transactional
    public void onDeadLetter(ConsumerRecord<String, String> record) {
        String err = null;
        var errHeader = record.headers().lastHeader("kafka_dlt-exception-message");
        if (errHeader != null) {
            err = new String(errHeader.value());
            if (err.length() > 480) err = err.substring(0, 480);
        }
        deadLetterRecordRepository.save(DeadLetterRecord.builder()
                .id(UUID.randomUUID())
                .originalTopic(record.topic().replace(".DLT", ""))
                .dltTopic(record.topic())
                .eventKey(record.key())
                .payload(record.value() != null ? record.value() : "")
                .errorMessage(err)
                .failedAt(Instant.now())
                .build());
        log.warn("Recorded dead-letter message on {} key={}", record.topic(), record.key());
    }
}
