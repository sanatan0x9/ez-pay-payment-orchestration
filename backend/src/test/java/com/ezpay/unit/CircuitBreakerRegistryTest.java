package com.ezpay.unit;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.payment.gateway.CircuitBreakerRegistry;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class CircuitBreakerRegistryTest {

    @Test
    void opensAfterThresholdAndDoesNotTripOnBusinessDecline() {
        EzPayProperties props = new EzPayProperties();
        props.getCircuitBreaker().setFailureThreshold(2);
        props.getCircuitBreaker().setOpenDurationSeconds(60);
        CircuitBreakerRegistry cb = new CircuitBreakerRegistry(props);

        assertTrue(cb.allowRequest("GATEWAY_UPI_ALPHA"));
        cb.recordBusinessDecline("GATEWAY_UPI_ALPHA");
        cb.recordBusinessDecline("GATEWAY_UPI_ALPHA");
        assertEquals(CircuitBreakerRegistry.State.CLOSED, cb.snapshot("GATEWAY_UPI_ALPHA").state());

        cb.recordRetryableFailure("GATEWAY_UPI_ALPHA");
        assertEquals(CircuitBreakerRegistry.State.CLOSED, cb.snapshot("GATEWAY_UPI_ALPHA").state());

        cb.recordRetryableFailure("GATEWAY_UPI_ALPHA");
        assertEquals(CircuitBreakerRegistry.State.OPEN, cb.snapshot("GATEWAY_UPI_ALPHA").state());
        assertFalse(cb.allowRequest("GATEWAY_UPI_ALPHA"));

        cb.reset("GATEWAY_UPI_ALPHA");
        assertTrue(cb.allowRequest("GATEWAY_UPI_ALPHA"));
        assertEquals(CircuitBreakerRegistry.State.CLOSED, cb.snapshot("GATEWAY_UPI_ALPHA").state());
    }
}
