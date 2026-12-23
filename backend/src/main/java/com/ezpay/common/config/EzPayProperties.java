package com.ezpay.common.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

@Data
@ConfigurationProperties(prefix = "ezpay")
public class EzPayProperties {

    private String environmentMode = "LOCAL_FULL_STACK";
    private Jwt jwt = new Jwt();
    private Cors cors = new Cors();
    private Webhook webhook = new Webhook();
    private RateLimit rateLimit = new RateLimit();
    private Kafka kafka = new Kafka();
    private CircuitBreaker circuitBreaker = new CircuitBreaker();
    private Seed seed = new Seed();

    public String kafkaMode() {
        return kafka.isEnabled() ? "ACTIVE" : "OUTBOX_STORED_ONLY";
    }

    @Data
    public static class Jwt {
        private String secret;
        private long expirationSeconds = 3600;
        private String issuer = "ez-pay-platform";
    }

    @Data
    public static class Cors {
        private List<String> allowedOrigins = List.of("http://localhost:3000");
    }

    @Data
    public static class Webhook {
        private long maxSkewSeconds = 300;
        private Map<String, String> secrets = new HashMap<>();
    }

    @Data
    public static class RateLimit {
        private boolean enabled = true;
        private int generalPerMinute = 300;
        private int authPerMinute = 60;
    }

    @Data
    public static class Kafka {
        private boolean enabled = true;
        private String topic = "ezpay.events";
        private String dltTopic = "ezpay.events.DLT";
        private long outboxPollMs = 1000;
        private int outboxBatchSize = 25;
        private int outboxMaxRetries = 5;
    }

    @Data
    public static class CircuitBreaker {
        private int failureThreshold = 3;
        private long openDurationSeconds = 20;
    }

    @Data
    public static class Seed {
        private boolean enabled = true;
        private String adminPassword = "";
        private String demoUserPassword = "";
    }
}
