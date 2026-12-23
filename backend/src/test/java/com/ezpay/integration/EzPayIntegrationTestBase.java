package com.ezpay.integration;

import com.ezpay.auth.entity.Role;
import com.ezpay.auth.entity.User;
import com.ezpay.auth.repository.UserRepository;
import com.ezpay.common.security.JwtService;
import com.ezpay.payment.entity.ChaosMode;
import com.ezpay.payment.gateway.CircuitBreakerRegistry;
import com.ezpay.payment.repository.GatewayConfigRepository;
import com.ezpay.wallet.entity.Wallet;
import com.ezpay.wallet.service.WalletService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.UUID;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
public abstract class EzPayIntegrationTestBase {

    @Autowired
    protected MockMvc mockMvc;

    @Autowired
    protected ObjectMapper objectMapper;

    @Autowired
    protected UserRepository userRepository;

    @Autowired
    protected WalletService walletService;

    @Autowired
    protected JwtService jwtService;

    @Autowired
    protected PasswordEncoder passwordEncoder;

    @Autowired
    protected GatewayConfigRepository gatewayConfigRepository;

    @Autowired
    protected CircuitBreakerRegistry circuitBreakerRegistry;

    @Autowired
    protected JdbcTemplate jdbcTemplate;

    @MockitoBean
    protected StringRedisTemplate stringRedisTemplate;

    @BeforeEach
    void resetGatewaysAndBreakers() {
        gatewayConfigRepository.findAll().forEach(g -> {
            g.setEnabled(true);
            g.setChaosMode(ChaosMode.NORMAL);
            g.setSimulatedLatencyMs(1);
            gatewayConfigRepository.save(g);
            circuitBreakerRegistry.reset(g.getGatewayCode());
        });
    }

    protected TestAccount createAccount(Role role) {
        String tag = UUID.randomUUID().toString().substring(0, 8);
        String email = "test-" + tag + "@ezpay.in";
        Instant now = Instant.now();
        User u = userRepository.save(User.builder()
                .id(UUID.randomUUID())
                .email(email)
                .passwordHash(passwordEncoder.encode("Secret@123"))
                .fullName("Test User " + tag)
                .upiHandle("u" + tag + "@ezpay")
                .role(role)
                .active(true)
                .createdAt(now)
                .updatedAt(now)
                .build());
        Wallet w = walletService.createDefaultWallet(u.getId(), "Primary Wallet " + tag);
        String token = jwtService.generateToken(u.getId(), u.getEmail(), u.getRole().name());
        return new TestAccount(u, w, token);
    }

    protected record TestAccount(User user, Wallet wallet, String token) {
        public String bearer() {
            return "Bearer " + token;
        }
    }
}
