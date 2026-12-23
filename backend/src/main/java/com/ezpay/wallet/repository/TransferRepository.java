package com.ezpay.wallet.repository;

import com.ezpay.wallet.entity.Transfer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.UUID;

public interface TransferRepository extends JpaRepository<Transfer, UUID> {

    @Query("""
            SELECT t FROM Transfer t
            WHERE t.sourceWalletId IN :walletIds OR t.targetWalletId IN :walletIds
            ORDER BY t.createdAt DESC
            """)
    Page<Transfer> findByWalletIds(@Param("walletIds") Collection<UUID> walletIds, Pageable pageable);

    Page<Transfer> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
