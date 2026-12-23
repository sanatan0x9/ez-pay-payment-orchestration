package com.ezpay.payment.entity;

public enum PaymentStatus {
    INITIATED,
    PENDING_GATEWAY,
    SUCCEEDED,
    FAILED,
    PARTIALLY_REFUNDED,
    REFUNDED
}
