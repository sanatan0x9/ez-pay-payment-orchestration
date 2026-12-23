package com.ezpay.wallet.dto;

import com.ezpay.wallet.entity.TransferStatus;

import java.time.Instant;
import java.util.UUID;

public record TransferResponse(
        UUID id,
        UUID sourceWalletId,
        UUID targetWalletId,
        UUID initiatedByUserId,
        long amountPaise,
        String currency,
        TransferStatus status,
        String note,
        UUID journalEntryId,
        Instant createdAt
) {
}
