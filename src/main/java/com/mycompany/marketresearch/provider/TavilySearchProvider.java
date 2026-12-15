package com.mycompany.marketresearch.provider;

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

import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Component
public class TavilySearchProvider implements ResearchProvider {

    private static final String TAVILY_SEARCH_URL = "https://api.tavily.com/search";

    private final RestClient restClient;
    private final MarketResearchProperties properties;
    private final ProviderExecutionSupport support;

    public TavilySearchProvider(RestClient marketResearchRestClient,
                                MarketResearchProperties properties,
                                ProviderExecutionSupport support) {
        this.restClient = marketResearchRestClient;
        this.properties = properties;
        this.support = support;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.TAVILY;
    }

    @Override
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        if (!properties.getTavily().isEnabled()) {
            return support.skipped(ProviderType.TAVILY, "DISABLED", "Tavily provider is disabled");
        }
        String apiKey = properties.getTavily().getApiKey();
        if (apiKey == null || apiKey.isBlank()) {
            return support.skipped(ProviderType.TAVILY, "MISSING_API_KEY",
                    "TAVILY_API_KEY environment variable is not set");
        }

        String query = support.buildQueryString(request);
        if (query.isBlank()) {
            return support.failed(ProviderType.TAVILY, "INVALID_QUERY", "Search query is empty");
        }

        String depth = "advanced".equalsIgnoreCase(request.getSearchDepth()) ? "advanced" : "basic";
        int maxResults = support.safeLimit(request.getMaxResultsPerProvider(), 5, 20);

        return support.executeWithRetry(ProviderType.TAVILY, () -> {
            Map<String, Object> payload = Map.of(
                    "query", query,
                    "search_depth", depth,
                    "topic", "general",
                    "max_results", maxResults,
                    "include_answer", false,
                    "include_raw_content", false
            );

            Map<String, Object> body = restClient.post()
                    .uri(TAVILY_SEARCH_URL)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey.trim())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(payload)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            return parseResults(body, depth);
        });
    }

    private List<UnifiedResearchResultDto> parseResults(Map<String, Object> body, String depth) {
        if (body == null || !(body.get("results") instanceof List<?> resultList)) {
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
            dto.setProvider(ProviderType.TAVILY.name());
            dto.setResultType("AI_WEB_EXTRACTION");
            dto.setTitle(title);
            dto.setDescription(str(row.get("content")));
            dto.setUrl(url);
            dto.setPublishedAt(str(row.get("published_date")));
            dto.setRetrievedAt(now);
            if (row.get("score") instanceof Number n) {
                dto.setScore(n.doubleValue());
            }
            dto.setCategory("WEB_RESEARCH");

            Map<String, Object> meta = new LinkedHashMap<>();
            meta.put("searchDepth", depth);
            meta.put("verifiedFinancialData", false);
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
