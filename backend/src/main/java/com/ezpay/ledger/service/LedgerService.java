package com.ezpay.ledger.service;

import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.ledger.dto.JournalEntryResponse;
import com.ezpay.ledger.dto.LedgerEntryResponse;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.LedgerEntry;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.repository.JournalEntryRepository;
import com.ezpay.ledger.repository.LedgerEntryRepository;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.entity.WalletStatus;
import com.ezpay.wallet.entity.WalletType;
import com.ezpay.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class LedgerService {

    private final JournalEntryRepository journalEntryRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final WalletRepository walletRepository;

    public record PostingLine(UUID walletId, EntryDirection direction, long amountPaise) {
    }

    /**
     * Single authorized mutation point for wallet balances.
     * Enforces:
     * 1. Minimum 2 legs, all amounts > 0 (paise).
     * 2. SUM(DEBIT) == SUM(CREDIT).
     * 3. Pessimistic row locks acquired in deterministic ascending UUID order (no AB-BA deadlocks).
     * 4. USER wallets remain >= 0.
     * 5. Immutable append-only journal + ledger entries persisted in same transaction.
     */
    @Transactional
    public JournalEntry postJournal(
            ReferenceType referenceType,
            UUID referenceId,
            String description,
            UUID createdByUserId,
            List<PostingLine> lines
    ) {
        if (lines == null || lines.size() < 2) {
            throw new IllegalArgumentException("A double-entry journal requires at least 2 posting lines");
        }
        long debits = 0;
        long credits = 0;
        TreeSet<UUID> sortedWalletIds = new TreeSet<>();
        for (PostingLine line : lines) {
            if (line.amountPaise() <= 0) {
                throw new ApiException(ErrorCode.BAD_REQUEST, "Posting amount must be strictly positive (paise)");
            }
            if (line.direction() == EntryDirection.DEBIT) {
                debits = Math.addExact(debits, line.amountPaise());
            } else {
                credits = Math.addExact(credits, line.amountPaise());
            }
            sortedWalletIds.add(line.walletId());
        }
        if (debits != credits) {
            throw new IllegalStateException(
                    "Unbalanced journal rejected: debits=" + debits + " != credits=" + credits);
        }

        // Lock all involved wallets in deterministic ascending UUID order
        List<Wallet> lockedWallets = walletRepository.findAllByIdInForUpdateOrdered(sortedWalletIds);
        if (lockedWallets.size() != sortedWalletIds.size()) {
            throw new ApiException(ErrorCode.NOT_FOUND, "One or more wallets referenced in ledger posting were not found");
        }
        Map<UUID, Wallet> walletMap = lockedWallets.stream()
                .collect(Collectors.toMap(Wallet::getId, Function.identity()));

        for (Wallet w : lockedWallets) {
            if (w.getStatus() != WalletStatus.ACTIVE) {
                throw new ApiException(ErrorCode.WALLET_FROZEN, "Wallet " + w.getLabel() + " is frozen");
            }
        }

        Instant now = Instant.now();
        JournalEntry journal = JournalEntry.builder()
                .id(UUID.randomUUID())
                .referenceType(referenceType)
                .referenceId(referenceId)
                .currency("INR")
                .description(description)
                .createdByUserId(createdByUserId)
                .createdAt(now)
                .build();
        journalEntryRepository.saveAndFlush(journal);

        List<LedgerEntry> entries = new ArrayList<>(lines.size());
        for (PostingLine line : lines) {
            Wallet wallet = walletMap.get(line.walletId());
            long delta = line.direction() == EntryDirection.CREDIT
                    ? line.amountPaise()
                    : -line.amountPaise();
            long newBalance = Math.addExact(wallet.getBalancePaise(), delta);
            if (wallet.getWalletType() == WalletType.USER && newBalance < 0) {
                throw new ApiException(ErrorCode.INSUFFICIENT_FUNDS,
                        "Insufficient balance in wallet " + wallet.getLabel());
            }
            wallet.setBalancePaise(newBalance);
            wallet.setUpdatedAt(now);

            entries.add(LedgerEntry.builder()
                    .id(UUID.randomUUID())
                    .journalEntryId(journal.getId())
                    .walletId(wallet.getId())
                    .direction(line.direction())
                    .amountPaise(line.amountPaise())
                    .currency("INR")
                    .balanceAfterPaise(newBalance)
                    .createdAt(now)
                    .build());
        }

        walletRepository.saveAll(lockedWallets);
        ledgerEntryRepository.saveAllAndFlush(entries);
        return journal;
    }

    public JournalEntryResponse toResponse(JournalEntry journal, List<LedgerEntry> entries) {
        long debits = 0;
        long credits = 0;
        List<LedgerEntryResponse> legResponses = new ArrayList<>(entries.size());
        for (LedgerEntry e : entries) {
            if (e.getDirection() == EntryDirection.DEBIT) debits += e.getAmountPaise();
            else credits += e.getAmountPaise();
            legResponses.add(new LedgerEntryResponse(
                    e.getId(),
                    e.getJournalEntryId(),
                    e.getWalletId(),
                    e.getDirection(),
                    e.getAmountPaise(),
                    e.getCurrency(),
                    e.getBalanceAfterPaise(),
                    e.getCreatedAt()
            ));
        }
        return new JournalEntryResponse(
                journal.getId(),
                journal.getReferenceType(),
                journal.getReferenceId(),
                journal.getCurrency(),
                journal.getDescription(),
                journal.getCreatedByUserId(),
                journal.getCreatedAt(),
                debits,
                credits,
                debits == credits && entries.size() >= 2,
                legResponses
        );
    }
}
