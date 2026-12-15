package com.mycompany.marketresearch.config;

import org.springframework.stereotype.Component;

/**
 * Enforces sequential requests and a polite delay against the public Overpass API.
 */
@Component
public class OverpassRateLimiter {

    private static final long MIN_INTERVAL_MS = 1000L;
    private long lastRequestAtMs = 0L;

    public synchronized void acquire() {
        long now = System.currentTimeMillis();
        long waitMs = (lastRequestAtMs + MIN_INTERVAL_MS) - now;
        if (waitMs > 0) {
            try {
                Thread.sleep(waitMs);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Overpass rate limit", e);
            }
        }
        lastRequestAtMs = System.currentTimeMillis();
    }
}
