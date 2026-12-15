package com.mycompany.marketresearch.service;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Free, keyless World Bank Open Data API for verified India macroeconomic & digital adoption indicators.
 */
@Service
public class WorldBankIndiaClient {

    private static final Logger log = LoggerFactory.getLogger(WorldBankIndiaClient.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private volatile Map<String, Object> cachedPayload;
    private volatile long cacheExpiresAtMs = 0L;

    public WorldBankIndiaClient(RestClient marketResearchRestClient, ObjectMapper objectMapper) {
        this.restClient = marketResearchRestClient;
        this.objectMapper = objectMapper;
    }

    public Map<String, Object> getIndiaMacroIndicators() {
        if (cachedPayload != null && System.currentTimeMillis() < cacheExpiresAtMs) {
            return cachedPayload;
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("country", "India (IND)");
        out.put("source", "World Bank Open Data API (v2)");
        out.put("gdpGrowthAnnualPct", fetchLatestIndicator("NY.GDP.MKTP.KD.ZG"));
        out.put("internetUsersPctPopulation", fetchLatestIndicator("IT.NET.USER.ZS"));
        out.put("urbanPopulationPct", fetchLatestIndicator("SP.URB.TOTL.IN.ZS"));
        out.put("retrievedAt", Instant.now().toString());

        cachedPayload = out;
        cacheExpiresAtMs = System.currentTimeMillis() + 24 * 60 * 60_000L;
        return out;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> fetchLatestIndicator(String indicatorCode) {
        Map<String, Object> metric = new LinkedHashMap<>();
        metric.put("indicator", indicatorCode);
        try {
            String url = "https://api.worldbank.org/v2/country/IND/indicator/"
                    + indicatorCode + "?format=json&per_page=5";
            String raw = restClient.get().uri(url).retrieve().body(String.class);
            if (raw != null && raw.trim().startsWith("[")) {
                List<Object> top = objectMapper.readValue(raw, new TypeReference<>() {});
                if (top.size() > 1 && top.get(1) instanceof List<?> rows) {
                    for (Object obj : rows) {
                        if (obj instanceof Map<?, ?> row && row.get("value") != null) {
                            metric.put("year", row.get("date"));
                            metric.put("value", row.get("value"));
                            if (row.get("indicator") instanceof Map<?, ?> indMeta) {
                                metric.put("name", indMeta.get("value"));
                            }
                            return metric;
                        }
                    }
                }
            }
        } catch (Exception ex) {
            log.warn("World Bank indicator {} fetch failed: {}", indicatorCode, ex.getMessage());
        }
        metric.put("value", null);
        metric.put("note", "Unavailable at retrieval time");
        return metric;
    }
}
