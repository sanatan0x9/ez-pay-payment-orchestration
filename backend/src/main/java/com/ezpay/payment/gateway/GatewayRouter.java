package com.ezpay.payment.gateway;

import com.ezpay.payment.dto.RoutingDecision;
import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.entity.PaymentMethod;
import com.ezpay.payment.repository.GatewayConfigRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Component
@RequiredArgsConstructor
public class GatewayRouter {

    public record RoutePlan(List<GatewayConfig> candidates, RoutingDecision decision) {
    }

    private final GatewayConfigRepository gatewayConfigRepository;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final List<PaymentGatewayAdapter> adapters;

    /**
     * Scores every configured gateway using:
     * - Circuit breaker state (OPEN excluded, HALF_OPEN penalized)
     * - Rolling success rate
     * - Method affinity (primary method bonus)
     * - Configured priority & fee bps
     * - Average observed latency (or configured baseline)
     */
    public RoutePlan plan(PaymentMethod method, String preferredGateway) {
        List<GatewayConfig> all = gatewayConfigRepository.findAllByOrderByPriorityAscGatewayCodeAsc();
        List<RoutingDecision.CandidateScore> scores = new ArrayList<>();
        Map<String, Integer> scoreByCode = new HashMap<>();
        List<GatewayConfig> eligible = new ArrayList<>();

        for (GatewayConfig g : all) {
            var snap = circuitBreakerRegistry.snapshot(g.getGatewayCode());
            boolean allowed = g.isEnabled() && g.supports(method) && circuitBreakerRegistry.allowRequest(g.getGatewayCode());
            int avgLatency = snap.avgLatencyMs() > 0 ? snap.avgLatencyMs() : g.getSimulatedLatencyMs();

            int score = 1000;
            StringBuilder note = new StringBuilder();
            if (preferredGateway != null && g.getGatewayCode().equalsIgnoreCase(preferredGateway)) {
                score += 400;
                note.append("preferred+");
            }
            if (hasPrimaryAffinity(g, method)) {
                score += 120;
                note.append("primary-affinity+");
            }
            score -= (g.getPriority() * 25);
            score -= (g.getFeeBps() / 10);
            score -= Math.min(100, avgLatency / 10);
            score += (int) Math.round(snap.successRatePct() * 1.5);
            if (snap.state() == CircuitBreakerRegistry.State.HALF_OPEN) {
                score -= 200;
                note.append("half-open-penalty;");
            }

            if (!g.isEnabled()) {
                note.append("disabled");
            } else if (!g.supports(method)) {
                note.append("method-unsupported");
            } else if (snap.state() == CircuitBreakerRegistry.State.OPEN) {
                note.append("circuit-open");
            } else {
                eligible.add(g);
                scoreByCode.put(g.getGatewayCode(), score);
                note.append("eligible");
            }

            scores.add(new RoutingDecision.CandidateScore(
                    g.getGatewayCode(),
                    allowed ? score : 0,
                    g.getPriority(),
                    g.getFeeBps(),
                    snap.successRatePct(),
                    avgLatency,
                    snap.state().name(),
                    allowed,
                    note.toString()
            ));
        }

        eligible.sort(Comparator.comparingInt((GatewayConfig g) -> scoreByCode.getOrDefault(g.getGatewayCode(), 0)).reversed()
                .thenComparingInt(GatewayConfig::getPriority)
                .thenComparing(GatewayConfig::getGatewayCode));

        String selected = eligible.isEmpty() ? null : eligible.get(0).getGatewayCode();
        String reason = eligible.isEmpty()
                ? "No healthy eligible gateways for " + method
                : "Selected " + selected + " (score=" + scoreByCode.get(selected)
                        + ", method=" + method
                        + (preferredGateway != null ? ", preferred=" + preferredGateway : "") + ")";

        RoutingDecision decision = new RoutingDecision(selected, reason, false, scores);
        return new RoutePlan(eligible, decision);
    }

    public List<GatewayConfig> selectCandidates(PaymentMethod method, String preferredGateway) {
        return plan(method, preferredGateway).candidates();
    }

    public Optional<PaymentGatewayAdapter> adapterFor(String gatewayCode) {
        Map<String, PaymentGatewayAdapter> map = adapters.stream()
                .collect(Collectors.toMap(PaymentGatewayAdapter::gatewayCode, Function.identity()));
        return Optional.ofNullable(map.get(gatewayCode));
    }

    private boolean hasPrimaryAffinity(GatewayConfig config, PaymentMethod method) {
        String methods = config.getSupportedMethods();
        if (methods == null || methods.isBlank()) return false;
        String first = methods.split(",")[0].trim();
        return first.equalsIgnoreCase(method.name());
    }
}
