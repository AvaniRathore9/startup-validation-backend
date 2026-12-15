package com.mycompany.marketresearch.config;

import org.springframework.stereotype.Component;

/**
 * Enforces Nominatim's public usage policy (max 1 request per second).
 */
@Component
public class NominatimRateLimiter {

    private static final long MIN_INTERVAL_MS = 1100L;
    private long lastRequestAtMs = 0L;

    public synchronized void acquire() {
        long now = System.currentTimeMillis();
        long waitMs = (lastRequestAtMs + MIN_INTERVAL_MS) - now;
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Nominatim rate limit", e);
            }
        }
        lastRequestAtMs = System.currentTimeMillis();
    }
}
