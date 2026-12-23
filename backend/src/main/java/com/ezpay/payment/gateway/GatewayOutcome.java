package com.ezpay.payment.gateway;

public enum GatewayOutcome {
    SUCCEEDED,
    PENDING,
    RETRYABLE_FAILURE,
    DECLINED
}
