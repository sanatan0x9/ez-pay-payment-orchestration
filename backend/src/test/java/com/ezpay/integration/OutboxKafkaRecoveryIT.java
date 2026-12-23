package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.common.config.EzPayProperties;
import com.ezpay.webhook.entity.OutboxEvent;
import com.ezpay.webhook.entity.OutboxStatus;
import com.ezpay.webhook.repository.DeadLetterRecordRepository;
import com.ezpay.webhook.repository.OutboxEventRepository;
import com.ezpay.webhook.repository.ProcessedEventRepository;
import com.ezpay.webhook.service.ChaosControlService;
import com.ezpay.webhook.service.DomainEventConsumer;
import com.ezpay.webhook.service.OutboxPublisherJob;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.support.SendResult;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class OutboxKafkaRecoveryIT extends EzPayIntegrationTestBase {

    @Autowired
    private OutboxEventRepository outboxEventRepository;

    @Autowired
    private ProcessedEventRepository processedEventRepository;

    @Autowired
    private DeadLetterRecordRepository deadLetterRecordRepository;

    @Autowired
    private ChaosControlService chaosControlService;

    @Autowired
    private EzPayProperties properties;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    @SuppressWarnings("unchecked")
    void buffersEventsDuringOutageDrainsOnRecoveryAndDeduplicatesConsumer() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "obx-seed-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":500000}"))
                .andExpect(status().isOk());

        KafkaTemplate<String, String> kafkaTemplate = mock(KafkaTemplate.class);
        when(kafkaTemplate.send(anyString(), anyString(), anyString()))
                .thenReturn(CompletableFuture.completedFuture(mock(SendResult.class)));

        OutboxPublisherJob publisher = new OutboxPublisherJob(
                outboxEventRepository, kafkaTemplate, properties, chaosControlService, transactionTemplate);
        DomainEventConsumer consumer = new DomainEventConsumer(
                processedEventRepository, deadLetterRecordRepository, objectMapper);

        long pendingBefore = outboxEventRepository.countByStatus(OutboxStatus.PENDING);

        // 1. Simulate Kafka outage / publish pause
        chaosControlService.setKafkaPublishPaused(true, 120);
        try {
            for (int i = 0; i < 3; i++) {
                mockMvc.perform(post("/api/v1/payments")
                                .header("Authorization", acc.bearer())
                                .header("Idempotency-Key", "obx-pay-" + i + "-" + UUID.randomUUID())
                                .header("X-Correlation-Id", "corr-outage-" + i)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("""
                                        {
                                          "sourceWalletId":"%s",
                                          "merchantName":"OutageTest Store",
                                          "merchantRef":"OBX-%d",
                                          "amountPaise":10000,
                                          "paymentMethod":"UPI"
                                        }
                                        """.formatted(acc.wallet().getId(), i)))
                        .andExpect(status().isCreated());
            }

            // Publisher tick while paused MUST leave all events safely PENDING in PostgreSQL
            publisher.publishPending();
            verify(kafkaTemplate, never()).send(anyString(), anyString(), anyString());

            long pendingDuringOutage = outboxEventRepository.countByStatus(OutboxStatus.PENDING);
            assertTrue(pendingDuringOutage >= pendingBefore + 6,
                    "Expected at least 6 new events (3 CREATED + 3 SUCCEEDED) buffered PENDING during outage");
        } finally {
            chaosControlService.setKafkaPublishPaused(false, 0);
        }

        // 2. Restore publishing -> drain all buffered outbox events cleanly
        int safetyTicks = 0;
        while (outboxEventRepository.countByStatus(OutboxStatus.PENDING) > 0 && safetyTicks++ < 100) {
            publisher.publishPending();
        }
        assertEquals(0L, outboxEventRepository.countByStatus(OutboxStatus.PENDING),
                "All buffered outbox events must drain cleanly to PUBLISHED after recovery");

        ArgumentCaptor<String> payloadCaptor = ArgumentCaptor.forClass(String.class);
        verify(kafkaTemplate, atLeast(6)).send(anyString(), anyString(), payloadCaptor.capture());

        // 3. Deliver every published event to consumer TWICE -> processed_events deduplicates cleanly!
        List<String> payloads = payloadCaptor.getAllValues();
        long processedBefore = processedEventRepository.count();
        for (String payload : payloads) {
            var rec = new ConsumerRecord<>("ezpay.events", 0, 0L, "key", payload);
            consumer.onEvent(rec);
            consumer.onEvent(rec); // duplicate redelivery
        }
        long processedAfter = processedEventRepository.count();
        long distinctEventIds = payloads.stream()
                .map(p -> {
                    try { return objectMapper.readTree(p).get("eventId").asText(); }
                    catch (Exception e) { throw new RuntimeException(e); }
                })
                .distinct().count();
        assertEquals(distinctEventIds, processedAfter - processedBefore,
                "Idempotent consumer must record each unique eventId exactly once despite duplicate redelivery");

        List<OutboxEvent> sample = outboxEventRepository.findAll();
        assertTrue(sample.stream().anyMatch(e -> "corr-outage-0".equals(e.getCorrelationId())),
                "Correlation ID must propagate into outbox_events");
    }
}
