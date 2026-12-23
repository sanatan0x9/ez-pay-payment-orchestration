package com.ezpay.ledger.web;

import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.security.SecurityUtils;
import com.ezpay.common.web.PageResponse;
import com.ezpay.ledger.dto.JournalEntryResponse;
import com.ezpay.ledger.dto.LedgerEntryResponse;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.LedgerEntry;
import com.ezpay.ledger.repository.JournalEntryRepository;
import com.ezpay.ledger.repository.LedgerEntryRepository;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.repository.WalletRepository;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

@RestController
@RequestMapping("/api/v1/ledger")
@RequiredArgsConstructor
@Tag(name = "Ledger", description = "Immutable double-entry journals and account entries")
public class LedgerController {

    private final JournalEntryRepository journalEntryRepository;
    private final LedgerEntryRepository ledgerEntryRepository;
    private final WalletRepository walletRepository;
    private final LedgerService ledgerService;

    @GetMapping("/journals")
    @PreAuthorize("hasRole('ADMIN')")
    @Operation(summary = "List all journal entries with balanced debit/credit legs (Admin)")
    public PageResponse<JournalEntryResponse> listJournals(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<JournalEntry> journals = journalEntryRepository.findAllByOrderByCreatedAtDesc(
                PageRequest.of(Math.max(page, 0), safeSize));
        List<UUID> ids = journals.getContent().stream().map(JournalEntry::getId).toList();
        Map<UUID, List<LedgerEntry>> grouped = ids.isEmpty()
                ? Map.of()
                : ledgerEntryRepository.findByJournalEntryIdInOrderByCreatedAtAscIdAsc(ids).stream()
                        .collect(Collectors.groupingBy(LedgerEntry::getJournalEntryId));
        List<JournalEntryResponse> items = journals.getContent().stream()
                .map(j -> ledgerService.toResponse(j, grouped.getOrDefault(j.getId(), List.of())))
                .toList();
        return new PageResponse<>(items, journals.getNumber(), journals.getSize(),
                journals.getTotalElements(), journals.getTotalPages());
    }

    @GetMapping("/wallets/{walletId}/entries")
    @Operation(summary = "List immutable ledger entries for a wallet (owner or Admin)")
    public PageResponse<LedgerEntryResponse> walletEntries(
            @PathVariable UUID walletId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "25") int size
    ) {
        AuthPrincipal principal = SecurityUtils.requirePrincipal();
        Wallet wallet = walletRepository.findById(walletId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Wallet not found"));
        if (!principal.isAdmin() && !Objects.equals(wallet.getOwnerUserId(), principal.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not own this wallet");
        }
        int safeSize = Math.min(Math.max(size, 1), 100);
        Page<LedgerEntry> result = ledgerEntryRepository.findByWalletIdOrderByCreatedAtDesc(
                walletId, PageRequest.of(Math.max(page, 0), safeSize));
        List<LedgerEntryResponse> items = result.getContent().stream()
                .map(e -> new LedgerEntryResponse(
                        e.getId(), e.getJournalEntryId(), e.getWalletId(), e.getDirection(),
                        e.getAmountPaise(), e.getCurrency(), e.getBalanceAfterPaise(), e.getCreatedAt()))
                .toList();
        return new PageResponse<>(items, result.getNumber(), result.getSize(),
                result.getTotalElements(), result.getTotalPages());
    }

    @GetMapping("/references/{referenceId}/journals")
    @Operation(summary = "Fetch double-entry journals tied to a payment/transfer/refund reference ID")
    public List<JournalEntryResponse> byReference(@PathVariable UUID referenceId) {
        AuthPrincipal principal = SecurityUtils.requirePrincipal();
        List<JournalEntry> journals = journalEntryRepository.findByReferenceIdOrderByCreatedAtAsc(referenceId);
        if (journals.isEmpty()) {
            return List.of();
        }
        Set<UUID> userWalletIds = walletRepository.findByOwnerUserIdOrderByCreatedAtAsc(principal.userId()).stream()
                .map(Wallet::getId)
                .collect(Collectors.toSet());
        List<UUID> ids = journals.stream().map(JournalEntry::getId).toList();
        Map<UUID, List<LedgerEntry>> grouped = ledgerEntryRepository
                .findByJournalEntryIdInOrderByCreatedAtAscIdAsc(ids).stream()
                .collect(Collectors.groupingBy(LedgerEntry::getJournalEntryId));

        if (!principal.isAdmin()) {
            boolean ownsAny = journals.stream().anyMatch(j ->
                    Objects.equals(j.getCreatedByUserId(), principal.userId())
                            || grouped.getOrDefault(j.getId(), List.of()).stream()
                                    .anyMatch(e -> userWalletIds.contains(e.getWalletId())));
            if (!ownsAny) {
                throw new ApiException(ErrorCode.FORBIDDEN, "You do not have access to these journal entries");
            }
        }
        return journals.stream()
                .map(j -> ledgerService.toResponse(j, grouped.getOrDefault(j.getId(), List.of())))
                .toList();
    }
}
