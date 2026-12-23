package com.ezpay.wallet.web;

import com.ezpay.common.security.SecurityUtils;
import com.ezpay.common.web.PageResponse;
import com.ezpay.idempotency.service.IdempotencyService;
import com.ezpay.wallet.dto.TransferRequest;
import com.ezpay.wallet.dto.TransferResponse;
import com.ezpay.wallet.service.TransferService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/v1/transfers")
@RequiredArgsConstructor
@Tag(name = "Transfers", description = "Deadlock-free atomic P2P wallet transfers")
public class TransferController {

    private final TransferService transferService;

    @PostMapping
    @Operation(summary = "Execute P2P transfer with mandatory Idempotency-Key and deterministic row locking")
    public ResponseEntity<String> transfer(
            @RequestHeader(IdempotencyService.HEADER_NAME) String idempotencyKey,
            @Valid @RequestBody TransferRequest req
    ) {
        return transferService.executeTransfer(SecurityUtils.requirePrincipal(), idempotencyKey, req);
    }

    @GetMapping
    @Operation(summary = "List transfers for current user (or all for Admin)")
    public PageResponse<TransferResponse> list(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        return transferService.listMyTransfers(SecurityUtils.requirePrincipal(), page, size);
    }
}
