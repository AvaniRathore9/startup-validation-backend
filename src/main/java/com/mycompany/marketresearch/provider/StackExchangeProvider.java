package com.mycompany.marketresearch.provider;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.GZIPInputStream;

import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class StackExchangeProvider implements ResearchProvider {

    private static final String STACK_EXCHANGE_URL = "https://api.stackexchange.com/2.3/search/advanced";

    private final RestClient restClient;
    private final MarketResearchProperties properties;
    private final ProviderExecutionSupport support;
    private final ObjectMapper objectMapper;
    private volatile long backoffUntilMs = 0L;

    public StackExchangeProvider(RestClient marketResearchRestClient,
                                 MarketResearchProperties properties,
                                 ProviderExecutionSupport support,
                                 ObjectMapper objectMapper) {
        this.restClient = marketResearchRestClient;
        this.properties = properties;
        this.support = support;
        this.objectMapper = objectMapper;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.STACK_EXCHANGE;
    }

    @Override
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        return searchSite(request, "stackoverflow");
    }

    public ProviderSearchResult searchSite(MarketResearchSearchRequest request, String site) {
        if (!properties.getStackExchange().isEnabled()) {
            return support.skipped(ProviderType.STACK_EXCHANGE, "DISABLED",
                    "Stack Exchange provider is disabled");
        }

        String query = support.buildQueryString(request);
        if (query.isBlank()) {
            return support.failed(ProviderType.STACK_EXCHANGE, "INVALID_QUERY", "Search query is empty");
        }

        long nowMs = System.currentTimeMillis();
        if (nowMs < backoffUntilMs) {
            return support.failed(ProviderType.STACK_EXCHANGE, "BACKOFF_ACTIVE",
                    "Stack Exchange backoff active; retry after " + ((backoffUntilMs - nowMs) / 1000 + 1) + "s");
        }

        int pageSize = support.safeLimit(request.getMaxResultsPerProvider(), 5, 25);
        String targetSite = (site != null && !site.isBlank()) ? site.trim().toLowerCase() : "stackoverflow";

        return support.executeWithRetry(ProviderType.STACK_EXCHANGE, () -> {
            UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(STACK_EXCHANGE_URL)
                    .queryParam("order", "desc")
                    .queryParam("sort", "relevance")
                    .queryParam("q", query)
                    .queryParam("site", targetSite)
                    .queryParam("pagesize", pageSize);

            String appKey = properties.getStackExchange().getApiKey();
            if (appKey != null && !appKey.isBlank()) {
                builder.queryParam("key", appKey.trim());
            }

            URI uri = builder.build().encode().toUri();
            ResponseEntity<byte[]> response = restClient.get()
                    .uri(uri)
                    .header(HttpHeaders.ACCEPT_ENCODING, "gzip")
                    .retrieve()
                    .toEntity(byte[].class);

            Map<String, Object> body = decodePayload(response.getBody(), response.getHeaders());
            if (body != null && body.get("backoff") instanceof Number backoffSec) {
                backoffUntilMs = System.currentTimeMillis() + (backoffSec.longValue() * 1000L);
            }

            return parseResults(body, targetSite);
        });
    }

    private Map<String, Object> decodePayload(byte[] rawBytes, HttpHeaders headers) {
        if (rawBytes == null || rawBytes.length == 0) {
            return Map.of();
        }
        try {
            byte[] jsonBytes = rawBytes;
            boolean gzipped = isGzip(rawBytes)
                    || (headers.getFirst(HttpHeaders.CONTENT_ENCODING) != null
                    && headers.getFirst(HttpHeaders.CONTENT_ENCODING).toLowerCase().contains("gzip"));
            if (gzipped) {
                try (GZIPInputStream gis = new GZIPInputStream(new ByteArrayInputStream(rawBytes))) {
                    jsonBytes = gis.readAllBytes();
                }
            }
            return objectMapper.readValue(new String(jsonBytes, StandardCharsets.UTF_8), new TypeReference<>() {});
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to decode Stack Exchange response", ex);
        }
    }

    private boolean isGzip(byte[] bytes) {
        return bytes.length >= 2 && (bytes[0] == (byte) 0x1f) && (bytes[1] == (byte) 0x8b);
    }

    private List<UnifiedResearchResultDto> parseResults(Map<String, Object> body, String site) {
        if (body == null || !(body.get("items") instanceof List<?> rawItems)) {
            return List.of();
        }

        Object quotaRemaining = body.get("quota_remaining");
        List<UnifiedResearchResultDto> results = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (Object obj : rawItems) {
            if (!(obj instanceof Map<?, ?> row)) continue;
            String title = str(row.get("title"));
            String link = str(row.get("link"));
            if (title == null || link == null) continue;

            UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
            dto.setProvider(ProviderType.STACK_EXCHANGE.name());
            dto.setResultType("CUSTOMER_PAIN_POINT");
            dto.setTitle(title);
            dto.setDescription("Tags: " + String.valueOf(row.get("tags"))
                    + " | Answers: " + String.valueOf(row.get("answer_count"))
                    + " | Answered: " + String.valueOf(row.get("is_answered")));
            dto.setUrl(link);
            if (row.get("creation_date") instanceof Number epochSec) {
                dto.setPublishedAt(Instant.ofEpochSecond(epochSec.longValue()).toString());
            }
            dto.setRetrievedAt(now);
            if (row.get("score") instanceof Number scoreNum) {
                dto.setScore(scoreNum.doubleValue());
            }
            dto.setCategory(site);

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("site", site);
            meta.put("questionId", row.get("question_id"));
            meta.put("answerCount", row.get("answer_count"));
            meta.put("isAnswered", row.get("is_answered"));
            meta.put("tags", row.get("tags"));
            meta.put("quotaRemaining", quotaRemaining);
            dto.setSourceMetadata(meta);
            results.add(dto);
        }
        return results;
    }

    private String str(Object v) {
        if (v == null) return null;
        String s = HtmlUtils.htmlUnescape(String.valueOf(v).trim());
        return s.isEmpty() ? null : s;
    }
}
