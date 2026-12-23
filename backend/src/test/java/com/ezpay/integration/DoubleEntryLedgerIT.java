package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.ledger.service.ReconciliationService;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.repository.WalletRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.transaction.support.TransactionTemplate;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DoubleEntryLedgerIT extends EzPayIntegrationTestBase {

    @Autowired
    private ReconciliationService reconciliationService;

    @Autowired
    private LedgerService ledgerService;

    @Autowired
    private WalletRepository walletRepository;

    @Autowired
    private TransactionTemplate transactionTemplate;

    @Test
    void ledgerEntriesStayBalancedImmutableAndRollbackAtomically() throws Exception {
        TestAccount acc = createAccount(Role.USER);

        // Deposit ₹1,000.00 (100000 paise)
        mockMvc.perform(post("/api/v1/wallets/{id}/deposit", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "dep-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":100000,\"note\":\"Seed test\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAfterPaise").value(100000));

        // Withdraw ₹250.50 (25050 paise)
        mockMvc.perform(post("/api/v1/wallets/{id}/withdraw", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "wd-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":25050,\"note\":\"Cash out\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balanceAfterPaise").value(74950));

        // Forced mid-transaction exception rollback test: zero partial writes, zero balance deducted
        long balanceBefore = walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise();
        Integer journalsBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM journal_entries", Integer.class);
        Integer entriesBefore = jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entries", Integer.class);

        assertThrows(IllegalStateException.class, () ->
                transactionTemplate.executeWithoutResult(status -> {
                    ledgerService.postJournal(
                            ReferenceType.TRANSFER,
                            UUID.randomUUID(),
                            "Must roll back completely",
                            acc.user().getId(),
                            List.of(
                                    new PostingLine(acc.wallet().getId(), EntryDirection.DEBIT, 10_000L),
                                    new PostingLine(Wallet.SYSTEM_ESCROW_ID, EntryDirection.CREDIT, 10_000L)
                            )
                    );
                    throw new IllegalStateException("Forced mid-tx failure");
                })
        );

        assertEquals(balanceBefore, walletRepository.findById(acc.wallet().getId()).orElseThrow().getBalancePaise());
        assertEquals(journalsBefore, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM journal_entries", Integer.class));
        assertEquals(entriesBefore, jdbcTemplate.queryForObject("SELECT COUNT(*) FROM ledger_entries", Integer.class));

        // Overdraft rejected at service layer
        mockMvc.perform(post("/api/v1/wallets/{id}/withdraw", acc.wallet().getId())
                        .header("Authorization", acc.bearer())
                        .header("Idempotency-Key", "wd-over-" + UUID.randomUUID())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"amountPaise\":999999,\"note\":\"Too much\"}"))
                .andExpect(status().isUnprocessableEntity())
                .andExpect(jsonPath("$.errorCode").value("INSUFFICIENT_FUNDS"));

        // Direct SQL CHECK (balance_paise >= 0) rejects negative USER wallet balance
        assertThrows(DataAccessException.class,
                () -> jdbcTemplate.update("UPDATE wallets SET balance_paise = -1 WHERE id = ?", acc.wallet().getId()));

        // PostgreSQL append-only trigger blocks UPDATE and DELETE on ledger_entries & journal_entries
        assertThrows(DataAccessException.class,
                () -> jdbcTemplate.update("UPDATE ledger_entries SET amount_paise = 1 WHERE wallet_id = ?", acc.wallet().getId()));
        assertThrows(DataAccessException.class,
                () -> jdbcTemplate.update("DELETE FROM ledger_entries WHERE wallet_id = ?", acc.wallet().getId()));

        // Verify reconciliation report invariants
        var report = reconciliationService.reconcile();
        assertTrue(report.healthy(), "Expected healthy double-entry ledger, got: " + report);
        assertEquals(0L, report.globalLedgerImbalancePaise());
        assertEquals(0L, report.sumAllWalletBalancesPaise());
        assertEquals(0, report.mismatchedWallets());
    }
}
