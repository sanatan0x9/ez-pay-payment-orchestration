package com.ezpay.unit;

import com.ezpay.common.error.ApiException;
import com.ezpay.payment.entity.PaymentStatus;
import com.ezpay.payment.service.PaymentStateMachine;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class PaymentStateMachineTest {

    private final PaymentStateMachine sm = new PaymentStateMachine();

    @Test
    void allowsValidForwardTransitions() {
        assertTrue(sm.canTransition(PaymentStatus.INITIATED, PaymentStatus.PENDING_GATEWAY));
        assertTrue(sm.canTransition(PaymentStatus.PENDING_GATEWAY, PaymentStatus.SUCCEEDED));
        assertTrue(sm.canTransition(PaymentStatus.PENDING_GATEWAY, PaymentStatus.FAILED));
        assertTrue(sm.canTransition(PaymentStatus.SUCCEEDED, PaymentStatus.PARTIALLY_REFUNDED));
        assertTrue(sm.canTransition(PaymentStatus.SUCCEEDED, PaymentStatus.REFUNDED));
        assertTrue(sm.canTransition(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.PARTIALLY_REFUNDED));
        assertTrue(sm.canTransition(PaymentStatus.PARTIALLY_REFUNDED, PaymentStatus.REFUNDED));
    }

    @Test
    void rejectsIllegalTransitions() {
        assertThrows(ApiException.class,
                () -> sm.assertTransition(PaymentStatus.FAILED, PaymentStatus.SUCCEEDED));
        assertThrows(ApiException.class,
                () -> sm.assertTransition(PaymentStatus.FAILED, PaymentStatus.REFUNDED));
        assertThrows(ApiException.class,
                () -> sm.assertTransition(PaymentStatus.REFUNDED, PaymentStatus.PARTIALLY_REFUNDED));
        assertThrows(ApiException.class,
                () -> sm.assertTransition(PaymentStatus.SUCCEEDED, PaymentStatus.FAILED));
        assertThrows(ApiException.class,
                () -> sm.assertTransition(PaymentStatus.INITIATED, PaymentStatus.SUCCEEDED));
    }
}
