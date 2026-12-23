package com.ezpay.payment.service;

import com.ezpay.common.trace.TraceIdFilter;
import com.ezpay.payment.dto.PaymentTraceSpanResponse;
import com.ezpay.payment.entity.PaymentTraceSpan;
import com.ezpay.payment.repository.PaymentTraceSpanRepository;
import lombok.RequiredArgsConstructor;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PaymentTraceService {

    private final PaymentTraceSpanRepository repository;

    @Transactional
    public void recordSpan(UUID paymentId, String correlationId, String stage,
                           String status, int latencyMs, String detail, String error) {
        String corr = (correlationId != null && !correlationId.isBlank())
                ? correlationId
                : MDC.get(TraceIdFilter.CORRELATION_ID_KEY);
        repository.save(PaymentTraceSpan.builder()
                .id(UUID.randomUUID())
                .paymentId(paymentId)
                .correlationId(corr)
                .stage(stage)
                .status(status)
                .latencyMs(Math.max(0, latencyMs))
                .detail(truncate(detail, 390))
                .error(truncate(error, 390))
                .occurredAt(Instant.now())
                .build());
    }

    @Transactional(readOnly = true)
    public List<PaymentTraceSpanResponse> getSpans(UUID paymentId) {
        return repository.findByPaymentIdOrderByOccurredAtAsc(paymentId).stream()
                .map(s -> new PaymentTraceSpanResponse(
                        s.getId(), s.getStage(), s.getStatus(), s.getLatencyMs(),
                        s.getDetail(), s.getError(), s.getOccurredAt()))
                .toList();
    }

    private String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() > max ? s.substring(0, max) : s;
    }
}
