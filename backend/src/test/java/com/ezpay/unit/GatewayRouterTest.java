package com.ezpay.unit;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.payment.entity.ChaosMode;
import com.ezpay.payment.entity.GatewayConfig;
import com.ezpay.payment.entity.PaymentMethod;
import com.ezpay.payment.gateway.CircuitBreakerRegistry;
import com.ezpay.payment.gateway.GatewayAlphaAdapter;
import com.ezpay.payment.gateway.GatewayBetaAdapter;
import com.ezpay.payment.gateway.GatewayRouter;
import com.ezpay.payment.repository.GatewayConfigRepository;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class GatewayRouterTest {

    @Test
    void excludesOpenBreakersAndScoresByAffinityAndPreference() {
        EzPayProperties props = new EzPayProperties();
        props.getCircuitBreaker().setFailureThreshold(1);
        props.getCircuitBreaker().setOpenDurationSeconds(60);

        CircuitBreakerRegistry cb = new CircuitBreakerRegistry(props);
        GatewayConfigRepository repo = mock(GatewayConfigRepository.class);

        GatewayConfig alpha = GatewayConfig.builder()
                .gatewayCode("GATEWAY_UPI_ALPHA").displayName("Alpha").priority(1).feeBps(150)
                .supportedMethods("UPI,NETBANKING,CARD").enabled(true).chaosMode(ChaosMode.NORMAL)
                .simulatedLatencyMs(100).updatedAt(Instant.now()).build();
        GatewayConfig beta = GatewayConfig.builder()
                .gatewayCode("GATEWAY_PAY_BETA").displayName("Beta").priority(2).feeBps(200)
                .supportedMethods("CARD,UPI,NETBANKING").enabled(true).chaosMode(ChaosMode.NORMAL)
                .simulatedLatencyMs(140).updatedAt(Instant.now()).build();
        when(repo.findAllByOrderByPriorityAscGatewayCodeAsc()).thenReturn(List.of(alpha, beta));

        GatewayRouter router = new GatewayRouter(repo, cb, List.of(new GatewayAlphaAdapter(), new GatewayBetaAdapter()));

        // UPI prefers Alpha (affinity + priority + lower fee)
        var upiPlan = router.plan(PaymentMethod.UPI, null);
        assertEquals("GATEWAY_UPI_ALPHA", upiPlan.decision().selectedGateway());
        assertEquals(2, upiPlan.candidates().size());

        // CARD prefers Beta (primary affinity)
        var cardPlan = router.plan(PaymentMethod.CARD, null);
        assertEquals("GATEWAY_PAY_BETA", cardPlan.decision().selectedGateway());

        // Trip Alpha's breaker -> UPI routes directly to Beta
        cb.recordRetryableFailure("GATEWAY_UPI_ALPHA", 100);
        var degradedPlan = router.plan(PaymentMethod.UPI, null);
        assertEquals("GATEWAY_PAY_BETA", degradedPlan.decision().selectedGateway());
        assertEquals(1, degradedPlan.candidates().size());
    }
}
