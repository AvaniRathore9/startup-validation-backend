package com.mycompany.marketresearch.provider;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Component
public class HackerNewsProvider implements ResearchProvider {

    private static final String HN_BASE_URL = "https://hacker-news.firebaseio.com/v0";
    private static final int MAX_STORY_SCAN = 8;

    private final RestClient restClient;
    private final MarketResearchProperties properties;
    private final ProviderExecutionSupport support;

    public HackerNewsProvider(RestClient marketResearchRestClient,
                              MarketResearchProperties properties,
                              ProviderExecutionSupport support) {
        this.restClient = marketResearchRestClient;
        this.properties = properties;
        this.support = support;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.HACKER_NEWS;
    }

    @Override
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        return searchByFeed(request, "topstories");
    }

    public ProviderSearchResult searchByFeed(MarketResearchSearchRequest request, String feedName) {
        if (!properties.getHackerNews().isEnabled()) {
            return support.skipped(ProviderType.HACKER_NEWS, "DISABLED", "Hacker News provider is disabled");
        }

        String normalizedFeed = switch (feedName != null ? feedName.toLowerCase(Locale.ROOT) : "topstories") {
            case "newstories", "beststories", "askstories", "showstories" -> feedName.toLowerCase(Locale.ROOT);
            default -> "topstories";
        };

        int maxResults = support.safeLimit(request.getMaxResultsPerProvider(), 5, 15);
        List<String> filterTerms = extractTerms(request);

        return support.executeWithRetry(ProviderType.HACKER_NEWS, () -> {
            List<Long> ids = restClient.get()
                    .uri(HN_BASE_URL + "/{feed}.json", normalizedFeed)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (ids == null || ids.isEmpty()) {
                return List.of();
            }

            List<UnifiedResearchResultDto> matched = new ArrayList<>();
            List<UnifiedResearchResultDto> fallback = new ArrayList<>();
            LocalDateTime now = LocalDateTime.now();

            int limit = Math.min(ids.size(), MAX_STORY_SCAN);
            for (int i = 0; i < limit && matched.size() < maxResults; i++) {
                Long id = ids.get(i);
                Map<String, Object> item = fetchItem(id);
                if (item == null || !"story".equals(item.get("type"))) continue;

                String title = str(item.get("title"));
                if (title == null) continue;

                UnifiedResearchResultDto dto = toDto(item, normalizedFeed, now);
                if (matchesTerms(title, str(item.get("text")), filterTerms)) {
                    attachCommentSnippets(dto, item.get("kids"));
                    matched.add(dto);
                } else if (fallback.size() < maxResults) {
                    fallback.add(dto);
                }
            }

            if (!matched.isEmpty()) {
                return matched;
            }
            List<UnifiedResearchResultDto> algoliaHits = searchAlgolia(request, maxResults, now);
            return algoliaHits.isEmpty() ? fallback : algoliaHits;
        });
    }

    @SuppressWarnings("unchecked")
    private List<UnifiedResearchResultDto> searchAlgolia(MarketResearchSearchRequest request,
                                                       int maxResults,
                                                       LocalDateTime now) {
        String query = support.buildQueryString(request);
        if (query == null || query.isBlank()) {
            return List.of();
        }
        try {
            var uri = UriComponentsBuilder.fromUriString("https://hn.algolia.com/api/v1/search")
                    .queryParam("query", query)
                    .queryParam("tags", "story")
                    .queryParam("hitsPerPage", maxResults)
                    .build()
                    .encode()
                    .toUri();

            Map<String, Object> body = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (body == null || !(body.get("hits") instanceof List<?> rawHits)) {
                return List.of();
            }

            List<UnifiedResearchResultDto> results = new ArrayList<>();
            for (Object obj : rawHits) {
                if (!(obj instanceof Map<?, ?> rawMap)) continue;
                Map<String, Object> hit = (Map<String, Object>) rawMap;
                String title = str(hit.get("title"));
                if (title == null) continue;

                String objectId = str(hit.get("objectID"));
                String url = str(hit.get("url"));
                if (url == null && objectId != null) {
                    url = "https://news.ycombinator.com/item?id=" + objectId;
                }

                UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
                dto.setProvider(ProviderType.HACKER_NEWS.name());
                dto.setResultType("STARTUP_DISCUSSION");
                dto.setTitle(title);
                dto.setDescription(str(hit.get("story_text")));
                dto.setUrl(url);
                dto.setPublishedAt(str(hit.get("created_at")));
                dto.setRetrievedAt(now);
                dto.setScore(hit.get("points") instanceof Number n ? n.doubleValue() : null);
                dto.setCategory("algolia_search");

                Map<String, Object> meta = new LinkedHashMap<>();
                meta.put("hnItemId", objectId);
                meta.put("author", str(hit.get("author")));
                meta.put("commentCount", hit.get("num_comments") instanceof Number c ? c.intValue() : null);
                dto.setSourceMetadata(meta);
                results.add(dto);
            }
            return results;
        } catch (RestClientException ex) {
            return List.of();
        }
    }

    private Map<String, Object> fetchItem(Long id) {
        try {
            return restClient.get()
                    .uri(HN_BASE_URL + "/item/{id}.json", id)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException ignored) {
            return null;
        }
    }

    private UnifiedResearchResultDto toDto(Map<String, Object> item, String feed, LocalDateTime now) {
        Object idObj = item.get("id");
        String url = str(item.get("url"));
        if (url == null && idObj != null) {
            url = "https://news.ycombinator.com/item?id=" + idObj;
        }

        UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
        dto.setProvider(ProviderType.HACKER_NEWS.name());
        dto.setResultType("STARTUP_DISCUSSION");
        dto.setTitle(str(item.get("title")));
        dto.setDescription(str(item.get("text")));
        dto.setUrl(url);
        if (item.get("time") instanceof Number epochSec) {
            dto.setPublishedAt(Instant.ofEpochSecond(epochSec.longValue()).toString());
        }
        dto.setRetrievedAt(now);
        if (item.get("score") instanceof Number scoreNum) {
            dto.setScore(scoreNum.doubleValue());
        }
        dto.setCategory(feed);

        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("hnItemId", idObj);
        meta.put("author", item.get("by"));
        meta.put("commentCount", item.get("descendants"));
        meta.put("feed", feed);
        dto.setSourceMetadata(meta);
        return dto;
    }

    private void attachCommentSnippets(UnifiedResearchResultDto dto, Object kidsObj) {
        if (!(kidsObj instanceof List<?> kids) || kids.isEmpty()) return;
        List<String> snippets = new ArrayList<>();
        int maxComments = Math.min(kids.size(), 2);
        for (int i = 0; i < maxComments; i++) {
            if (kids.get(i) instanceof Number kidId) {
                Map<String, Object> comment = fetchItem(kidId.longValue());
                if (comment != null && comment.get("text") != null) {
                    snippets.add(String.valueOf(comment.get("text")));
                }
            }
        }
        if (!snippets.isEmpty()) {
            dto.getSourceMetadata().put("topComments", snippets);
        }
    }

    private List<String> extractTerms(MarketResearchSearchRequest request) {
        List<String> terms = new ArrayList<>();
        if (request.getKeywords() != null) {
            for (String kw : request.getKeywords()) {
                if (kw != null && !kw.isBlank()) {
                    for (String token : kw.toLowerCase(Locale.ROOT).split("\\s+")) {
                        if (token.length() >= 3) terms.add(token);
                    }
                }
            }
        }
        if (request.getIdea() != null && !request.getIdea().isBlank()) {
            for (String token : request.getIdea().toLowerCase(Locale.ROOT).split("\\s+")) {
                if (token.length() >= 4) terms.add(token);
            }
        }
        return terms;
    }

    private boolean matchesTerms(String title, String text, List<String> terms) {
        if (terms.isEmpty()) return true;
        String haystack = (title + " " + (text != null ? text : "")).toLowerCase(Locale.ROOT);
        for (String t : terms) {
            if (haystack.contains(t)) return true;
        }
        return false;
    }

    private String str(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        return s.isEmpty() ? null : s;
    }
}
