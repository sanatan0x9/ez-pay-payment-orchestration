package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.wallet.repository.WalletRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class IdempotencyIT extends EzPayIntegrationTestBase {

    @Autowired
    private WalletRepository walletRepository;

    @Test
    void enforcesMissingKey3xSequentialReplayAndHashMismatch() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        String key = "idem-seq-" + UUID.randomUUID();

        // Missing key -> 400
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":50000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REQUIRED"));

        // 1st execution
        String firstBody = mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":50000,\"note\":\"Topup\"}"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist("Idempotent-Replay"))
                .andReturn().getResponse().getContentAsString();

        // 2nd & 3rd sequential identical requests -> exact replay with Idempotent-Replay: true
        for (int i = 0; i < 2; i++) {
            mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                            .header("Authorization", acc.bearer())
                            .header("Idempotency-Key", key)
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"amountPaise\":50000,\"note\":\"Topup\"}"))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Idempotent-Replay", "true"))
                    .andExpect(content().string(firstBody));
        }

        assertEquals(50_000L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());

        // Same key + different payload -> 409 Conflict
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", key)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":75000,\"note\":\"Topup\"}"))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("IDEMPOTENCY_KEY_REUSED_DIFFERENT_PAYLOAD"));
    }

    @Test
    void handles20SimultaneousIdenticalRequestsDebitedExactlyOnce() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        String key = "idem-20x-" + UUID.randomUUID();
        int concurrency = 20;

        ExecutorService pool = Executors.newFixedThreadPool(concurrency);
        CountDownLatch ready = new CountDownLatch(concurrency);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger freshOk = new AtomicInteger();
        AtomicInteger replayedOk = new AtomicInteger();
        AtomicInteger inProgressConflict = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < concurrency; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    var resp = mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                                    .header("Authorization", acc.bearer())
                                    .header("Idempotency-Key", key)
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"amountPaise\":10000,\"note\":\"Burst 20x\"}"))
                            .andReturn().getResponse();
                    int status = resp.getStatus();
                    if (status == 200) {
                        if ("true".equals(resp.getHeader("Idempotent-Replay"))) {
                            replayedOk.incrementAndGet();
                        } else {
                            freshOk.incrementAndGet();
                        }
                    } else if (status == 409) {
                        inProgressConflict.incrementAndGet();
                    } else {
                        fail("Unexpected status during 20x identical burst: " + status + " body=" + resp.getContentAsString());
                    }
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        assertTrue(ready.await(5, TimeUnit.SECONDS));
        start.countDown();
        for (Future<?> f : futures) {
            f.get(30, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(1, freshOk.get(), "Exactly 1 fresh execution must occur");
        assertEquals(concurrency - 1, replayedOk.get() + inProgressConflict.get(),
                "Remaining 19 requests must either replay cleanly or return 409 IN_PROGRESS");
        // Balance must reflect EXACTLY ONE deposit (₹100.00 = 10000 paise)
        assertEquals(10_000L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());
    }
}
