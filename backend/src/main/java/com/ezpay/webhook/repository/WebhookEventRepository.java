package com.ezpay.webhook.repository;

import com.ezpay.webhook.entity.WebhookEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface WebhookEventRepository extends JpaRepository<WebhookEvent, UUID> {
    Optional<WebhookEvent> findByGatewayCodeAndGatewayEventId(String gatewayCode, String gatewayEventId);
    Page<WebhookEvent> findAllByOrderByReceivedAtDesc(Pageable pageable);
}
