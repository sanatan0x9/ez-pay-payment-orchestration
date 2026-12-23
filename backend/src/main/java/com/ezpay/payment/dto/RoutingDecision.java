package com.ezpay.payment.dto;

import java.util.List;

public record RoutingDecision(
        String selectedGateway,
        String reason,
        boolean failoverAttempted,
        List<CandidateScore> candidatesConsidered
) {
    public record CandidateScore(
            String gatewayCode,
            int score,
            int priority,
            int feeBps,
            double successRatePct,
            int avgLatencyMs,
            String circuitState,
            boolean eligible,
            String note
    ) {
    }
}
