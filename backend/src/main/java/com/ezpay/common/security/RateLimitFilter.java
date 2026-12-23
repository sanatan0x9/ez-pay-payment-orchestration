package com.ezpay.common.security;

import com.ezpay.common.config.EzPayProperties;
import com.ezpay.common.error.ErrorCode;
import com.ezpay.common.error.ErrorResponse;
import com.ezpay.common.trace.TraceIdFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.slf4j.MDC;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

@Slf4j
@Component
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private static final DefaultRedisScript<Long> INCR_WITH_EXPIRE = new DefaultRedisScript<>(
            "local c = redis.call('INCR', KEYS[1]); if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]); end; return c;",
            Long.class
    );

    private final StringRedisTemplate redisTemplate;
    private final EzPayProperties properties;
    private final ObjectMapper objectMapper;

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        if (!properties.getRateLimit().isEnabled()) {
            return true;
        }
        String path = request.getRequestURI();
        return "OPTIONS".equalsIgnoreCase(request.getMethod())
                || path.startsWith("/actuator/health")
                || path.startsWith("/v3/api-docs")
                || path.startsWith("/swagger-ui");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain) throws ServletException, IOException {
        String path = request.getRequestURI();
        boolean isAuth = path.startsWith("/api/v1/auth/login") || path.startsWith("/api/v1/auth/register");
        int limit = isAuth ? properties.getRateLimit().getAuthPerMinute()
                : properties.getRateLimit().getGeneralPerMinute();
        String subject = resolveSubject(request);
        long windowBucket = Instant.now().getEpochSecond() / 60;
        String key = "ezpay:rl:" + (isAuth ? "auth" : "gen") + ":" + subject + ":" + windowBucket;

        try {
            Long count = redisTemplate.execute(INCR_WITH_EXPIRE, List.of(key), "65");
            if (count != null) {
                long remaining = Math.max(0, limit - count);
                response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
                response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));
                if (count > limit) {
                    response.setStatus(ErrorCode.RATE_LIMIT_EXCEEDED.getStatus().value());
                    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
                    response.setHeader("Retry-After", "60");
                    ErrorResponse err = new ErrorResponse(
                            Instant.now(),
                            429,
                            ErrorCode.RATE_LIMIT_EXCEEDED.getCode(),
                            "Rate limit exceeded. Please retry shortly.",
                            MDC.get(TraceIdFilter.TRACE_ID_KEY)
                    );
                    objectMapper.writeValue(response.getOutputStream(), err);
                    return;
                }
            }
        } catch (Exception ex) {
            // Fail open with warning if Redis is momentarily unavailable
            log.warn("Redis rate limiter unavailable, allowing request: {}", ex.getMessage());
        }

        filterChain.doFilter(request, response);
    }

    private String resolveSubject(HttpServletRequest request) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof AuthPrincipal p) {
            return "u:" + p.userId();
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return "ip:" + forwarded.split(",")[0].trim();
        }
        return "ip:" + request.getRemoteAddr();
    }
}
