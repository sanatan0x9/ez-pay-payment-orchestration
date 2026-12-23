package com.ezpay.webhook.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "dead_letter_records")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class DeadLetterRecord {

    @Id
    private UUID id;

    @Column(name = "original_topic", nullable = false, length = 120)
    private String originalTopic;

    @Column(name = "dlt_topic", nullable = false, length = 120)
    private String dltTopic;

    @Column(name = "event_key", length = 120)
    private String eventKey;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "error_message", length = 500)
    private String errorMessage;

    @Column(name = "failed_at", nullable = false)
    private Instant failedAt;
}
