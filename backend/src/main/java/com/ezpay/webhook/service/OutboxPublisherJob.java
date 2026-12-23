package com.ezpay.webhook.service;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.webhook.entity.OutboxEvent;
import com.ezpay.webhook.entity.OutboxStatus;
import com.ezpay.webhook.repository.OutboxEventRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.List;
import java.util.concurrent.TimeUnit;

@Slf4j
@Component
@RequiredArgsConstructor
@ConditionalOnProperty(prefix = "ezpay.kafka", name = "enabled", havingValue = "true", matchIfMissing = true)
public class OutboxPublisherJob {

    private final OutboxEventRepository outboxEventRepository;
    private final KafkaTemplate<String, String> kafkaTemplate;
    private final EzPayProperties properties;
    private final ChaosControlService chaosControlService;
    private final TransactionTemplate transactionTemplate;

    @Scheduled(fixedDelayString = "${ezpay.kafka.outbox-poll-ms:1000}")
    public void publishPending() {
        if (chaosControlService.isKafkaPublishPaused()) {
            log.debug("Outbox publishing paused via ChaosControlService — events remain durably PENDING in PostgreSQL");
            return;
        }
        int batchSize = properties.getKafka().getOutboxBatchSize();
        int maxRetries = properties.getKafka().getOutboxMaxRetries();

        List<OutboxEvent> claimed = transactionTemplate.execute(status -> {
            List<OutboxEvent> rows = outboxEventRepository.claimReadyEvents(batchSize, maxRetries);
            for (OutboxEvent row : rows) {
                row.setStatus(OutboxStatus.PROCESSING);
            }
            return outboxEventRepository.saveAllAndFlush(rows);
        });

        if (claimed == null || claimed.isEmpty()) {
            return;
        }

        for (OutboxEvent event : claimed) {
            try {
                kafkaTemplate.send(event.getTopic(), event.getPartitionKey(), event.getPayload())
                        .get(5, TimeUnit.SECONDS);
                markPublished(event);
            } catch (Exception ex) {
                log.warn("Outbox publish failed for event {} ({}): {}",
                        event.getId(), event.getEventType(), ex.getMessage());
                markRetry(event, ex.getMessage(), maxRetries);
            }
        }
    }

    private void markPublished(OutboxEvent event) {
        transactionTemplate.executeWithoutResult(status -> {
            outboxEventRepository.findById(event.getId()).ifPresent(e -> {
                e.setStatus(OutboxStatus.PUBLISHED);
                e.setPublishedAt(Instant.now());
                e.setLastError(null);
                outboxEventRepository.save(e);
            });
        });
    }

    private void markRetry(OutboxEvent event, String error, int maxRetries) {
        transactionTemplate.executeWithoutResult(status -> {
            outboxEventRepository.findById(event.getId()).ifPresent(e -> {
                int attempts = e.getRetryCount() + 1;
                e.setRetryCount(attempts);
                e.setLastError(error != null && error.length() > 480 ? error.substring(0, 480) : error);
                if (attempts >= maxRetries) {
                    e.setStatus(OutboxStatus.FAILED);
                } else {
                    e.setStatus(OutboxStatus.PENDING);
                    long backoffSeconds = Math.min(60L, (long) Math.pow(2, attempts));
                    e.setNextAttemptAt(Instant.now().plusSeconds(backoffSeconds));
                }
                outboxEventRepository.save(e);
            });
        });
    }
}
