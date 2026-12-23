package com.ezpay.wallet.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateWalletRequest(
        @NotBlank(message = "Wallet label is required")
        @Size(min = 2, max = 100)
        String label
) {
}
