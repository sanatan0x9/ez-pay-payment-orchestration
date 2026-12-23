package com.ezpay.payment.gateway;

import com.ezpay.payment.entity.ChaosMode;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public abstract class AbstractMockGatewayAdapter implements PaymentGatewayAdapter {

    // Per-adapter idempotency cache so retries with the same gatewayIdempotencyKey never double-charge upstream
    private final Map<String, GatewayResult> idempotencyCache = new ConcurrentHashMap<>();

    protected abstract String referencePrefix();

    protected abstract GatewayResult simulateSpecificBehavior(GatewayRequest request, ChaosMode mode, int latencyMs);

    @Override
    public GatewayResult charge(GatewayRequest request) {
        String token = request.gatewayIdempotencyKey();
        if (token != null && !token.isBlank()) {
            GatewayResult cached = idempotencyCache.get(token);
            if (cached != null && (cached.outcome() == GatewayOutcome.SUCCEEDED || cached.outcome() == GatewayOutcome.PENDING)) {
                return cached;
            }
        }

        int baseLatency = Math.max(0, Math.min(request.config().getSimulatedLatencyMs(), 1500));
        long start = System.currentTimeMillis();
        if (baseLatency > 0) {
            try {
                Thread.sleep(baseLatency);
            } catch (InterruptedException ie) {
                Thread.currentThread().interrupt();
                return GatewayResult.retryableFailure(gatewayCode(), baseLatency,
                        "INTERRUPTED", "Gateway call interrupted");
            }
        }
        int elapsed = (int) Math.max(1, System.currentTimeMillis() - start);
        GatewayResult result = simulateSpecificBehavior(request, request.effectiveChaosMode(), elapsed);

        if (token != null && !token.isBlank()
                && (result.outcome() == GatewayOutcome.SUCCEEDED || result.outcome() == GatewayOutcome.PENDING)) {
            idempotencyCache.put(token, result);
            // Keep bounded memory in long-running processes
            if (idempotencyCache.size() > 5000) {
                idempotencyCache.clear();
            }
        }
        return result;
    }
}
