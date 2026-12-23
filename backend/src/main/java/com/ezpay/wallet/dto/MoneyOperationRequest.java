package com.ezpay.wallet.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record MoneyOperationRequest(
        @Positive(message = "Amount must be strictly positive (in paise)")
        @Max(value = 100_000_000L, message = "Single operation limit is ₹10,00,000.00 (100000000 paise)")
        long amountPaise,

        @Size(max = 200)
        String note
) {
}
