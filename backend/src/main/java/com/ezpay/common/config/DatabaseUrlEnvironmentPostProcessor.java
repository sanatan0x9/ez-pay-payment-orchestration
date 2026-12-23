package com.ezpay.common.config;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.env.EnvironmentPostProcessor;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/**
 * Converts standard PostgreSQL URLs (e.g. Neon's postgresql://user:pass@host/db?sslmode=require)
 * into Spring Boot JDBC properties cleanly before DataSource/Flyway auto-configuration runs.
 * Uses DATABASE_URL_UNPOOLED for Flyway advisory locks when present (best practice with Neon PgBouncer).
 */
public class DatabaseUrlEnvironmentPostProcessor implements EnvironmentPostProcessor {

    @Override
    public void postProcessEnvironment(ConfigurableEnvironment environment, SpringApplication application) {
        Map<String, Object> overrides = new HashMap<>();

        String dbUrl = firstNonBlank(
                environment.getProperty("DB_URL"),
                environment.getProperty("DATABASE_URL"),
                environment.getProperty("POSTGRES_URL"),
                environment.getProperty("POSTGRES_URL_NON_POOLING")
        );
        ParsedJdbc runtime = parsePostgresUrl(dbUrl, true);
        if (runtime != null) {
            overrides.put("spring.datasource.url", runtime.jdbcUrl());
            if (runtime.username() != null) overrides.put("spring.datasource.username", runtime.username());
            if (runtime.password() != null) overrides.put("spring.datasource.password", runtime.password());
        }

        // Route Flyway directly to Neon's unpooled endpoint when available to avoid PgBouncer advisory-lock issues
        String unpooledUrl = firstNonBlank(
                environment.getProperty("DATABASE_URL_UNPOOLED"),
                environment.getProperty("POSTGRES_URL_NON_POOLING")
        );
        ParsedJdbc flyway = parsePostgresUrl(unpooledUrl, false);
        if (flyway != null) {
            overrides.put("spring.flyway.url", flyway.jdbcUrl());
            if (flyway.username() != null) overrides.put("spring.flyway.user", flyway.username());
            if (flyway.password() != null) overrides.put("spring.flyway.password", flyway.password());
        }

        // Support Upstash Redis TLS URLs (REDIS_URL / KV_URL) automatically
        String redisUrl = firstNonBlank(
                environment.getProperty("REDIS_URL"),
                environment.getProperty("UPSTASH_REDIS_URL"),
                environment.getProperty("KV_URL")
        );
        if (redisUrl != null && (redisUrl.startsWith("rediss://") || redisUrl.startsWith("redis://"))) {
            overrides.put("spring.data.redis.url", redisUrl);
        }

        if (!overrides.isEmpty()) {
            environment.getPropertySources().addFirst(new MapPropertySource("ezpayNormalizedUrls", overrides));
        }
    }

    private ParsedJdbc parsePostgresUrl(String rawUrl, boolean isPooledHint) {
        if (rawUrl == null || (!rawUrl.startsWith("postgresql://") && !rawUrl.startsWith("postgres://"))) {
            return null;
        }
        try {
            URI uri = URI.create(rawUrl);
            String host = uri.getHost();
            int port = uri.getPort() > 0 ? uri.getPort() : 5432;
            String path = uri.getRawPath();
            String query = uri.getRawQuery();

            StringBuilder q = new StringBuilder();
            if (query != null && !query.isBlank()) {
                for (String part : query.split("&")) {
                    if (part.isBlank() || part.startsWith("channel_binding=")) continue;
                    if (q.length() > 0) q.append('&');
                    q.append(part);
                }
            }
            if (!q.toString().contains("sslmode=") && !"localhost".equalsIgnoreCase(host) && !"127.0.0.1".equals(host)) {
                if (q.length() > 0) q.append('&');
                q.append("sslmode=require");
            }
            // Disable server-side prepared statements on PgBouncer poolers (e.g. Neon -pooler)
            if (isPooledHint && host != null && host.contains("pooler") && !q.toString().contains("prepareThreshold=")) {
                if (q.length() > 0) q.append('&');
                q.append("prepareThreshold=0");
            }

            String jdbcUrl = "jdbc:postgresql://" + host + ":" + port + path + (q.length() > 0 ? "?" + q : "");
            String username = null;
            String password = null;
            String userInfo = uri.getRawUserInfo();
            if (userInfo != null && userInfo.contains(":")) {
                int idx = userInfo.indexOf(':');
                username = URLDecoder.decode(userInfo.substring(0, idx), StandardCharsets.UTF_8);
                password = URLDecoder.decode(userInfo.substring(idx + 1), StandardCharsets.UTF_8);
            }
            return new ParsedJdbc(jdbcUrl, username, password);
        } catch (Exception ex) {
            return null;
        }
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v.trim();
            }
        }
        return null;
    }

    private record ParsedJdbc(String jdbcUrl, String username, String password) {
    }
}
