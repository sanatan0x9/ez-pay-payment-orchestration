package com.ezpay.payment.gateway;

import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.repository.GatewayConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Component("paymentGateways")
@RequiredArgsConstructor
public class GatewayHealthIndicator implements HealthIndicator {

    private final GatewayConfigRepository gatewayConfigRepository;
    private final CircuitBreakerRegistry circuitBreakerRegistry;

    @Override
    public Health health() {
        List<GatewayConfig> configs = gatewayConfigRepository.findAllByOrderByPriorityAscGatewayCodeAsc();
        Map<String, Object> details = new LinkedHashMap<>();
        int healthyCount = 0;
        for (GatewayConfig g : configs) {
            var snap = circuitBreakerRegistry.snapshot(g.getGatewayCode());
            boolean up = g.isEnabled() && snap.state() != CircuitBreakerRegistry.State.OPEN;
            if (up) healthyCount++;
            details.put(g.getGatewayCode(), Map.of(
                    "enabled", g.isEnabled(),
                    "chaosMode", g.getChaosMode().name(),
                    "circuitState", snap.state().name(),
                    "consecutiveFailures", snap.consecutiveFailures()
            ));
        }
        return (healthyCount > 0 ? Health.up() : Health.outOfService())
                .withDetails(details)
                .build();
    }
}
