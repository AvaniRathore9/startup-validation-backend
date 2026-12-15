package com.mycompany.marketresearch.provider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Component
public class WikipediaSearchProvider implements ResearchProvider {

    private static final String WIKI_API_URL = "https://en.wikipedia.org/w/api.php";

    private final RestClient restClient;
    private final ProviderExecutionSupport support;

    public WikipediaSearchProvider(RestClient marketResearchRestClient,
                                   ProviderExecutionSupport support) {
        this.restClient = marketResearchRestClient;
        this.support = support;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.WIKIPEDIA;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        int limit = support.safeLimit(request.getMaxResultsPerProvider(), 5, 15);
        String query = support.buildQueryString(request);
        if (request.getCountry() != null && "IN".equalsIgnoreCase(request.getCountry().trim())
                && !query.toLowerCase().contains("india")) {
            query = query + " India";
        }
        String finalQuery = query;

        return support.executeWithRetry(ProviderType.WIKIPEDIA, () -> {
            var uri = UriComponentsBuilder.fromUriString(WIKI_API_URL)
                    .queryParam("action", "query")
                    .queryParam("list", "search")
                    .queryParam("srsearch", finalQuery)
                    .queryParam("srlimit", limit)
                    .queryParam("format", "json")
                    .build()
                    .encode()
                    .toUri();

            Map<String, Object> body = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (body == null || !(body.get("query") instanceof Map<?, ?> queryMap)) {
                return List.of();
            }
            Object rawSearch = queryMap.get("search");
            if (!(rawSearch instanceof List<?> rawList)) {
                return List.of();
            }

            List<UnifiedResearchResultDto> items = new ArrayList<>();
            LocalDateTime now = LocalDateTime.now();

            for (Object obj : rawList) {
                if (!(obj instanceof Map<?, ?> rawMap)) continue;
                Map<String, Object> entry = (Map<String, Object>) rawMap;
                String title = str(entry.get("title"));
                Object pageIdObj = entry.get("pageid");
                if (title == null || pageIdObj == null) continue;

                String snippet = str(entry.get("snippet"));
                if (snippet != null) {
                    snippet = snippet.replaceAll("<[^>]*>", "");
                }

                UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
                dto.setProvider(ProviderType.WIKIPEDIA.name());
                dto.setResultType("INDUSTRY_KNOWLEDGE");
                dto.setTitle(title);
                dto.setDescription(snippet);
                dto.setUrl("https://en.wikipedia.org/?curid=" + pageIdObj);
                dto.setPublishedAt(str(entry.get("timestamp")));
                dto.setRetrievedAt(now);
                dto.setScore(entry.get("wordcount") instanceof Number w ? w.doubleValue() : null);
                dto.setCategory("Encyclopedia / Market Context");

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("pageId", pageIdObj);
                meta.put("wordCount", entry.get("wordcount"));
                dto.setSourceMetadata(meta);

                items.add(dto);
            }
            return items;
        });
    }

    private String str(Object val) {
        if (val == null) return null;
        String s = String.valueOf(val).trim();
        return s.isEmpty() ? null : s;
    }
}
