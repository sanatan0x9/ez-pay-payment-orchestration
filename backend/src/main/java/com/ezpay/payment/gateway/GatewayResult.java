package com.ezpay.payment.gateway;

public record GatewayResult(
        String gatewayCode,
        GatewayOutcome outcome,
        boolean retryable,
        int latencyMs,
        String gatewayReference,
        String errorCode,
        String errorMessage
) {
    public static GatewayResult succeeded(String code, int latencyMs, String ref) {
        return new GatewayResult(code, GatewayOutcome.SUCCEEDED, false, latencyMs, ref, null, null);
    }

    public static GatewayResult pending(String code, int latencyMs, String ref) {
        return new GatewayResult(code, GatewayOutcome.PENDING, false, latencyMs, ref, null, "Awaiting async gateway webhook");
    }

    public static GatewayResult retryableFailure(String code, int latencyMs, String errCode, String errMsg) {
        return new GatewayResult(code, GatewayOutcome.RETRYABLE_FAILURE, true, latencyMs, null, errCode, errMsg);
    }

    public static GatewayResult declined(String code, int latencyMs, String errCode, String errMsg) {
        return new GatewayResult(code, GatewayOutcome.DECLINED, false, latencyMs, null, errCode, errMsg);
    }
}
