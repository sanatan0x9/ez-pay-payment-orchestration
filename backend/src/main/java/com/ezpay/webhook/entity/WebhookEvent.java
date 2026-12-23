package com.ezpay.webhook.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(
        name = "webhook_events",
        uniqueConstraints = @UniqueConstraint(columnNames = {"gateway_code", "gateway_event_id"})
)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WebhookEvent {

    @Id
    private UUID id;

    @Column(name = "gateway_code", nullable = false, length = 40)
    private String gatewayCode;

    @Column(name = "gateway_event_id", nullable = false, length = 120)
    private String gatewayEventId;

    @Column(name = "payment_id")
    private UUID paymentId;

    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;

    @Column(name = "payload", nullable = false, columnDefinition = "TEXT")
    private String payload;

    @Column(name = "signature_header", nullable = false, length = 255)
    private String signatureHeader;

    @Column(name = "signature_valid", nullable = false)
    private boolean signatureValid;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private WebhookStatus status;

    @Column(name = "error_message", length = 300)
    private String errorMessage;

    @Column(name = "event_timestamp")
    private Instant eventTimestamp;

    @Column(name = "received_at", nullable = false)
    private Instant receivedAt;

    @Column(name = "processed_at")
    private Instant processedAt;
}
