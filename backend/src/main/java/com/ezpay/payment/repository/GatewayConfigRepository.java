package com.ezpay.payment.repository;

import com.ezpay.payment.entity.GatewayConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface GatewayConfigRepository extends JpaRepository<GatewayConfig, String> {
    List<GatewayConfig> findAllByOrderByPriorityAscGatewayCodeAsc();
}
