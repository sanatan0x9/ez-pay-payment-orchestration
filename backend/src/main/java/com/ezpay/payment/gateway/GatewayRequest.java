package com.ezpay.payment.gateway;

import com.ezpay.payment.entity.ChaosMode;
import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.entity.PaymentMethod;

import java.util.UUID;

public record GatewayRequest(
        UUID paymentId,
        long amountPaise,
        String currency,
        PaymentMethod paymentMethod,
        String upiVpa,
        String merchantRef,
        String gatewayIdempotencyKey,
        GatewayConfig config,
        ChaosMode chaosOverride
) {
    public ChaosMode effectiveChaosMode() {
        return chaosOverride != null ? chaosOverride : config.getChaosMode();
    }
}
