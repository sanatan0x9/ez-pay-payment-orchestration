package com.ezpay.ledger.repository;

import com.ezpay.ledger.entity.JournalEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.UUID;

public interface JournalEntryRepository extends JpaRepository<JournalEntry, UUID> {
    Page<JournalEntry> findAllByOrderByCreatedAtDesc(Pageable pageable);
    List<JournalEntry> findByReferenceIdOrderByCreatedAtAsc(UUID referenceId);
}
