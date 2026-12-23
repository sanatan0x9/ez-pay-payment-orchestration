package com.ezpay.admin.dto;

public record RollbackSimulationResponse(
        boolean rolledBackCleanly,
        long beforeTotalDebitsPaise,
        long afterTotalDebitsPaise,
        long beforeTotalCreditsPaise,
        long afterTotalCreditsPaise,
        boolean ledgerHealthyAfter,
        String detail
) {
}
