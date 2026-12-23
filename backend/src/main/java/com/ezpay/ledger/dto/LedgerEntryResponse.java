package com.ezpay.ledger.dto;

import com.ezpay.ledger.entity.EntryDirection;

import java.time.Instant;
import java.util.UUID;

public record LedgerEntryResponse(
        UUID id,
        UUID journalEntryId,
        UUID walletId,
        EntryDirection direction,
        long amountPaise,
        String currency,
        long balanceAfterPaise,
        Instant createdAt
) {
}
