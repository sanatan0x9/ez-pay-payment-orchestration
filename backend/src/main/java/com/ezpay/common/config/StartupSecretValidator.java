package com.ezpay.common.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/** Fail-fast validation ensuring strong secrets are supplied in production/vercel deployments. */
@Component
@Profile("vercel")
@RequiredArgsConstructor
public class StartupSecretValidator {

    private final EzPayProperties properties;

    @PostConstruct
    void validate() {
        String jwtSecret = properties.getJwt().getSecret();
        if (jwtSecret == null || jwtSecret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalStateException("JWT_SECRET must be set and at least 32 bytes in vercel profile");
        }
        String alphaSecret = properties.getWebhook().getSecrets().get("GATEWAY_UPI_ALPHA");
        String betaSecret = properties.getWebhook().getSecrets().get("GATEWAY_PAY_BETA");
        if (alphaSecret == null || alphaSecret.length() < 16 || betaSecret == null || betaSecret.length() < 16) {
            throw new IllegalStateException("WEBHOOK_HMAC_SECRET (or per-gateway secrets) must be >= 16 chars in vercel profile");
        }
        if (properties.getSeed().isEnabled()) {
            String adminPwd = properties.getSeed().getAdminPassword();
            if (adminPwd == null || adminPwd.length() < 12) {
                throw new IllegalStateException("ADMIN_PASSWORD must be >= 12 chars when EZPAY_SEED_ENABLED=true in vercel profile");
            }
        }
    }
}
