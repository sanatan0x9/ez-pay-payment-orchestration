package com.ezpay.webhook.service;

import com.ezpay.common.config.EzPayProperties;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.stereotype.Component;

@Component("eventBus")
@RequiredArgsConstructor
public class KafkaModeHealthIndicator implements HealthIndicator {

    private final EzPayProperties properties;
    private final ChaosControlService chaosControlService;

    @Override
    public Health health() {
        return Health.up()
                .withDetail("kafkaMode", properties.kafkaMode())
                .withDetail("kafkaPublishPaused", chaosControlService.isKafkaPublishPaused())
                .withDetail("environmentMode", properties.getEnvironmentMode())
                .build();
    }
}
