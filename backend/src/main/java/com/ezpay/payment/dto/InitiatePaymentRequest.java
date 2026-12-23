package com.ezpay.payment.dto;

import com.ezpay.payment.entity.PaymentMethod;
import jakarta.validation.constraints.*;

import java.util.UUID;

public record InitiatePaymentRequest(
        @NotNull(message = "Source wallet ID is required")
        UUID sourceWalletId,

        @NotBlank(message = "Merchant name is required")
        @Size(min = 2, max = 120)
        String merchantName,

        @NotBlank(message = "Merchant reference is required")
        @Size(min = 2, max = 80)
        String merchantRef,

        @Positive(message = "Payment amount must be strictly positive (in paise)")
        @Max(value = 100_000_000L, message = "Maximum single payment is ₹10,00,000.00")
        long amountPaise,

        @NotNull(message = "Payment method is required")
        PaymentMethod paymentMethod,

        @Size(max = 120)
        String upiVpa,

        @Size(max = 40)
        String preferredGateway
) {
}
