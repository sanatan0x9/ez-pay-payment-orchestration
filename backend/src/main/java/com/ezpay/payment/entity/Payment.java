package com.ezpay.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;
import java.util.UUID;

@Entity
@Table(name = "payments")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Payment {

    @Id
    private UUID id;

    @Column(name = "merchant_ref", nullable = false, length = 100)
    private String merchantRef;

    @Column(name = "merchant_name", nullable = false, length = 150)
    private String merchantName;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "source_wallet_id", nullable = false)
    private UUID sourceWalletId;

    @Column(name = "amount_paise", nullable = false)
    private long amountPaise;

    @Column(name = "captured_paise", nullable = false)
    private long capturedPaise;

    @Column(name = "refunded_paise", nullable = false)
    private long refundedPaise;

    @Column(name = "fee_paise", nullable = false)
    private long feePaise;

    @Column(name = "refunded_fee_paise", nullable = false)
    private long refundedFeePaise;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Enumerated(EnumType.STRING)
    @Column(name = "payment_method", nullable = false, length = 20)
    private PaymentMethod paymentMethod;

    @Column(name = "upi_vpa", length = 120)
    private String upiVpa;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 25)
    private PaymentStatus status;

    @Column(name = "selected_gateway", length = 40)
    private String selectedGateway;

    @Column(name = "gateway_reference", length = 120)
    private String gatewayReference;

    @Column(name = "failure_code", length = 60)
    private String failureCode;

    @Column(name = "failure_message", length = 300)
    private String failureMessage;

    @Column(name = "requested_chaos_mode", length = 30)
    private String requestedChaosMode;

    @Column(name = "reserve_journal_id")
    private UUID reserveJournalId;

    @Column(name = "settlement_journal_id")
    private UUID settlementJournalId;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "request_id", length = 64)
    private String requestId;

    @Column(name = "routing_decision", columnDefinition = "TEXT")
    private String routingDecision;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
