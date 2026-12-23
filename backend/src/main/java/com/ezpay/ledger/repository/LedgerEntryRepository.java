package com.ezpay.ledger.repository;

import com.ezpay.ledger.entity.LedgerEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

public interface LedgerEntryRepository extends JpaRepository<LedgerEntry, UUID> {

    List<LedgerEntry> findByJournalEntryIdOrderByCreatedAtAscIdAsc(UUID journalEntryId);

    List<LedgerEntry> findByJournalEntryIdInOrderByCreatedAtAscIdAsc(Collection<UUID> journalEntryIds);

    Page<LedgerEntry> findByWalletIdOrderByCreatedAtDesc(UUID walletId, Pageable pageable);

    @Query("""
            SELECT COALESCE(SUM(CASE WHEN e.direction = com.ezpay.ledger.entity.EntryDirection.CREDIT
                                     THEN e.amountPaise ELSE -e.amountPaise END), 0)
            FROM LedgerEntry e
            WHERE e.walletId = :walletId
            """)
    long computeNetBalanceForWallet(@Param("walletId") UUID walletId);

    @Query("""
            SELECT COALESCE(SUM(e.amountPaise), 0)
            FROM LedgerEntry e
            WHERE e.direction = com.ezpay.ledger.entity.EntryDirection.DEBIT
            """)
    long totalDebitsPaise();

    @Query("""
            SELECT COALESCE(SUM(e.amountPaise), 0)
            FROM LedgerEntry e
            WHERE e.direction = com.ezpay.ledger.entity.EntryDirection.CREDIT
            """)
    long totalCreditsPaise();
}
