package com.ezpay.payment.dto;

import java.util.List;
import java.util.UUID;

public record PaymentTraceResponse(
        UUID paymentId,
        String correlationId,
        String requestId,
        String status,
        String kafkaMode,
        RoutingDecision routingDecision,
        List<PaymentTraceSpanResponse> spans
) {
}
