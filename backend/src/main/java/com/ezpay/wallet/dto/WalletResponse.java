package com.ezpay.wallet.dto;

import com.ezpay.wallet.entity.WalletStatus;
import com.ezpay.wallet.entity.WalletType;

import java.time.Instant;
import java.util.UUID;

public record WalletResponse(
        UUID id,
        UUID ownerUserId,
        WalletType walletType,
        String currency,
        String label,
        long balancePaise,
        WalletStatus status,
        Instant createdAt,
        Instant updatedAt
) {
}
