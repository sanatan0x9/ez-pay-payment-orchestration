package com.ezpay.payment.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "gateway_configs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class GatewayConfig {

    @Id
    @Column(name = "gateway_code", length = 40)
    private String gatewayCode;

    @Column(name = "display_name", nullable = false, length = 100)
    private String displayName;

    @Column(name = "priority", nullable = false)
    private int priority;

    @Column(name = "fee_bps", nullable = false)
    private int feeBps;

    @Column(name = "supported_methods", nullable = false, length = 120)
    private String supportedMethods;

    @Column(name = "enabled", nullable = false)
    private boolean enabled;

    @Enumerated(EnumType.STRING)
    @Column(name = "chaos_mode", nullable = false, length = 30)
    private ChaosMode chaosMode;

    @Column(name = "simulated_latency_ms", nullable = false)
    private int simulatedLatencyMs;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    public boolean supports(PaymentMethod method) {
        if (supportedMethods == null || method == null) return false;
        for (String token : supportedMethods.split(",")) {
            if (token.trim().equalsIgnoreCase(method.name())) {
                return true;
            }
        }
        return false;
    }
}
