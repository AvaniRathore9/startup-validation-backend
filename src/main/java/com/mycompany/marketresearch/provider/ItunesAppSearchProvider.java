package com.mycompany.marketresearch.provider;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Component
public class ItunesAppSearchProvider implements ResearchProvider {

    private static final String ITUNES_SEARCH_URL = "https://itunes.apple.com/search";

    private final RestClient restClient;
    private final ProviderExecutionSupport support;
    private final ObjectMapper objectMapper;

    public ItunesAppSearchProvider(RestClient marketResearchRestClient,
                                   ProviderExecutionSupport support,
                                   ObjectMapper objectMapper) {
        this.restClient = marketResearchRestClient;
        this.support = support;
        this.objectMapper = objectMapper;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.ITUNES_APPS;
    }

    @Override
    @SuppressWarnings("unchecked")
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        int limit = support.safeLimit(request.getMaxResultsPerProvider(), 5, 15);
        String country = (request.getCountry() != null && !request.getCountry().isBlank())
                ? request.getCountry().trim().toLowerCase(Locale.ROOT)
                : "in";
        String query = support.buildQueryString(request);

        return support.executeWithRetry(ProviderType.ITUNES_APPS, () -> {
            var uri = UriComponentsBuilder.fromUriString(ITUNES_SEARCH_URL)
                    .queryParam("term", query)
                    .queryParam("country", country)
                    .queryParam("entity", "software")
                    .queryParam("limit", limit)
                    .build()
                    .encode()
                    .toUri();

            String rawJson = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(String.class);

            Map<String, Object> body = (rawJson != null && !rawJson.isBlank())
                    ? objectMapper.readValue(rawJson, new TypeReference<>() {})
                    : null;

            if (body == null || !(body.get("results") instanceof List<?> rawList)) {
                return List.of();
            }

            List<UnifiedResearchResultDto> items = new ArrayList<>();
            LocalDateTime now = LocalDateTime.now();

            for (Object obj : rawList) {
                if (!(obj instanceof Map<?, ?> rawMap)) continue;
                Map<String, Object> app = (Map<String, Object>) rawMap;
                String trackName = str(app.get("trackName"));
                if (trackName == null) continue;

                String seller = str(app.get("sellerName"));
                String price = str(app.get("formattedPrice"));
                String genre = str(app.get("primaryGenreName"));
                String desc = str(app.get("description"));
                if (desc != null && desc.length() > 350) {
                    desc = desc.substring(0, 350) + "...";
                }

                UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
                dto.setProvider(ProviderType.ITUNES_APPS.name());
                dto.setResultType("MOBILE_APP_COMPETITOR");
                dto.setTitle(trackName + (seller != null ? " — " + seller : ""));
                dto.setDescription(desc);
                dto.setUrl(str(app.get("trackViewUrl")));
                dto.setPublishedAt(str(app.get("releaseDate")));
                dto.setRetrievedAt(now);
                double avgRating = app.get("averageUserRating") instanceof Number r ? r.doubleValue() : 0.0;
                int ratingCount = app.get("userRatingCount") instanceof Number c ? c.intValue() : 0;
                dto.setScore(avgRating > 0.0 && ratingCount > 0 ? avgRating : null);
                dto.setCategory(genre != null ? genre : "Mobile App");

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("appName", trackName);
                meta.put("developer", seller);
                meta.put("price", price);
                meta.put("priceAmount", app.get("price"));
                meta.put("currency", str(app.get("currency")));
                meta.put("ratingCount", app.get("userRatingCount"));
                meta.put("logoUrl", str(app.get("artworkUrl100")) != null ? str(app.get("artworkUrl100")) : str(app.get("artworkUrl60")));
                meta.put("sellerUrl", str(app.get("sellerUrl")));
                meta.put("bundleId", str(app.get("bundleId")));
                meta.put("countryStore", country.toUpperCase(Locale.ROOT));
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
