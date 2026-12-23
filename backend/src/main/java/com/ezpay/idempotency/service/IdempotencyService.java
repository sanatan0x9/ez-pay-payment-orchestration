package com.ezpay.idempotency.service;

import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.util.HashUtil;
import com.ezpay.idempotency.entity.IdempotencyRecord;
import com.ezpay.idempotency.entity.IdempotencyStatus;
import com.ezpay.idempotency.repository.IdempotencyRecordRepository;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;

@Slf4j
@Service
public class IdempotencyService {

    public static final String HEADER_NAME = "Idempotency-Key";
    public static final String REPLAY_HEADER = "Idempotent-Replay";

    private final IdempotencyRecordRepository repository;
    private final ObjectMapper objectMapper;
    private final ObjectMapper canonicalObjectMapper;
    private final TransactionTemplate requiresNewTx;

    public IdempotencyService(
            IdempotencyRecordRepository repository,
            ObjectMapper objectMapper,
            @Qualifier("canonicalObjectMapper") ObjectMapper canonicalObjectMapper,
            PlatformTransactionManager txManager
    ) {
        this.repository = repository;
        this.objectMapper = objectMapper;
        this.canonicalObjectMapper = canonicalObjectMapper;
        this.requiresNewTx = new TransactionTemplate(txManager);
        this.requiresNewTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
    }

    public ClaimResult begin(UUID userId, String endpoint, String rawKey, Object requestPayload) {
        if (rawKey == null || rawKey.isBlank()) {
            throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REQUIRED, "Idempotency-Key header is required");
        }
        String key = rawKey.trim();
        if (key.length() > 128) {
            throw new ApiException(ErrorCode.BAD_REQUEST, "Idempotency-Key must be at most 128 characters");
        }
        String requestHash = hashPayload(requestPayload);

        try {
            IdempotencyRecord inserted = requiresNewTx.execute(status -> {
                Instant now = Instant.now();
                IdempotencyRecord record = IdempotencyRecord.builder()
                        .id(UUID.randomUUID())
                        .userId(userId)
                        .endpoint(endpoint)
                        .idempotencyKey(key)
                        .requestHash(requestHash)
                        .status(IdempotencyStatus.IN_PROGRESS)
                        .createdAt(now)
                        .updatedAt(now)
                        .expiresAt(now.plus(24, ChronoUnit.HOURS))
                        .build();
                return repository.saveAndFlush(record);
            });
            return ClaimResult.proceed(inserted.getId());
        } catch (DataIntegrityViolationException ex) {
            IdempotencyRecord existing = requiresNewTx.execute(status ->
                    repository.findByUserIdAndEndpointAndIdempotencyKey(userId, endpoint, key).orElse(null));
            if (existing == null) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS,
                        "Concurrent request with the same Idempotency-Key is in progress. Please retry.");
            }
            if (!existing.getRequestHash().trim().equals(requestHash)) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_KEY_REUSED_DIFFERENT_PAYLOAD,
                        "Idempotency-Key was already used with a different request payload.");
            }
            if (existing.getStatus() == IdempotencyStatus.IN_PROGRESS) {
                throw new ApiException(ErrorCode.IDEMPOTENCY_REQUEST_IN_PROGRESS,
                        "Request with this Idempotency-Key is still processing. Please retry shortly.");
            }
            return ClaimResult.replay(
                    existing.getResponseStatus() != null ? existing.getResponseStatus() : 200,
                    existing.getResponseBody() != null ? existing.getResponseBody() : "{}",
                    existing.getContentType() != null ? existing.getContentType() : MediaType.APPLICATION_JSON_VALUE
            );
        }
    }

    /** Call inside the committing business transaction so outcome and idempotency record commit atomically. */
    public void complete(UUID recordId, int httpStatus, Object responseBody) {
        String json = serialize(responseBody);
        IdempotencyRecord record = repository.findById(recordId)
                .orElseThrow(() -> new IllegalStateException("Missing idempotency record " + recordId));
        record.setStatus(IdempotencyStatus.COMPLETED);
        record.setResponseStatus(httpStatus);
        record.setResponseBody(json);
        record.setContentType(MediaType.APPLICATION_JSON_VALUE);
        record.setUpdatedAt(Instant.now());
        repository.save(record);
    }

    public void release(UUID recordId) {
        try {
            requiresNewTx.executeWithoutResult(status -> repository.deleteById(recordId));
        } catch (Exception ex) {
            log.warn("Failed to release IN_PROGRESS idempotency record {}: {}", recordId, ex.getMessage());
        }
    }

    public ResponseEntity<String> buildResponse(ClaimResult replay) {
        return ResponseEntity.status(replay.responseStatus())
                .contentType(MediaType.parseMediaType(replay.contentType()))
                .header(REPLAY_HEADER, "true")
                .body(replay.responseBody());
    }

    public ResponseEntity<String> buildFreshResponse(int status, Object body) {
        return ResponseEntity.status(status)
                .contentType(MediaType.APPLICATION_JSON)
                .body(serialize(body));
    }

    private String hashPayload(Object payload) {
        try {
            String canonical = canonicalObjectMapper.writeValueAsString(payload);
            return HashUtil.sha256Hex(canonical);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to canonicalize request payload", ex);
        }
    }

    private String serialize(Object body) {
        try {
            return objectMapper.writeValueAsString(body);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("Unable to serialize response payload", ex);
        }
    }

    public record ClaimResult(
            boolean replay,
            UUID recordId,
            int responseStatus,
            String responseBody,
            String contentType
    ) {
        public static ClaimResult proceed(UUID recordId) {
            return new ClaimResult(false, recordId, 0, null, null);
        }

        public static ClaimResult replay(int status, String body, String contentType) {
            return new ClaimResult(true, null, status, body, contentType);
        }
    }
}
