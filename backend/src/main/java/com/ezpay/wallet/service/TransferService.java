package com.ezpay.wallet.service;

import com.ezpay.admin.service.AuditService;
import com.ezpay.auth.entity.User;
import com.ezpay.auth.repository.UserRepository;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.util.MoneyFormat;
import com.ezpay.common.web.PageResponse;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.wallet.dto.TransferRequest;
import com.ezpay.wallet.dto.TransferResponse;
import com.ezpay.wallet.entity.Transfer;
import com.ezpay.wallet.entity.TransferStatus;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.entity.WalletType;
import com.ezpay.wallet.repository.TransferRepository;
import com.ezpay.wallet.repository.WalletRepository;
import com.ezpay.webhook.service.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.*;

@Service
@RequiredArgsConstructor
public class TransferService {

    private final TransferRepository transferRepository;
    private final WalletRepository walletRepository;
    private final UserRepository userRepository;
    private final WalletService walletService;
    private final LedgerService ledgerService;
    private final IdempotencyService idempotencyService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    public ResponseEntity<String> executeTransfer(AuthPrincipal principal, String idempotencyKey, TransferRequest req) {
        String endpoint = "POST /api/v1/transfers";
        var claim = idempotencyService.begin(principal.userId(), endpoint, idempotencyKey, req);
        if (claim.replay()) {
            return idempotencyService.buildResponse(claim);
        }
        try {
            TransferResponse resp = executeWithLockRetry(() -> transactionTemplate.execute(status -> {
                UUID resolvedTargetId = resolveTargetWalletId(req);
                if (req.sourceWalletId().equals(resolvedTargetId)) {
                    throw new ApiException(ErrorCode.SELF_TRANSFER_NOT_ALLOWED,
                            "Source and target wallets must be different");
                }

                // Lock BOTH wallets first in deterministic ascending UUID order (no stale L1 read / zero AB-BA deadlocks)
                List<Wallet> locked = walletRepository.findAllByIdInForUpdateOrdered(
                        List.of(req.sourceWalletId(), resolvedTargetId));
                Wallet source = locked.stream()
                        .filter(w -> w.getId().equals(req.sourceWalletId()))
                        .findFirst()
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Source wallet not found"));
                ensureCanAccessSource(principal, source);
                if (source.getWalletType() != WalletType.USER) {
                    throw new ApiException(ErrorCode.BAD_REQUEST, "Transfers must originate from a user wallet");
                }

                Wallet target = locked.stream()
                        .filter(w -> w.getId().equals(resolvedTargetId))
                        .findFirst()
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Target wallet not found"));
                if (target.getWalletType() != WalletType.USER) {
                    throw new ApiException(ErrorCode.BAD_REQUEST, "P2P transfers must target a user wallet");
                }

                UUID transferId = UUID.randomUUID();
                String note = req.note() != null && !req.note().isBlank() ? req.note().trim() : "P2P wallet transfer";

                // LedgerService acquires row locks in deterministic ascending UUID order (zero AB-BA deadlocks)
                JournalEntry journal = ledgerService.postJournal(
                        ReferenceType.TRANSFER,
                        transferId,
                        "Transfer " + MoneyFormat.formatInr(req.amountPaise()) + " — " + note,
                        principal.userId(),
                        List.of(
                                new PostingLine(source.getId(), EntryDirection.DEBIT, req.amountPaise()),
                                new PostingLine(target.getId(), EntryDirection.CREDIT, req.amountPaise())
                        )
                );

                Transfer transfer = Transfer.builder()
                        .id(transferId)
                        .sourceWalletId(source.getId())
                        .targetWalletId(target.getId())
                        .initiatedByUserId(principal.userId())
                        .amountPaise(req.amountPaise())
                        .currency("INR")
                        .status(TransferStatus.COMPLETED)
                        .note(note)
                        .journalEntryId(journal.getId())
                        .createdAt(Instant.now())
                        .build();
                transferRepository.save(transfer);

                Map<String, Object> event = new LinkedHashMap<>();
                event.put("transferId", transferId.toString());
                event.put("sourceWalletId", source.getId().toString());
                event.put("targetWalletId", target.getId().toString());
                event.put("amountPaise", req.amountPaise());
                event.put("journalEntryId", journal.getId().toString());
                outboxService.enqueue("TRANSFER", transferId, "TRANSFER_COMPLETED", event);

                auditService.record(principal.userId(), principal.email(), "TRANSFER_COMPLETED",
                        "TRANSFER", transferId.toString(),
                        "Transferred " + MoneyFormat.formatInr(req.amountPaise()) + " to " + target.getId());

                TransferResponse response = toResponse(transfer);
                idempotencyService.complete(claim.recordId(), 201, response);
                return response;
            }));
            return idempotencyService.buildFreshResponse(201, resp);
        } catch (RuntimeException ex) {
            idempotencyService.release(claim.recordId());
            throw ex;
        }
    }

    private <T> T executeWithLockRetry(java.util.function.Supplier<T> action) {
        int maxAttempts = 3;
        for (int attempt = 1; attempt <= maxAttempts; attempt++) {
            try {
                return action.get();
            } catch (PessimisticLockingFailureException ex) {
                if (attempt == maxAttempts) {
                    throw ex;
                }
                try {
                    Thread.sleep(20L * attempt);
                } catch (InterruptedException ie) {
                    Thread.currentThread().interrupt();
                    throw ex;
                }
            }
        }
        throw new IllegalStateException("Unreachable lock retry state");
    }

    @Transactional(readOnly = true)
    public PageResponse<TransferResponse> listMyTransfers(AuthPrincipal principal, int page, int size) {
        int safeSize = Math.min(Math.max(size, 1), 100);
        PageRequest pr = PageRequest.of(Math.max(page, 0), safeSize);
        if (principal.isAdmin()) {
            Page<Transfer> all = transferRepository.findAllByOrderByCreatedAtDesc(pr);
            return new PageResponse<>(all.getContent().stream().map(this::toResponse).toList(),
                    all.getNumber(), all.getSize(), all.getTotalElements(), all.getTotalPages());
        }
        List<UUID> walletIds = walletRepository.findByOwnerUserIdOrderByCreatedAtAsc(principal.userId()).stream()
                .map(Wallet::getId)
                .toList();
        if (walletIds.isEmpty()) {
            return new PageResponse<>(List.of(), 0, safeSize, 0, 0);
        }
        Page<Transfer> res = transferRepository.findByWalletIds(walletIds, pr);
        return new PageResponse<>(res.getContent().stream().map(this::toResponse).toList(),
                res.getNumber(), res.getSize(), res.getTotalElements(), res.getTotalPages());
    }

    private void ensureCanAccessSource(AuthPrincipal principal, Wallet source) {
        walletService.ensureCanAccess(principal, source);
    }

    private UUID resolveTargetWalletId(TransferRequest req) {
        if (req.targetWalletId() != null) {
            return req.targetWalletId();
        }
        if (req.targetUpiHandle() != null && !req.targetUpiHandle().isBlank()) {
            String handle = req.targetUpiHandle().trim();
            User targetUser = userRepository.findByUpiHandleIgnoreCase(handle)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "No user found for UPI handle " + handle));
            return walletRepository
                    .findFirstIdByOwnerUserIdAndWalletType(targetUser.getId(), WalletType.USER)
                    .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Target user has no active wallet"));
        }
        throw new ApiException(ErrorCode.VALIDATION_ERROR, "Provide either targetWalletId or targetUpiHandle");
    }

    public TransferResponse toResponse(Transfer t) {
        return new TransferResponse(
                t.getId(), t.getSourceWalletId(), t.getTargetWalletId(), t.getInitiatedByUserId(),
                t.getAmountPaise(), t.getCurrency(), t.getStatus(), t.getNote(),
                t.getJournalEntryId(), t.getCreatedAt()
        );
    }
}
