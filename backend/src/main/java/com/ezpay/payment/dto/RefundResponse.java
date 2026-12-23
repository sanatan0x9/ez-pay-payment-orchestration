package com.ezpay.payment.dto;

import com.ezpay.payment.entity.RefundStatus;

import java.time.Instant;
import java.util.UUID;

public record RefundResponse(
        UUID id,
        UUID paymentId,
        UUID requestedByUserId,
        long amountPaise,
        long feeRefundPaise,
        long settlementRefundPaise,
        String reason,
        RefundStatus status,
        UUID journalEntryId,
        Instant createdAt
) {
}
