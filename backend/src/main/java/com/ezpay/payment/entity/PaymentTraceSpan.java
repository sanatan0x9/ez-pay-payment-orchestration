package com.ezpay.payment.entity;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payment_trace_spans")
@Getter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class PaymentTraceSpan {

    @Id
    private UUID id;

    @Column(name = "payment_id", nullable = false)
    private UUID paymentId;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "stage", nullable = false, length = 40)
    private String stage;

    @Column(name = "status", nullable = false, length = 25)
    private String status;

    @Column(name = "latency_ms", nullable = false)
    private int latencyMs;

    @Column(name = "detail", length = 400)
    private String detail;

    @Column(name = "error", length = 400)
    private String error;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;
}
