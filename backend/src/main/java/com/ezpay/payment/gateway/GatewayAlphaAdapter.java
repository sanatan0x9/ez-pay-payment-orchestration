package com.ezpay.payment.gateway;

import com.ezpay.payment.entity.ChaosMode;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class GatewayAlphaAdapter extends AbstractMockGatewayAdapter {

    public static final String CODE = "GATEWAY_UPI_ALPHA";

    @Override
    public String gatewayCode() {
        return CODE;
    }

    @Override
    protected String referencePrefix() {
        return "ALP";
    }

    @Override
    protected GatewayResult simulateSpecificBehavior(GatewayRequest request, ChaosMode mode, int latencyMs) {
        String ref = referencePrefix() + "-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase();
        return switch (mode) {
            case NORMAL -> GatewayResult.succeeded(CODE, latencyMs, ref);
            case PENDING_ASYNC -> GatewayResult.pending(CODE, latencyMs, ref);
            case TIMEOUT -> GatewayResult.retryableFailure(CODE, latencyMs + 250,
                    "GATEWAY_TIMEOUT", "Alpha UPI switch timed out waiting for NPCI response");
            case SERVER_ERROR -> GatewayResult.retryableFailure(CODE, latencyMs,
                    "GATEWAY_503", "Alpha gateway returned HTTP 503 Service Unavailable");
            case DECLINED -> GatewayResult.declined(CODE, latencyMs,
                    "BANK_DECLINED", "Issuing bank declined transaction (non-retryable)");
        };
    }
}
