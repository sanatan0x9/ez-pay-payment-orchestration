package com.ezpay.payment.dto;

import com.ezpay.payment.entity.PaymentMethod;
import com.ezpay.payment.entity.PaymentStatus;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record PaymentResponse(
        UUID id,
        String merchantRef,
        String merchantName,
        UUID userId,
        UUID sourceWalletId,
        long amountPaise,
        long capturedPaise,
        long refundedPaise,
        long feePaise,
        long refundedFeePaise,
        String currency,
        PaymentMethod paymentMethod,
        String upiVpa,
        PaymentStatus status,
        String selectedGateway,
        String gatewayReference,
        String failureCode,
        String failureMessage,
        String requestedChaosMode,
        UUID reserveJournalId,
        UUID settlementJournalId,
        String correlationId,
        String requestId,
        RoutingDecision routingDecision,
        Instant createdAt,
        Instant updatedAt,
        List<PaymentAttemptResponse> attempts,
        List<RefundResponse> refunds
) {
}
