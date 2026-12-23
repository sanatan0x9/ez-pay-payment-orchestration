package com.ezpay.payment.gateway;

import com.ezpay.payment.entity.ChaosMode;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class GatewayBetaAdapter extends AbstractMockGatewayAdapter {

    public static final String CODE = "GATEWAY_PAY_BETA";

    @Override
    public String gatewayCode() {
        return CODE;
    }

    @Override
    protected String referencePrefix() {
        return "BET";
    }

    @Override
    protected GatewayResult simulateSpecificBehavior(GatewayRequest request, ChaosMode mode, int latencyMs) {
        String ref = referencePrefix() + "-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();
        return switch (mode) {
            case NORMAL -> GatewayResult.succeeded(CODE, latencyMs, ref);
            case PENDING_ASYNC -> GatewayResult.pending(CODE, latencyMs, ref);
            case TIMEOUT -> GatewayResult.retryableFailure(CODE, latencyMs + 250,
                    "GATEWAY_TIMEOUT", "Beta payment switch read timeout");
            case SERVER_ERROR -> GatewayResult.retryableFailure(CODE, latencyMs,
                    "GATEWAY_502", "Beta payment switch returned HTTP 502 Bad Gateway");
            case DECLINED -> GatewayResult.declined(CODE, latencyMs,
                    "INSUFFICIENT_FUNDS", "Customer account declined due to insufficient funds (non-retryable)");
        };
    }
}
