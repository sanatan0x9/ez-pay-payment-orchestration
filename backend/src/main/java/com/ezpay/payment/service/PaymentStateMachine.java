package com.ezpay.payment.service;

import com.ezpay.common.error.ApiException;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.payment.entity.PaymentStatus;
import org.springframework.stereotype.Component;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

@Component
public class PaymentStateMachine {

    private static final Map<PaymentStatus, Set<PaymentStatus>> ALLOWED = new EnumMap<>(PaymentStatus.class);

    static {
        ALLOWED.put(PaymentStatus.INITIATED, EnumSet.of(PaymentStatus.PENDING_GATEWAY, PaymentStatus.FAILED));
        ALLOWED.put(PaymentStatus.PENDING_GATEWAY, EnumSet.of(PaymentStatus.SUCCEEDED, PaymentStatus.FAILED));
        ALLOWED.put(PaymentStatus.SUCCEEDED, EnumSet.of(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED));
        ALLOWED.put(PaymentStatus.PARTIALLY_REFUNDED, EnumSet.of(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED));
        ALLOWED.put(PaymentStatus.FAILED, EnumSet.noneOf(PaymentStatus.class));
        ALLOWED.put(PaymentStatus.REFUNDED, EnumSet.noneOf(PaymentStatus.class));
    }

    public boolean canTransition(PaymentStatus from, PaymentStatus to) {
        return ALLOWED.getOrDefault(from, EnumSet.noneOf(PaymentStatus.class)).contains(to);
    }

    public void assertTransition(PaymentStatus from, PaymentStatus to) {
        if (!canTransition(from, to)) {
            throw new ApiException(ErrorCode.ILLEGAL_STATE_TRANSITION,
                    "Illegal payment status transition from " + from + " to " + to);
        }
    }
}
