package com.ezpay.admin.dto;

import com.ezpay.payment.dto.GatewayHealthResponse;

import java.time.Instant;
import java.util.List;

public record AdminOverviewResponse(
        String environmentMode,
        String kafkaMode,
        boolean kafkaPublishPaused,
        Instant kafkaPauseExpiresAt,
        long totalUsers,
        long totalWallets,
        long totalPayments,
        long totalTransfers,
        long outboxPending,
        long outboxPublished,
        long outboxFailed,
        long deadLetterCount,
        boolean ledgerHealthy,
        long totalDebitsPaise,
        long totalCreditsPaise,
        long clearingBalancePaise,
        long escrowBalancePaise,
        long settlementBalancePaise,
        long feeRevenuePaise,
        List<GatewayHealthResponse> gateways
) {
}
