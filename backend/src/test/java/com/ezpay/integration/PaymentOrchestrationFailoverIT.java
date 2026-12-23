package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.ledger.service.ReconciliationService;
import com.ezpay.wallet.repository.WalletRepository;
import com.fasterxml.jackson.databind.JsonNode;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class PaymentOrchestrationFailoverIT extends EzPayIntegrationTestBase {

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private ReconciliationService reconciliationService;

    @Test
    void failsOverOnTimeoutStopsOnDeclineTracesSpansAndEnforcesRefundMath() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "fund-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":500000}"))
                .andExpect(status().isOk());

        String corrId = "corr-fo-" + UUID.randomUUID().toString().substring(0, 8);

        // 1. Primary TIMEOUT -> smart routing fails over to GATEWAY_PAY_BETA -> SUCCEEDED (2 attempts)
        String body1 = mockMvc.perform(post("/api/v1/payments")
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "pay-fo-" + UUID.randomUUID())
                        .header("X-Correlation-Id", corrId)
                        .header("X-Chaos-Mode", "TIMEOUT")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceWalletId":"%s",
                                  "merchantName":"Swiggy Demo",
                                  "merchantRef":"ORD-1001",
                                  "amountPaise":100000,
                                  "paymentMethod":"UPI",
                                  "upiVpa":"aarav@ezpay"
                                }
                                """.formatted(acc.wallet().getId())))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Correlation-Id", corrId))
                .andExpect(jsonPath("$.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.selectedGateway").value("GATEWAY_PAY_BETA"))
                .andExpect(jsonPath("$.correlationId").value(corrId))
                .andExpect(jsonPath("$.routingDecision.failoverAttempted").value(true))
                .andExpect(jsonPath("$.attempts.length()").value(2))
                .andExpect(jsonPath("$.attempts[0].status").value("RETRYABLE_FAILURE"))
                .andExpect(jsonPath("$.attempts[1].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.attempts[1].gatewayIdempotencyKey").exists())
                .andReturn().getResponse().getContentAsString();

        JsonNode p1 = objectMapper.readTree(body1);
        String paymentId = p1.get("id").asText();
        assertEquals(400_000L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());

        // Verify distributed trace timeline endpoint
        mockMvc.perform(get("/api/v1/payments/{id}/trace", paymentId)
                        .header("Authorization", acc.bearer()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.correlationId").value(corrId))
                .andExpect(jsonPath("$.routingDecision.failoverAttempted").value(true))
                .andExpect(jsonPath("$.spans.length()").value(8));

        // 2. Partial refund ₹400.00 -> PARTIALLY_REFUNDED
        mockMvc.perform(post("/api/v1/payments/{id}/refunds", paymentId)
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "ref1-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":40000,\"reason\":\"Partial item cancel\"}"))
                .andExpect(status().isCreated());

        // 3. Over-refund ₹700.00 (only ₹600.00 left) -> 409 Conflict
        mockMvc.perform(post("/api/v1/payments/{id}/refunds", paymentId)
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "ref-over-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":70000,\"reason\":\"Too much\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("REFUND_EXCEEDS_CAPTURED"));

        // 4. Final refund ₹600.00 -> REFUNDED, user back to ₹5,000.00
        mockMvc.perform(post("/api/v1/payments/{id}/refunds", paymentId)
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "ref2-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":60000,\"reason\":\"Remainder\"}"))
                .andExpect(status().isCreated());
        assertEquals(500_000L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());

        // 5. Business DECLINED -> NO failover (1 attempt only!), FAILED, escrow released
        String failedBody = mockMvc.perform(post("/api/v1/payments")
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "pay-dec-" + UUID.randomUUID())
                        .header("X-Chaos-Mode", "DECLINED")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "sourceWalletId":"%s",
                                  "merchantName":"Zomato Demo",
                                  "merchantRef":"ORD-1002",
                                  "amountPaise":50000,
                                  "paymentMethod":"UPI"
                                }
                                """.formatted(acc.wallet().getId())))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.status").value("FAILED"))
                .andExpect(jsonPath("$.attempts.length()").value(1))
                .andExpect(jsonPath("$.attempts[0].status").value("DECLINED"))
                .andReturn().getResponse().getContentAsString();

        String failedId = objectMapper.readTree(failedBody).get("id").asText();
        assertEquals(500_000L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());

        // Refunding a FAILED payment -> 409 ILLEGAL_STATE_TRANSITION
        mockMvc.perform(post("/api/v1/payments/{id}/refunds", failedId)
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "ref-bad-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":1000}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("ILLEGAL_STATE_TRANSITION"));

        assertTrue(reconciliationService.reconcile().healthy());
    }
}
