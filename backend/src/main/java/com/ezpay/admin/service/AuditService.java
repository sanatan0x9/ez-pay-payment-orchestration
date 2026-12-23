package com.ezpay.admin.service;

import com.ezpay.admin.entity.AuditLog;
import com.ezpay.admin.repository.AuditLogRepository;
import com.ezpay.common.trace.TraceIdFilter;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class AuditService {

    private final AuditLogRepository repository;

    @Transactional
    public void record(UUID actorUserId, String actorEmail, String action,
                       String resourceType, String resourceId, String details) {
        AuditLog entry = AuditLog.builder()
                .id(UUID.randomUUID())
                .actorUserId(actorUserId)
                .actorEmail(actorEmail)
                .action(action)
                .resourceType(resourceType)
                .resourceId(resourceId)
                .details(details)
                .traceId(MDC.get(TraceIdFilter.TRACE_ID_KEY))
                .createdAt(Instant.now())
                .build();
        repository.save(entry);
    }
}
