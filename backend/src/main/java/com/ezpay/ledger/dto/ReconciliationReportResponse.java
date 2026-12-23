package com.ezpay.ledger.dto;

import java.time.Instant;
import java.util.List;

public record ReconciliationReportResponse(
        Instant checkedAt,
        boolean healthy,
        long totalDebitsPaise,
        long totalCreditsPaise,
        long globalLedgerImbalancePaise,
        long sumAllWalletBalancesPaise,
        int walletsChecked,
        int mismatchedWallets,
        List<WalletReconciliationItem> items
) {
}
