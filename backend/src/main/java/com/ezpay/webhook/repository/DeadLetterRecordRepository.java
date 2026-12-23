package com.ezpay.webhook.repository;

import com.ezpay.webhook.entity.DeadLetterRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface DeadLetterRecordRepository extends JpaRepository<DeadLetterRecord, UUID> {
    Page<DeadLetterRecord> findAllByOrderByFailedAtDesc(Pageable pageable);
}
