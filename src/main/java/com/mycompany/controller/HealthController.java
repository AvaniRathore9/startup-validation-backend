package com.mycompany.controller;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.config.RateLimitFilter;
import com.mycompany.marketresearch.service.OverpassBusinessClient;

/**
 * Lightweight unauthenticated health/readiness endpoint for reverse-proxy load balancers
 * (Nginx, AWS ALB, Cloudflare) to verify instance and MySQL availability.
 */
@RestController
@RequestMapping("/api/health")
public class HealthController {

    private final JdbcTemplate jdbcTemplate;
    private final OverpassBusinessClient overpassBusinessClient;
    private final RateLimitFilter rateLimitFilter;

    public HealthController(JdbcTemplate jdbcTemplate,
                            OverpassBusinessClient overpassBusinessClient,
                            RateLimitFilter rateLimitFilter) {
        this.jdbcTemplate = jdbcTemplate;
        this.overpassBusinessClient = overpassBusinessClient;
        this.rateLimitFilter = rateLimitFilter;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> health() {
        boolean dbUp = false;
        long dbLatencyMs = -1;
        long start = System.currentTimeMillis();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = true;
            dbLatencyMs = System.currentTimeMillis() - start;
        } catch (Exception ignored) {
            dbUp = false;
        }

        Runtime rt = Runtime.getRuntime();
        long heapUsedMb = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long heapMaxMb = rt.maxMemory() / (1024 * 1024);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", dbUp ? "UP" : "DEGRADED");
        body.put("database", dbUp ? "UP" : "DOWN");
        body.put("databaseLatencyMs", dbLatencyMs);
        body.put("activeThreads", Thread.activeCount());
        body.put("availableProcessors", rt.availableProcessors());
        body.put("jvmHeapUsedMb", heapUsedMb);
        body.put("jvmHeapMaxMb", heapMaxMb);
        body.put("activeRateLimitBuckets", rateLimitFilter.getActiveBucketCount());
        body.put("overpassMirrors", overpassBusinessClient.getMirrorHealth());
        body.put("timestamp", Instant.now().toString());

        return dbUp
                ? ResponseEntity.ok(body)
                : ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE).body(body);
    }
}
