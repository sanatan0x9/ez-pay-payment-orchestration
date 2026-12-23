package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.ledger.service.ReconciliationService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class ConcurrencyTransferIT extends EzPayIntegrationTestBase {

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private ReconciliationService reconciliationService;

    @Test
    void handles100SimultaneousTransfersAcrossMultipleWalletsWithoutDeadlocks() throws Exception {
        int walletCount = 5;
        long seedPerWallet = 1_000_000L; // ₹10,000.00 each -> ₹50,000.00 total conserved
        List<TestAccount> accounts = new ArrayList<>();
        for (int i = 0; i < walletCount; i++) {
            TestAccount acc = createAccount(Role.USER);
            accounts.add(acc);
            mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                            .header("Authorization", acc.bearer())
                            .header("Idempotency-Key", "seed100-" + UUID.randomUUID())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"amountPaise\":" + seedPerWallet + "}"))
                    .andExpect(status().isOk());
        }

        // Self-transfer rejected cleanly
        mockMvc.perform(post("/api/v1/transfers")
                        .header("Authorization", accounts.get(0).bearer())
                        .header("Idempotency-Key", "self-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"sourceWalletId\":\"" + accounts.get(0).wallet().getId()
                                + "\",\"targetWalletId\":\"" + accounts.get(0).wallet().getId()
                                + "\",\"amountPaise\":1000}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("SELF_TRANSFER_NOT_ALLOWED"));

        int totalTransfers = 100;
        ExecutorService pool = Executors.newFixedThreadPool(20);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger succeeded = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < totalTransfers; i++) {
            int srcIdx = i % walletCount;
            int dstIdx = (i % 2 == 0) ? (srcIdx + 1) % walletCount : (srcIdx + walletCount - 1) % walletCount;
            TestAccount src = accounts.get(srcIdx);
            TestAccount dst = accounts.get(dstIdx);
            int idx = i;
            futures.add(pool.submit(() -> {
                try {
                    start.await(5, TimeUnit.SECONDS);
                    var res = mockMvc.perform(post("/api/v1/transfers")
                                    .header("Authorization", src.bearer())
                                    .header("Idempotency-Key", "tx100-" + idx + "-" + UUID.randomUUID())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"sourceWalletId\":\"" + src.wallet().getId()
                                            + "\",\"targetWalletId\":\"" + dst.wallet().getId()
                                            + "\",\"amountPaise\":1000}"))
                            .andReturn().getResponse();
                    assertEquals(201, res.getStatus(), "Transfer #" + idx + " failed: " + res.getContentAsString());
                    succeeded.incrementAndGet();
                } catch (Exception e) {
                    throw new RuntimeException(e);
                }
            }));
        }

        start.countDown();
        for (Future<?> f : futures) {
            f.get(60, TimeUnit.SECONDS);
        }
        pool.shutdown();

        assertEquals(totalTransfers, succeeded.get());
        long totalAfter = 0;
        for (TestAccount acc : accounts) {
            long b = walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise();
            assertTrue(b >= 0, "Wallet balance went negative: " + b);
            totalAfter += b;
        }
        assertEquals(walletCount * seedPerWallet, totalAfter, "Total paise across all wallets must be strictly conserved");
        assertTrue(reconciliationService.reconcile().healthy());
    }

    @Test
    void twoSimultaneousWithdrawalsCoveringOnlyOneAllowsExactlyOne() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "wd2-seed-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":50000}"))
                .andExpect(status().isOk());

        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger okCount = new AtomicInteger();
        AtomicInteger insufficientCount = new AtomicInteger();
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    var res = mockMvc.perform(post("/api/v1/wallets/{id}/withdraw", acc.wallet().getId())
                                    .header("Authorization", acc.bearer())
                                    .header("Idempotency-Key", "wd2-" + UUID.randomUUID())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"amountPaise\":50000}"))
                            .andReturn().getResponse();
                    if (res.getStatus() == 200) {
                        okCount.incrementAndGet();
                    } else if (res.getStatus() == 422 && res.getContentAsString().contains("INSUFFICIENT_FUNDS")) {
                        insufficientCount.incrementAndGet();
                    } else {
                        fail("Unexpected status: " + res.getStatus() + " body=" + res.getContentAsString());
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

        assertEquals(1, okCount.get(), "Exactly 1 withdrawal must succeed");
        assertEquals(1, insufficientCount.get(), "Exactly 1 withdrawal must fail with INSUFFICIENT_FUNDS");
        assertEquals(0L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());
        assertTrue(reconciliationService.reconcile().healthy());
    }

    @Test
    void concurrentDepositsPreserveExactBalance() throws Exception {
        TestAccount acc = createAccount(Role.USER);
        int count = 20;
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < count; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                try {
                    start.await(5, TimeUnit.SECONDS);
                    var res = mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                                    .header("Authorization", acc.bearer())
                                    .header("Idempotency-Key", "dep-conc-" + UUID.randomUUID())
                                    .contentType(MediaType.APPLICATION_JSON)
                                    .content("{\"amountPaise\":1000}"))
                            .andReturn().getResponse();
                    assertEquals(200, res.getStatus());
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

        assertEquals(count * 1000L, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());
        assertTrue(reconciliationService.reconcile().healthy());
    }
}
