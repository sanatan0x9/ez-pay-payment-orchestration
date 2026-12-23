package com.ezpay.common.trace;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.UUID;

@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class TraceIdFilter extends OncePerRequestFilter {

    public static final String TRACE_ID_HEADER = "X-Trace-Id";
    public static final String REQUEST_ID_HEADER = "X-Request-Id";
    public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";

    public static final String TRACE_ID_KEY = "traceId";
    public static final String REQUEST_ID_KEY = "requestId";
    public static final String CORRELATION_ID_KEY = "correlationId";

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String requestId = sanitizeOrGenerate(request.getHeader(REQUEST_ID_HEADER));
        String correlationId = sanitizeOrNull(request.getHeader(CORRELATION_ID_HEADER));
        if (correlationId == null) {
            correlationId = sanitizeOrNull(request.getHeader(TRACE_ID_HEADER));
        }
        if (correlationId == null) {
            correlationId = requestId;
        }

        MDC.put(REQUEST_ID_KEY, requestId);
        MDC.put(CORRELATION_ID_KEY, correlationId);
        MDC.put(TRACE_ID_KEY, correlationId);

        response.setHeader(REQUEST_ID_HEADER, requestId);
        response.setHeader(CORRELATION_ID_HEADER, correlationId);
        response.setHeader(TRACE_ID_HEADER, correlationId);
        try {
            filterChain.doFilter(request, response);
        } finally {
            MDC.remove(REQUEST_ID_KEY);
            MDC.remove(CORRELATION_ID_KEY);
            MDC.remove(TRACE_ID_KEY);
        }
    }

    private String sanitizeOrGenerate(String incoming) {
        String clean = sanitizeOrNull(incoming);
        return clean != null ? clean : UUID.randomUUID().toString().replace("-", "");
    }

    private String sanitizeOrNull(String incoming) {
        if (incoming == null || incoming.isBlank()) {
            return null;
        }
        String trimmed = incoming.trim();
        if (trimmed.length() > 64) {
            trimmed = trimmed.substring(0, 64);
        }
        return trimmed.replaceAll("[^a-zA-Z0-9._-]", "");
    }
}
