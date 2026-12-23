package com.ezpay.payment.web;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.security.SecurityUtils;
import com.ezpay.common.util.HmacUtil;
import com.ezpay.payment.dto.GatewayHealthResponse;
import com.ezpay.payment.dto.SimulateWebhookRequest;
import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.entity.Payment;
import com.ezpay.payment.gateway.CircuitBreakerRegistry;
import com.ezpay.payment.repository.GatewayConfigRepository;
import com.ezpay.payment.repository.PaymentRepository;
import com.ezpay.webhook.dto.WebhookAckResponse;
import com.ezpay.webhook.service.WebhookService;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/v1/gateways")
@RequiredArgsConstructor
@Tag(name = "Gateways", description = "Live gateway health & HMAC-signed async webhook simulator")
public class GatewaySimulatorController {

    private final GatewayConfigRepository gatewayConfigRepository;
    private final CircuitBreakerRegistry circuitBreakerRegistry;
    private final PaymentRepository paymentRepository;
    private final WebhookService webhookService;
    private final EzPayProperties properties;
    private final ObjectMapper objectMapper;

    @GetMapping("/health")
    @Operation(summary = "List configured payment gateways and live circuit-breaker state")
    public List<GatewayHealthResponse> health() {
        return gatewayConfigRepository.findAllByOrderByPriorityAscGatewayCodeAsc().stream()
                .map(this::toHealth)
                .toList();
    }

    @GetMapping("/system-mode")
    @Operation(summary = "Non-secret runtime mode info (demo indicator & Kafka mode)")
    public Map<String, Object> systemMode() {
        return Map.of(
                "environmentMode", properties.getEnvironmentMode(),
                "kafkaMode", properties.kafkaMode(),
                "simulatedGateways", true
        );
    }

    @PostMapping("/simulate-webhook")
    @Operation(summary = "Generate a properly HMAC-SHA256 signed webhook to resolve a PENDING_GATEWAY payment")
    public WebhookAckResponse simulateWebhook(@Valid @RequestBody SimulateWebhookRequest req) {
        AuthPrincipal principal = SecurityUtils.requirePrincipal();
        Payment payment = paymentRepository.findById(req.paymentId())
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Payment not found"));
        if (!principal.isAdmin() && !Objects.equals(payment.getUserId(), principal.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this payment");
        }
        String gw = payment.getSelectedGateway() != null ? payment.getSelectedGateway() : "GATEWAY_UPI_ALPHA";
        String secret = properties.getWebhook().getSecrets().get(gw);
        if (secret == null) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "No webhook secret configured for " + gw);
        }

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("eventId", "sim-" + UUID.randomUUID().toString().substring(0, 12));
        body.put("eventType", req.eventType());
        body.put("paymentId", payment.getId().toString());
        body.put("gatewayReference", payment.getGatewayReference() != null
                ? payment.getGatewayReference() : "SIM-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        if ("PAYMENT_FAILED".equalsIgnoreCase(req.eventType())) {
            body.put("failureCode", req.failureCode() != null && !req.failureCode().isBlank()
                    ? req.failureCode() : "UPI_COLLECT_EXPIRED");
            body.put("failureMessage", req.failureMessage() != null && !req.failureMessage().isBlank()
                    ? req.failureMessage() : "Customer did not approve UPI collect request in time");
        }

        String rawJson;
        try {
            rawJson = objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Failed to build simulated webhook payload", ex);
        }
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String signature = HmacUtil.signHex(secret, timestamp + "." + rawJson);
        return webhookService.processWebhook(gw, signature, timestamp, rawJson);
    }

    public GatewayHealthResponse toHealth(GatewayConfig g) {
        var snap = circuitBreakerRegistry.snapshot(g.getGatewayCode());
        return new GatewayHealthResponse(
                g.getGatewayCode(),
                g.getDisplayName(),
                g.getPriority(),
                g.getFeeBps(),
                g.getSupportedMethods(),
                g.isEnabled(),
                g.getChaosMode(),
                g.getSimulatedLatencyMs(),
                snap.state(),
                snap.consecutiveFailures(),
                snap.totalRequests(),
                snap.totalFailures(),
                snap.successRatePct(),
                snap.avgLatencyMs(),
                g.getUpdatedAt()
        );
    }
}
