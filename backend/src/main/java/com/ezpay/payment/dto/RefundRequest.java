package com.ezpay.payment.dto;

import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.Size;

public record RefundRequest(
        @Positive(message = "Refund amount must be strictly positive (in paise)")
        long amountPaise,

        @Size(max = 200)
        String reason
) {
}
