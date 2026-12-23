package com.ezpay.ledger.service;

import com.ezpay.ledger.dto.ReconciliationReportResponse;
import com.ezpay.ledger.dto.WalletReconciliationItem;
import com.ezpay.ledger.repository.LedgerEntryRepository;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.repository.WalletRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

@Service
@RequiredArgsConstructor
public class ReconciliationService {

    private final WalletRepository walletRepository;
    private final LedgerEntryRepository ledgerEntryRepository;

    @Transactional(readOnly = true)
    public ReconciliationReportResponse reconcile() {
        List<Wallet> wallets = walletRepository.findAll();
        long totalDebits = ledgerEntryRepository.totalDebitsPaise();
        long totalCredits = ledgerEntryRepository.totalCreditsPaise();
        long sumAllBalances = walletRepository.sumAllWalletBalances();

        int mismatches = 0;
        List<WalletReconciliationItem> items = new ArrayList<>(wallets.size());
        for (Wallet w : wallets) {
            long ledgerBalance = ledgerEntryRepository.computeNetBalanceForWallet(w.getId());
            long drift = w.getBalancePaise() - ledgerBalance;
            boolean matched = (drift == 0);
            if (!matched) {
                mismatches++;
            }
            items.add(new WalletReconciliationItem(
                    w.getId(),
                    w.getWalletType().name(),
                    w.getLabel(),
                    w.getBalancePaise(),
                    ledgerBalance,
                    drift,
                    matched
            ));
        }

        long imbalance = totalDebits - totalCredits;
        boolean healthy = (imbalance == 0) && (sumAllBalances == 0) && (mismatches == 0);

        return new ReconciliationReportResponse(
                Instant.now(),
                healthy,
                totalDebits,
                totalCredits,
                imbalance,
                sumAllBalances,
                wallets.size(),
                mismatches,
                items
        );
    }
}
