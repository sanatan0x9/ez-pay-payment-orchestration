package com.ezpay.ledger.dto;

import com.ezpay.ledger.entity.ReferenceType;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

public record JournalEntryResponse(
        UUID id,
        ReferenceType referenceType,
        UUID referenceId,
        String currency,
        String description,
        UUID createdByUserId,
        Instant createdAt,
        long totalDebitsPaise,
        long totalCreditsPaise,
        boolean balanced,
        List<LedgerEntryResponse> entries
) {
}
