package com.mycompany.marketresearch.provider;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * Free, keyless web knowledge search using DuckDuckGo's public Instant Answer API.
 */
@Component
public class DuckDuckGoProvider implements ResearchProvider {

    private static final String DDG_API_URL = "https://api.duckduckgo.com/";

    private final RestClient restClient;
    private final ProviderExecutionSupport support;
    private final ObjectMapper objectMapper;

    public DuckDuckGoProvider(RestClient marketResearchRestClient,
                              ProviderExecutionSupport support,
                              ObjectMapper objectMapper) {
        this.restClient = marketResearchRestClient;
        this.support = support;
        this.objectMapper = objectMapper;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.DUCKDUCKGO;
    }

    @Override
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        String query = support.buildQueryString(request);
        if (query.isBlank()) {
            return support.failed(ProviderType.DUCKDUCKGO, "INVALID_QUERY", "Search query is empty");
        }

        int maxResults = support.safeLimit(request.getMaxResultsPerProvider(), 5, 15);

        return support.executeWithRetry(ProviderType.DUCKDUCKGO, () -> {
            URI uri = UriComponentsBuilder.fromUriString(DDG_API_URL)
                    .queryParam("q", query)
                    .queryParam("format", "json")
                    .queryParam("no_html", "1")
                    .queryParam("skip_disambig", "1")
                    .build()
                    .encode()
                    .toUri();

            String rawJson = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(String.class);

            if (rawJson == null || rawJson.isBlank()) {
                return List.of();
            }
            Map<String, Object> body = objectMapper.readValue(rawJson, new TypeReference<>() {});
            return parseResults(body, maxResults, query);
        });
    }

    private List<UnifiedResearchResultDto> parseResults(Map<String, Object> body, int maxResults, String query) {
        if (body == null) {
            return List.of();
        }
        List<UnifiedResearchResultDto> items = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        String heading = str(body.get("Heading"));
        String abstractText = str(body.get("AbstractText"));
        String abstractUrl = str(body.get("AbstractURL"));
        String abstractSource = str(body.get("AbstractSource"));
        if (abstractText != null && abstractUrl != null) {
            UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
            dto.setId(0L);
            dto.setProvider(ProviderType.DUCKDUCKGO.name());
            dto.setResultType("WEB_KNOWLEDGE");
            dto.setTitle(heading != null ? heading : query);
            dto.setDescription(abstractText);
            dto.setUrl(abstractUrl);
            dto.setRetrievedAt(now);
            dto.setCategory("Web Knowledge");
            Map<String, Object> meta = new LinkedHashMap<>();
            if (abstractSource != null) meta.put("source", abstractSource);
            dto.setSourceMetadata(meta);
            items.add(dto);
        }

        if (body.get("RelatedTopics") instanceof List<?> topics) {
            int idx = 0;
            for (Object entry : topics) {
                if (items.size() >= maxResults) break;
                if (!(entry instanceof Map<?, ?> topic)) continue;
                String text = str(topic.get("Text"));
                String firstUrl = str(topic.get("FirstURL"));
                if (text == null || firstUrl == null) continue;

                UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
                dto.setId((long) (++idx));
                dto.setProvider(ProviderType.DUCKDUCKGO.name());
                dto.setResultType("WEB_RESULT");
                dto.setTitle(text.length() > 90 ? text.substring(0, 87) + "..." : text);
                dto.setDescription(text);
                dto.setUrl(firstUrl);
                dto.setRetrievedAt(now);
                dto.setCategory("Related Topic");
                dto.setSourceMetadata(Map.of("origin", "DuckDuckGo Instant Answer"));
                items.add(dto);
            }
        }
        return items;
    }

    private String str(Object val) {
        if (val == null) return null;
        String s = String.valueOf(val).trim();
        return s.isEmpty() ? null : s;
    }
}
