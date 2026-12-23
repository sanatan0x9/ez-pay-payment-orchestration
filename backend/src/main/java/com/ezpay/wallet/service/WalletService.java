package com.ezpay.wallet.service;

import com.ezpay.admin.service.AuditService;
import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.security.AuthPrincipal;
import com.ezpay.common.util.MoneyFormat;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.ledger.entity.EntryDirection;
import com.ezpay.ledger.entity.JournalEntry;
import com.ezpay.ledger.entity.ReferenceType;
import com.ezpay.ledger.service.LedgerService;
import com.ezpay.ledger.service.LedgerService.PostingLine;
import com.ezpay.wallet.dto.CreateWalletRequest;
import com.ezpay.wallet.dto.MoneyOperationRequest;
import com.ezpay.wallet.dto.WalletOperationResponse;
import com.ezpay.wallet.dto.WalletResponse;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.entity.WalletStatus;
import com.ezpay.wallet.entity.WalletType;
import com.ezpay.wallet.repository.WalletRepository;
import com.ezpay.webhook.service.OutboxService;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class WalletService {

    private final WalletRepository walletRepository;
    private final LedgerService ledgerService;
    private final IdempotencyService idempotencyService;
    private final OutboxService outboxService;
    private final AuditService auditService;
    private final TransactionTemplate transactionTemplate;

    @Transactional
    public Wallet createDefaultWallet(UUID userId, String label) {
        Instant now = Instant.now();
        Wallet wallet = Wallet.builder()
                .id(UUID.randomUUID())
                .ownerUserId(userId)
                .walletType(WalletType.USER)
                .currency("INR")
                .label(label)
                .balancePaise(0L)
                .status(WalletStatus.ACTIVE)
                .createdAt(now)
                .updatedAt(now)
                .build();
        return walletRepository.save(wallet);
    }

    @Transactional
    public WalletResponse createWallet(AuthPrincipal principal, CreateWalletRequest req) {
        Wallet wallet = createDefaultWallet(principal.userId(), req.label().trim());
        auditService.record(principal.userId(), principal.email(), "WALLET_CREATED",
                "WALLET", wallet.getId().toString(), "Created wallet " + wallet.getLabel());
        return toResponse(wallet);
    }

    @Transactional(readOnly = true)
    public List<WalletResponse> listMyWallets(AuthPrincipal principal) {
        return walletRepository.findByOwnerUserIdOrderByCreatedAtAsc(principal.userId()).stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public WalletResponse getWallet(AuthPrincipal principal, UUID walletId) {
        Wallet wallet = walletRepository.findById(walletId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Wallet not found"));
        ensureCanAccess(principal, wallet);
        return toResponse(wallet);
    }

    public ResponseEntity<String> deposit(AuthPrincipal principal, UUID walletId,
                                          String idempotencyKey, MoneyOperationRequest req) {
        String endpoint = "POST /api/v1/wallets/" + walletId + "/deposit";
        var claim = idempotencyService.begin(principal.userId(), endpoint, idempotencyKey, req);
        if (claim.replay()) {
            return idempotencyService.buildResponse(claim);
        }
        try {
            WalletOperationResponse result = transactionTemplate.execute(status -> {
                List<Wallet> locked = walletRepository.findAllByIdInForUpdateOrdered(
                        List.of(Wallet.SYSTEM_CLEARING_ID, walletId));
                Wallet wallet = locked.stream()
                        .filter(w -> w.getId().equals(walletId))
                        .findFirst()
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Wallet not found"));
                ensureCanAccess(principal, wallet);
                if (wallet.getWalletType() != WalletType.USER) {
                    throw new ApiException(ErrorCode.BAD_REQUEST, "Direct deposit is allowed only on user wallets");
                }
                UUID opId = UUID.randomUUID();
                String note = req.note() != null && !req.note().isBlank() ? req.note().trim() : "UPI/Bank wallet top-up";
                JournalEntry journal = ledgerService.postJournal(
                        ReferenceType.DEPOSIT,
                        opId,
                        "Deposit " + MoneyFormat.formatInr(req.amountPaise()) + " — " + note,
                        principal.userId(),
                        List.of(
                                new PostingLine(Wallet.SYSTEM_CLEARING_ID, EntryDirection.DEBIT, req.amountPaise()),
                                new PostingLine(walletId, EntryDirection.CREDIT, req.amountPaise())
                        )
                );
                Wallet updated = walletRepository.findById(walletId).orElseThrow();
                Map<String, Object> event = new LinkedHashMap<>();
                event.put("walletId", walletId.toString());
                event.put("userId", principal.userId().toString());
                event.put("amountPaise", req.amountPaise());
                event.put("balanceAfterPaise", updated.getBalancePaise());
                event.put("journalEntryId", journal.getId().toString());
                outboxService.enqueue("WALLET", walletId, "WALLET_CREDITED", event);
                auditService.record(principal.userId(), principal.email(), "WALLET_DEPOSIT",
                        "WALLET", walletId.toString(), "Deposited " + MoneyFormat.formatInr(req.amountPaise()));

                WalletOperationResponse resp = new WalletOperationResponse(
                        walletId, journal.getId(), "DEPOSIT", req.amountPaise(),
                        updated.getBalancePaise(), "INR", note, Instant.now());
                idempotencyService.complete(claim.recordId(), 200, resp);
                return resp;
            });
            return idempotencyService.buildFreshResponse(200, result);
        } catch (RuntimeException ex) {
            idempotencyService.release(claim.recordId());
            throw ex;
        }
    }

    public ResponseEntity<String> withdraw(AuthPrincipal principal, UUID walletId,
                                           String idempotencyKey, MoneyOperationRequest req) {
        String endpoint = "POST /api/v1/wallets/" + walletId + "/withdraw";
        var claim = idempotencyService.begin(principal.userId(), endpoint, idempotencyKey, req);
        if (claim.replay()) {
            return idempotencyService.buildResponse(claim);
        }
        try {
            WalletOperationResponse result = transactionTemplate.execute(status -> {
                List<Wallet> locked = walletRepository.findAllByIdInForUpdateOrdered(
                        List.of(Wallet.SYSTEM_CLEARING_ID, walletId));
                Wallet wallet = locked.stream()
                        .filter(w -> w.getId().equals(walletId))
                        .findFirst()
                        .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Wallet not found"));
                ensureCanAccess(principal, wallet);
                if (wallet.getWalletType() != WalletType.USER) {
                    throw new ApiException(ErrorCode.BAD_REQUEST, "Direct withdrawal is allowed only on user wallets");
                }
                UUID opId = UUID.randomUUID();
                String note = req.note() != null && !req.note().isBlank() ? req.note().trim() : "Bank payout withdrawal";
                JournalEntry journal = ledgerService.postJournal(
                        ReferenceType.WITHDRAWAL,
                        opId,
                        "Withdrawal " + MoneyFormat.formatInr(req.amountPaise()) + " — " + note,
                        principal.userId(),
                        List.of(
                                new PostingLine(walletId, EntryDirection.DEBIT, req.amountPaise()),
                                new PostingLine(Wallet.SYSTEM_CLEARING_ID, EntryDirection.CREDIT, req.amountPaise())
                        )
                );
                Wallet updated = walletRepository.findById(walletId).orElseThrow();
                Map<String, Object> event = new LinkedHashMap<>();
                event.put("walletId", walletId.toString());
                event.put("userId", principal.userId().toString());
                event.put("amountPaise", req.amountPaise());
                event.put("balanceAfterPaise", updated.getBalancePaise());
                event.put("journalEntryId", journal.getId().toString());
                outboxService.enqueue("WALLET", walletId, "WALLET_DEBITED", event);
                auditService.record(principal.userId(), principal.email(), "WALLET_WITHDRAW",
                        "WALLET", walletId.toString(), "Withdrew " + MoneyFormat.formatInr(req.amountPaise()));

                WalletOperationResponse resp = new WalletOperationResponse(
                        walletId, journal.getId(), "WITHDRAWAL", req.amountPaise(),
                        updated.getBalancePaise(), "INR", note, Instant.now());
                idempotencyService.complete(claim.recordId(), 200, resp);
                return resp;
            });
            return idempotencyService.buildFreshResponse(200, result);
        } catch (RuntimeException ex) {
            idempotencyService.release(claim.recordId());
            throw ex;
        }
    }

    public void ensureCanAccess(AuthPrincipal principal, Wallet wallet) {
        if (principal.isAdmin()) {
            return;
        }
        if (wallet.getOwnerUserId() == null || !Objects.equals(wallet.getOwnerUserId(), principal.userId())) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You do not have permission to access this wallet");
        }
    }

    public WalletResponse toResponse(Wallet w) {
        return new WalletResponse(
                w.getId(), w.getOwnerUserId(), w.getWalletType(), w.getCurrency(),
                w.getLabel(), w.getBalancePaise(), w.getStatus(), w.getCreatedAt(), w.getUpdatedAt()
        );
    }
}
