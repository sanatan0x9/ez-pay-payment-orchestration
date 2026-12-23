package com.ezpay.payment.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

import java.util.UUID;

public record SimulateWebhookRequest(
        @NotNull UUID paymentId,
        @NotBlank @Pattern(regexp = "PAYMENT_SUCCEEDED|PAYMENT_FAILED", message = "eventType must be PAYMENT_SUCCEEDED or PAYMENT_FAILED")
        String eventType,
        String failureCode,
        String failureMessage
) {
}
