package com.ezpay.wallet.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

import java.util.UUID;

public record TransferRequest(
        @NotNull(message = "Source wallet ID is required")
        UUID sourceWalletId,

        UUID targetWalletId,

        @Size(max = 100)
        String targetUpiHandle,

        @Positive(message = "Transfer amount must be strictly positive (in paise)")
        @Max(value = 100_000_000L, message = "Single transfer limit is ₹10,00,000.00 (100000000 paise)")
        long amountPaise,

        @Size(max = 200)
        String note
) {
}
