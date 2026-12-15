package com.mycompany.marketresearch.service;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Free, keyless official India Post PIN Code lookup service (api.postalpincode.in).
 */
@Service
public class IndiaPostPinCodeClient {

    private static final Logger log = LoggerFactory.getLogger(IndiaPostPinCodeClient.class);

    private record CachedPin(Map<String, Object> payload, long expiresAtMs) {}

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, CachedPin> cache = new ConcurrentHashMap<>();

    public IndiaPostPinCodeClient(RestClient marketResearchRestClient, ObjectMapper objectMapper) {
        this.restClient = marketResearchRestClient;
        this.objectMapper = objectMapper;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> lookupPinCode(String pinCode) {
        if (pinCode == null || !pinCode.trim().matches("\\d{6}")) {
            throw new IllegalArgumentException("Valid 6-digit Indian PIN code is required");
        }
        String pin = pinCode.trim();
        CachedPin cached = cache.get(pin);
        if (cached != null && System.currentTimeMillis() < cached.expiresAtMs()) {
            return cached.payload();
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("pinCode", pin);
        out.put("country", "India");

        try {
            String raw = restClient.get()
                    .uri("https://api.postalpincode.in/pincode/" + pin)
                    .retrieve()
                    .body(String.class);

            if (raw != null && raw.trim().startsWith("[")) {
                List<Map<String, Object>> parsed = objectMapper.readValue(raw, new TypeReference<>() {});
                if (!parsed.isEmpty()) {
                    Map<String, Object> entry = parsed.get(0);
                    String status = String.valueOf(entry.getOrDefault("Status", "Error"));
                    out.put("status", status);
                    out.put("message", entry.getOrDefault("Message", ""));
                    if ("Success".equalsIgnoreCase(status) && entry.get("PostOffice") instanceof List<?> offices && !offices.isEmpty()) {
                        Map<String, Object> first = (Map<String, Object>) offices.get(0);
                        out.put("district", first.getOrDefault("District", ""));
                        out.put("state", first.getOrDefault("State", ""));
                        out.put("division", first.getOrDefault("Division", ""));
                        out.put("region", first.getOrDefault("Region", ""));
                        List<String> postOfficeNames = new ArrayList<>();
                        for (Object o : offices) {
                            if (o instanceof Map<?, ?> m && m.get("Name") != null) {
                                postOfficeNames.add(String.valueOf(m.get("Name")));
                            }
                        }
                        out.put("localities", postOfficeNames);
                        out.put("source", "India Post Official PIN API");
                        cache.put(pin, new CachedPin(out, System.currentTimeMillis() + 24 * 60 * 60_000L));
                        return out;
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("India Post PIN lookup failed for {}: {}", pin, ex.getMessage());
            out.put("status", "UNAVAILABLE");
            out.put("message", "India Post API temporarily unavailable");
        }
        return out;
    }
}
