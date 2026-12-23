package com.ezpay.payment.repository;

import com.ezpay.payment.entity.Payment;
import com.ezpay.payment.entity.PaymentStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface PaymentRepository extends JpaRepository<Payment, UUID> {

    Page<Payment> findByUserIdOrderByCreatedAtDesc(UUID userId, Pageable pageable);

    Page<Payment> findAllByOrderByCreatedAtDesc(Pageable pageable);

    Page<Payment> findByStatusInOrderByCreatedAtDesc(Collection<PaymentStatus> statuses, Pageable pageable);

    @Query("""
            SELECT p FROM Payment p
            WHERE (:hasStatuses = false OR p.status IN :statuses)
              AND (:q IS NULL OR :q = ''
                   OR LOWER(COALESCE(p.correlationId, '')) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(COALESCE(p.requestId, '')) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(p.merchantRef) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(p.merchantName) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(COALESCE(p.gatewayReference, '')) LIKE LOWER(CONCAT('%', :q, '%'))
                   OR LOWER(CAST(p.id AS string)) LIKE LOWER(CONCAT('%', :q, '%')))
            ORDER BY p.createdAt DESC
            """)
    Page<Payment> searchAdmin(
            @Param("hasStatuses") boolean hasStatuses,
            @Param("statuses") Collection<PaymentStatus> statuses,
            @Param("q") String query,
            Pageable pageable
    );

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT p FROM Payment p WHERE p.id = :id")
    Optional<Payment> findByIdForUpdate(@Param("id") UUID id);

    Optional<Payment> findByGatewayReference(String gatewayReference);
}
