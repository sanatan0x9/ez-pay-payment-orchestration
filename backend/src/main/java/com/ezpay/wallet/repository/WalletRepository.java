package com.ezpay.wallet.repository;

import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.entity.WalletType;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface WalletRepository extends JpaRepository<Wallet, UUID> {

    List<Wallet> findByOwnerUserIdOrderByCreatedAtAsc(UUID ownerUserId);

    Optional<Wallet> findFirstByOwnerUserIdAndWalletTypeOrderByCreatedAtAsc(UUID ownerUserId, WalletType type);

    @Query("SELECT w.id FROM Wallet w WHERE w.ownerUserId = :ownerUserId AND w.walletType = :type ORDER BY w.createdAt ASC LIMIT 1")
    Optional<UUID> findFirstIdByOwnerUserIdAndWalletType(@Param("ownerUserId") UUID ownerUserId, @Param("type") WalletType type);

    List<Wallet> findByWalletTypeNotOrderByIdAsc(WalletType type);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.id = :id")
    Optional<Wallet> findByIdForUpdate(@Param("id") UUID id);

    /**
     * Always acquires row locks in deterministic ascending UUID order to eliminate AB-BA deadlocks.
     */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT w FROM Wallet w WHERE w.id IN :ids ORDER BY w.id ASC")
    List<Wallet> findAllByIdInForUpdateOrdered(@Param("ids") Collection<UUID> ids);

    @Query("SELECT COALESCE(SUM(w.balancePaise), 0) FROM Wallet w")
    long sumAllWalletBalances();
}
