package com.mycompany.config;

import java.io.IOException;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Per-IP sliding-window rate limiter to protect backend threads and external API quotas
 * under heavy traffic or behind a reverse-proxy load balancer.
 */
@Component
public class RateLimitFilter extends OncePerRequestFilter {

    private static final long WINDOW_MS = 60_000L;
    private static final int HEAVY_LIMIT_PER_MIN = 25;
    private static final int AUTH_LIMIT_PER_MIN = 35;
    private static final int DEFAULT_LIMIT_PER_MIN = 150;

    private record WindowCounter(long windowStartMs, AtomicInteger count) {}

    private final Map<String, WindowCounter> buckets = new ConcurrentHashMap<>();
    private final AtomicInteger cleanupTicker = new AtomicInteger(0);

    public int getActiveBucketCount() {
        return buckets.size();
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request,
                                    HttpServletResponse response,
                                    FilterChain filterChain)
            throws ServletException, IOException {

        String path = request.getRequestURI();
        if ("OPTIONS".equalsIgnoreCase(request.getMethod())
                || path == null
                || !path.startsWith("/api/")
                || "/api/health".equals(path)) {
            filterChain.doFilter(request, response);
            return;
        }

        String clientIp = resolveClientIp(request);
        String tier;
        int limit;

        if (path.startsWith("/api/market/research/search")
                || path.startsWith("/api/reports/generate")
                || path.startsWith("/api/market/businesses/compare")) {
            tier = "heavy";
            limit = HEAVY_LIMIT_PER_MIN;
        } else if (path.startsWith("/api/auth/") || path.startsWith("/api/otp/")) {
            tier = "auth";
            limit = AUTH_LIMIT_PER_MIN;
        } else {
            tier = "std";
            limit = DEFAULT_LIMIT_PER_MIN;
        }

        String key = clientIp + ":" + tier;
        long now = System.currentTimeMillis();

        WindowCounter counter = buckets.compute(key, (k, existing) -> {
            if (existing == null || now - existing.windowStartMs() >= WINDOW_MS) {
                return new WindowCounter(now, new AtomicInteger(1));
            }
            existing.count().incrementAndGet();
            return existing;
        });

        if (cleanupTicker.incrementAndGet() % 500 == 0) {
            buckets.entrySet().removeIf(e -> now - e.getValue().windowStartMs() >= WINDOW_MS * 2);
        }

        int current = counter.count().get();
        int remaining = Math.max(0, limit - current);
        response.setHeader("X-RateLimit-Limit", String.valueOf(limit));
        response.setHeader("X-RateLimit-Remaining", String.valueOf(remaining));

        if (current > limit) {
            response.setStatus(HttpStatus.TOO_MANY_REQUESTS.value());
            response.setHeader("Retry-After", "60");
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(
                    "{\"status\":429,\"timestamp\":\"" + Instant.now()
                    + "\",\"message\":\"Too many requests. Please wait a moment and try again.\"}");
            return;
        }

        filterChain.doFilter(request, response);
    }

    private String resolveClientIp(HttpServletRequest request) {
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr() != null ? request.getRemoteAddr() : "unknown";
    }
}
