package com.ezpay.wallet.web;

import com.ezpay.common.security.SecurityUtils;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.wallet.dto.CreateWalletRequest;
import com.ezpay.wallet.dto.MoneyOperationRequest;
import com.ezpay.wallet.dto.WalletResponse;
import com.ezpay.wallet.service.WalletService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/wallets")
@RequiredArgsConstructor
@Tag(name = "Wallets", description = "INR/paise wallets, deposits, and withdrawals")
public class WalletController {

    private final WalletService walletService;

    @GetMapping
    @Operation(summary = "List wallets owned by the authenticated user")
    public List<WalletResponse> listMine() {
        return walletService.listMyWallets(SecurityUtils.requirePrincipal());
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "Create an additional INR wallet for the authenticated user")
    public WalletResponse create(@Valid @RequestBody CreateWalletRequest req) {
        return walletService.createWallet(SecurityUtils.requirePrincipal(), req);
    }

    @GetMapping("/{walletId}")
    @Operation(summary = "Get wallet details (owner or Admin)")
    public WalletResponse get(@PathVariable UUID walletId) {
        return walletService.getWallet(SecurityUtils.requirePrincipal(), walletId);
    }

    @PostMapping("/{walletId}/deposit")
    @Operation(summary = "Deposit funds (in paise) with mandatory Idempotency-Key")
    public ResponseEntity<String> deposit(
            @PathVariable UUID walletId,
            @RequestHeader(IdempotencyService.HEADER_NAME) String idempotencyKey,
            @Valid @RequestBody MoneyOperationRequest req
    ) {
        return walletService.deposit(SecurityUtils.requirePrincipal(), walletId, idempotencyKey, req);
    }

    @PostMapping("/{walletId}/withdraw")
    @Operation(summary = "Withdraw funds (in paise) with mandatory Idempotency-Key")
    public ResponseEntity<String> withdraw(
            @PathVariable UUID walletId,
            @RequestHeader(IdempotencyService.HEADER_NAME) String idempotencyKey,
            @Valid @RequestBody MoneyOperationRequest req
    ) {
        return walletService.withdraw(SecurityUtils.requirePrincipal(), walletId, idempotencyKey, req);
    }
}
