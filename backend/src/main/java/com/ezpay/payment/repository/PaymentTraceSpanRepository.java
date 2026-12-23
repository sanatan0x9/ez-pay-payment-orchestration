package com.ezpay.payment.repository;

import com.ezpay.payment.entity.PaymentTraceSpan;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface PaymentTraceSpanRepository extends JpaRepository<PaymentTraceSpan, UUID> {
    List<PaymentTraceSpan> findByPaymentIdOrderByOccurredAtAsc(UUID paymentId);
}
