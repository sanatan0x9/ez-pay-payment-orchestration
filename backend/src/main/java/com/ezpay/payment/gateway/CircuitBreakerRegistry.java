package com.ezpay.payment.gateway;

import com.ezpay.common.config.EzPayProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Component
@RequiredArgsConstructor
public class CircuitBreakerRegistry {

    public enum State {
        CLOSED,
        OPEN,
        HALF_OPEN
    }

    public record Snapshot(
            String gatewayCode,
            State state,
            int consecutiveFailures,
            long totalRequests,
            long totalFailures,
            double successRatePct,
            int avgLatencyMs,
            Instant openedAt,
            Instant lastFailureAt
    ) {
    }

    private static final class BreakerState {
        State state = State.CLOSED;
        int consecutiveFailures = 0;
        long totalRequests = 0;
        long totalFailures = 0;
        long totalLatencyMs = 0;
        Instant openedAt = null;
        Instant lastFailureAt = null;
    }

    private final EzPayProperties properties;
    private final Map<String, BreakerState> states = new ConcurrentHashMap<>();

    public synchronized boolean allowRequest(String gatewayCode) {
        BreakerState b = states.computeIfAbsent(gatewayCode, k -> new BreakerState());
        if (b.state == State.CLOSED) {
            return true;
        }
        if (b.state == State.OPEN) {
            long cooldown = properties.getCircuitBreaker().getOpenDurationSeconds();
            if (b.openedAt != null && Instant.now().isAfter(b.openedAt.plusSeconds(cooldown))) {
                b.state = State.HALF_OPEN;
                return true;
            }
            return false;
        }
        return true;
    }

    public synchronized void recordSuccess(String gatewayCode) {
        recordSuccess(gatewayCode, 0);
    }

    public synchronized void recordSuccess(String gatewayCode, int latencyMs) {
        BreakerState b = states.computeIfAbsent(gatewayCode, k -> new BreakerState());
        b.totalRequests++;
        b.totalLatencyMs += Math.max(0, latencyMs);
        b.consecutiveFailures = 0;
        b.state = State.CLOSED;
        b.openedAt = null;
    }

    public synchronized void recordRetryableFailure(String gatewayCode) {
        recordRetryableFailure(gatewayCode, 0);
    }

    public synchronized void recordRetryableFailure(String gatewayCode, int latencyMs) {
        BreakerState b = states.computeIfAbsent(gatewayCode, k -> new BreakerState());
        b.totalRequests++;
        b.totalFailures++;
        b.totalLatencyMs += Math.max(0, latencyMs);
        b.consecutiveFailures++;
        b.lastFailureAt = Instant.now();
        int threshold = Math.max(1, properties.getCircuitBreaker().getFailureThreshold());
        if (b.state == State.HALF_OPEN || b.consecutiveFailures >= threshold) {
            b.state = State.OPEN;
            b.openedAt = Instant.now();
        }
    }

    public synchronized void recordBusinessDecline(String gatewayCode) {
        BreakerState b = states.computeIfAbsent(gatewayCode, k -> new BreakerState());
        b.totalRequests++;
        if (b.state == State.HALF_OPEN) {
            b.state = State.CLOSED;
            b.consecutiveFailures = 0;
            b.openedAt = null;
        }
    }

    public synchronized void reset(String gatewayCode) {
        states.put(gatewayCode, new BreakerState());
    }

    public synchronized Snapshot snapshot(String gatewayCode) {
        BreakerState b = states.computeIfAbsent(gatewayCode, k -> new BreakerState());
        if (b.state == State.OPEN && b.openedAt != null
                && Instant.now().isAfter(b.openedAt.plusSeconds(properties.getCircuitBreaker().getOpenDurationSeconds()))) {
            b.state = State.HALF_OPEN;
        }
        double successRate = b.totalRequests == 0
                ? 100.0
                : Math.round(((b.totalRequests - b.totalFailures) * 10000.0) / b.totalRequests) / 100.0;
        int avgLatency = b.totalRequests == 0 ? 0 : (int) (b.totalLatencyMs / b.totalRequests);
        return new Snapshot(
                gatewayCode,
                b.state,
                b.consecutiveFailures,
                b.totalRequests,
                b.totalFailures,
                successRate,
                avgLatency,
                b.openedAt,
                b.lastFailureAt
        );
    }
}
