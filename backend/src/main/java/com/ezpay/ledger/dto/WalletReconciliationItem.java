package com.ezpay.ledger.dto;

import java.util.UUID;

public record WalletReconciliationItem(
        UUID walletId,
        String walletType,
        String label,
        long cachedBalancePaise,
        long ledgerBalancePaise,
        long driftPaise,
        boolean matched
) {
}
