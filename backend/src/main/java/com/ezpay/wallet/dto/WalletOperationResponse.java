package com.ezpay.wallet.dto;

import java.time.Instant;
import java.util.UUID;

public record WalletOperationResponse(
        UUID walletId,
        UUID journalEntryId,
        String operationType,
        long amountPaise,
        long balanceAfterPaise,
        String currency,
        String note,
        Instant occurredAt
) {
}
