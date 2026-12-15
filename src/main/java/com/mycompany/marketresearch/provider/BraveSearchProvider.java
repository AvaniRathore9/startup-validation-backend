package com.mycompany.marketresearch.provider;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Component
public class BraveSearchProvider implements ResearchProvider {

    private static final String BRAVE_SEARCH_URL = "https://api.search.brave.com/res/v1/web/search";

    private final RestClient restClient;
    private final MarketResearchProperties properties;
    private final ProviderExecutionSupport support;

    public BraveSearchProvider(RestClient marketResearchRestClient,
                               MarketResearchProperties properties,
                               ProviderExecutionSupport support) {
        this.restClient = marketResearchRestClient;
        this.properties = properties;
        this.support = support;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.BRAVE;
    }

    @Override
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        if (!properties.getBrave().isEnabled()) {
            return support.skipped(ProviderType.BRAVE, "DISABLED", "Brave Search provider is disabled");
        }
        String apiKey = properties.getBrave().getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            return support.skipped(ProviderType.BRAVE, "MISSING_API_KEY",
                    "BRAVE_API_KEY environment variable is not set");
        }

        String query = support.buildQueryString(request);
        if (query.isBlank()) {
            return support.failed(ProviderType.BRAVE, "INVALID_QUERY", "Search query is empty");
        }

        int count = support.safeLimit(request.getMaxResultsPerProvider(), 5, 20);
        String country = (request.getCountry() != null && !request.getCountry().isBlank())
                ? request.getCountry().trim().toUpperCase()
                : "IN";

        return support.executeWithRetry(ProviderType.BRAVE, () -> {
            URI uri = UriComponentsBuilder.fromUriString(BRAVE_SEARCH_URL)
                    .queryParam("q", query)
                    .queryParam("country", country)
                    .queryParam("count", count)
                    .build()
                    .encode()
                    .toUri();

            Map<String, Object> body = restClient.get()
                    .uri(uri)
                    .header("X-Subscription-Token", apiKey.trim())
                    .header(HttpHeaders.ACCEPT, MediaType.APPLICATION_JSON_VALUE)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            return parseResults(body);
        });
    }

    @SuppressWarnings("unchecked")
    private List<UnifiedResearchResultDto> parseResults(Map<String, Object> body) {
        if (body == null || !(body.get("web") instanceof Map<?, ?> webMap)) {
            return List.of();
        }
        Object rawResults = webMap.get("results");
        if (!(rawResults instanceof List<?> resultList)) {
            return List.of();
        }

        List<UnifiedResearchResultDto> items = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        for (Object obj : resultList) {
            if (!(obj instanceof Map<?, ?> row)) continue;
            String title = str(row.get("title"));
            String url = str(row.get("url"));
            if (title == null || url == null) continue;

            UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
            dto.setProvider(ProviderType.BRAVE.name());
            dto.setResultType("WEB_RESULT");
            dto.setTitle(title);
            dto.setDescription(str(row.get("description")));
            dto.setUrl(url);
            dto.setPublishedAt(str(row.get("page_age")));
            dto.setRetrievedAt(now);
            dto.setCategory(str(row.get("type")));

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("age", row.get("age"));
            if (row.get("meta_url") instanceof Map<?, ?> metaUrl) {
                meta.put("hostname", metaUrl.get("hostname"));
            }
            dto.setSourceMetadata(meta);
            items.add(dto);
        }
        return items;
    }

    private String str(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }
}
