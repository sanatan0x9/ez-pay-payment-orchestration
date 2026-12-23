package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.common.util.HmacUtil;
import com.ezpay.ledger.service.ReconciliationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;

import java.time.Instant;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class WebhookVerificationIT extends EzPayIntegrationTestBase {

    @Value("${ezpay.webhook.secrets.GATEWAY_UPI_ALPHA}")
    private String alphaSecret;

    @Autowired
    private ReconciliationService reconciliationService;

    @Test
    void verifiesSignatureTimestampAndDeduplicatesEvents() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "wh-fund-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":200000}"))
                .andExpect(status().isOk());

        // Create PENDING_GATEWAY payment via PENDING_ASYNC chaos mode
        String created = mockMvc.perform(post("/api/v1/payments")
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "wh-pay-" + UUID.randomUUID())
                        .header("X-Chaos-Mode", "PENDING_ASYNC")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceWalletId":"%s",
                                  "merchantName":"RazorDemo Store",
                                  "merchantRef":"ASYNC-1",
                                  "amountPaise":100000,
                                  "paymentMethod":"UPI"
                                }
                                """.formatted(acc.wallet().getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("PENDING_GATEWAY"))
                .andReturn().getResponse().getContentAsString();

        String paymentId = objectMapper.readTree(created).get("id").asText();
        String eventId = "evt-" + UUID.randomUUID();
        String rawPayload = "{\"eventId\":\"" + eventId + "\",\"eventType\":\"PAYMENT_SUCCEEDED\",\"paymentId\":\""
                + paymentId + "\",\"gatewayReference\":\"ALP-WH-1\"}";
        String ts = String.valueOf(Instant.now().getEpochSecond());
        String badTs = String.valueOf(Instant.now().minusSeconds(900).getEpochSecond());
        String validSig = HmacUtil.signHex(alphaSecret, ts + "." + rawPayload);

        // Invalid signature -> 401
        mockMvc.perform(post("/api/v1/webhooks/GATEWAY_UPI_ALPHA")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", "deadbeef")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rawPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("INVALID_WEBHOOK_SIGNATURE"));

        // Stale timestamp -> 401
        mockMvc.perform(post("/api/v1/webhooks/GATEWAY_UPI_ALPHA")
                        .header("X-Timestamp", badTs)
                        .header("X-Signature", HmacUtil.signHex(alphaSecret, badTs + "." + rawPayload))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rawPayload))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.errorCode").value("STALE_WEBHOOK_TIMESTAMP"));

        // Valid signature -> PROCESSED
        mockMvc.perform(post("/api/v1/webhooks/GATEWAY_UPI_ALPHA")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rawPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PROCESSED"));

        // Payment is now SUCCEEDED
        mockMvc.perform(get("/api/v1/payments/{id}", paymentId)
                        .header("Authorization", acc.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("SUCCEEDED"));

        // Duplicate webhook eventId -> DUPLICATE (not double-settled!)
        mockMvc.perform(post("/api/v1/webhooks/GATEWAY_UPI_ALPHA")
                        .header("X-Timestamp", ts)
                        .header("X-Signature", validSig)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(rawPayload))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("DUPLICATE"));

        assertTrue(reconciliationService.reconcile().healthy());
    }
}
