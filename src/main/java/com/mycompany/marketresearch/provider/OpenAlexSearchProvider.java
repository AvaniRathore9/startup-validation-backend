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
public class OpenAlexSearchProvider implements ResearchProvider {

    private static final String OPENALEX_URL = "https://api.openalex.org/works";

    private final RestClient restClient;
    private final ProviderExecutionSupport support;

    public OpenAlexSearchProvider(RestClient marketResearchRestClient,
                                  ProviderExecutionSupport support) {
        this.restClient = marketResearchRestClient;
        this.support = support;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.OPENALEX;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        int limit = support.safeLimit(request.getMaxResultsPerProvider(), 5, 15);
        String query = support.buildQueryString(request);

        return support.executeWithRetry(ProviderType.OPENALEX, () -> {
            var uri = UriComponentsBuilder.fromUriString(OPENALEX_URL)
                    .queryParam("search", query)
                    .queryParam("per-page", limit)
                    .build()
                    .encode()
                    .toUri();

            Map<String, Object> body = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (body == null || !(body.get("results") instanceof List<?> rawList)) {
                return List.of();
            }

            List<UnifiedResearchResultDto> items = new ArrayList<>();
            LocalDateTime now = LocalDateTime.now();

            for (Object obj : rawList) {
                if (!(obj instanceof Map<?, ?> rawMap)) continue;
                Map<String, Object> work = (Map<String, Object>) rawMap;
                String title = str(work.get("title"));
                if (title == null) continue;

                String url = str(work.get("doi"));
                if (url == null) url = str(work.get("id"));

                UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
                dto.setProvider(ProviderType.OPENALEX.name());
                dto.setResultType("MARKET_RESEARCH_STUDY");
                dto.setTitle(title);
                dto.setDescription("Publication Year: " + work.get("publication_year")
                        + " | Citations: " + work.get("cited_by_count"));
                dto.setUrl(url);
                dto.setPublishedAt(str(work.get("publication_date")));
                dto.setRetrievedAt(now);
                dto.setScore(work.get("cited_by_count") instanceof Number c ? c.doubleValue() : null);
                dto.setCategory(str(work.get("type")));

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("openAlexId", str(work.get("id")));
                meta.put("publicationYear", work.get("publication_year"));
                meta.put("citedByCount", work.get("cited_by_count"));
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
