package com.ezpay.payment.gateway;

public interface PaymentGatewayAdapter {
    String gatewayCode();
    GatewayResult charge(GatewayRequest request);
}
