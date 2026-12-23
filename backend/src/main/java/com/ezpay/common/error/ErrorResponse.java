package com.ezpay.common.error;

import java.time.Instant;
import java.util.Map;

public record ErrorResponse(
        Instant timestamp,
        int status,
        String errorCode,
        String message,
        String traceId,
        Map<String, String> fieldErrors
) {
    public ErrorResponse(Instant timestamp, int status, String errorCode, String message, String traceId) {
        this(timestamp, status, errorCode, message, traceId, null);
    }
}
