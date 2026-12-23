package com.ezpay.webhook.service;

import org.springframework.stereotype.Service;

import java.time.Instant;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Safe, bounded, auto-resettable chaos toggles strictly for ROLE_ADMIN simulations.
 * Never mutates double-entry ledger invariants or corrupts committed data.
 */
@Service
public class ChaosControlService {

    public static final int DEFAULT_AUTO_RESET_SECONDS = 120;

    private final AtomicBoolean kafkaPublishPaused = new AtomicBoolean(false);
    private final AtomicReference<Instant> kafkaPauseExpiresAt = new AtomicReference<>(null);

    public void setKafkaPublishPaused(boolean paused, int autoResetSeconds) {
        if (!paused) {
            kafkaPublishPaused.set(false);
            kafkaPauseExpiresAt.set(null);
            return;
        }
        int bounded = Math.max(10, Math.min(autoResetSeconds > 0 ? autoResetSeconds : DEFAULT_AUTO_RESET_SECONDS, 600));
        kafkaPauseExpiresAt.set(Instant.now().plusSeconds(bounded));
        kafkaPublishPaused.set(true);
    }

    public boolean isKafkaPublishPaused() {
        if (!kafkaPublishPaused.get()) {
            return false;
        }
        Instant expires = kafkaPauseExpiresAt.get();
        if (expires != null && Instant.now().isAfter(expires)) {
            kafkaPublishPaused.set(false);
            kafkaPauseExpiresAt.set(null);
            return false;
        }
        return true;
    }

    public Instant getKafkaPauseExpiresAt() {
        isKafkaPublishPaused();
        return kafkaPauseExpiresAt.get();
    }

    public void resetAll() {
        kafkaPublishPaused.set(false);
        kafkaPauseExpiresAt.set(null);
    }
}
