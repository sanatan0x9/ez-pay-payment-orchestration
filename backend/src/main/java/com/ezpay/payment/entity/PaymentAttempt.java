package com.ezpay.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_attempts")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentAttempt {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "gateway_code", nullable = false, length = 40)
    private String gatewayCode;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private AttemptStatus status;

    @Column(name = "retryable", nullable = false)
    private boolean retryable;

    @Column(name = "latency_ms", nullable = false)
    private int latencyMs;

    @Column(name = "gateway_reference", length = 120)
    private String gatewayReference;

    @Column(name = "error_code", length = 60)
    private String errorCode;

    @Column(name = "error_message", length = 300)
    private String errorMessage;

    @Column(name = "gateway_idempotency_key", length = 120)
    private String gatewayIdempotencyKey;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
