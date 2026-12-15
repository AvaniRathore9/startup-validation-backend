package com.mycompany.marketresearch.service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.MarketResearchSearchResponse;
import com.mycompany.marketresearch.dto.ProviderExecutionStatusDto;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;
import com.mycompany.marketresearch.entity.MarketResearchItem;
import com.mycompany.marketresearch.entity.MarketResearchQuery;
import com.mycompany.marketresearch.provider.HackerNewsProvider;
import com.mycompany.marketresearch.provider.ProviderSearchResult;
import com.mycompany.marketresearch.provider.ProviderType;
import com.mycompany.marketresearch.provider.ResearchProvider;
import com.mycompany.marketresearch.provider.StackExchangeProvider;
import com.mycompany.marketresearch.repository.MarketResearchItemRepository;
import com.mycompany.marketresearch.repository.MarketResearchQueryRepository;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@Service
public class MarketResearchService {

    private static final String ACCURACY_NOTE =
            "Results reflect external provider outputs at retrieval time. "
            + "Tavily extractions and community discussions are not verified financial facts; "
            + "missing fields are omitted rather than estimated.";

    private final Map<ProviderType, ResearchProvider> providers = new EnumMap<>(ProviderType.class);
    private final HackerNewsProvider hackerNewsProvider;
    private final StackExchangeProvider stackExchangeProvider;
    private final MarketResearchProperties properties;
    private final MarketResearchQueryRepository queryRepository;
    private final MarketResearchItemRepository itemRepository;
    private final ObjectMapper objectMapper;
    private final ExecutorService researchExecutor = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "fc-research-worker");
        t.setDaemon(true);
        return t;
    });

    public MarketResearchService(List<ResearchProvider> providerList,
                                 HackerNewsProvider hackerNewsProvider,
                                 StackExchangeProvider stackExchangeProvider,
                                 MarketResearchProperties properties,
                                 MarketResearchQueryRepository queryRepository,
                                 MarketResearchItemRepository itemRepository,
                                 ObjectMapper objectMapper) {
        for (ResearchProvider provider : providerList) {
            this.providers.put(provider.getType(), provider);
        }
        this.hackerNewsProvider = hackerNewsProvider;
        this.stackExchangeProvider = stackExchangeProvider;
        this.properties = properties;
        this.queryRepository = queryRepository;
        this.itemRepository = itemRepository;
        this.objectMapper = objectMapper;
    }

    @PreDestroy
    public void shutdownExecutor() {
        researchExecutor.shutdownNow();
    }

    @Transactional
    public MarketResearchSearchResponse search(MarketResearchSearchRequest request) {
        if (request == null) {
            throw new IllegalArgumentException("Search request body is required");
        }
        boolean hasIdea = request.getIdea() != null && !request.getIdea().isBlank();
        boolean hasKeywords = request.getKeywords() != null
                && request.getKeywords().stream().anyMatch(k -> k != null && !k.isBlank());
        if (!hasIdea && !hasKeywords) {
            throw new IllegalArgumentException("Provide at least 'idea' or non-empty 'keywords'");
        }

        List<ProviderType> requestedProviders = resolveRequestedProviders(request.getSources());
        String country = (request.getCountry() != null && !request.getCountry().isBlank())
                ? request.getCountry().trim().toUpperCase(Locale.ROOT)
                : "IN";

        String queryHash = computeQueryHash(request, requestedProviders, country);
        MarketResearchQuery existingQuery = queryRepository.findByQueryHash(queryHash).orElse(null);

        if (existingQuery != null && isCacheFresh(existingQuery)) {
            return buildCachedResponse(existingQuery, request);
        }

        List<String> successfulProviders = new ArrayList<>();
        List<ProviderExecutionStatusDto> failedProviders = new ArrayList<>();
        Map<String, List<UnifiedResearchResultDto>> providerResults = new LinkedHashMap<>();

        Map<ProviderType, CompletableFuture<ProviderSearchResult>> futures = new LinkedHashMap<>();
        for (ProviderType type : requestedProviders) {
            ResearchProvider provider = providers.get(type);
            if (provider == null) {
                futures.put(type, CompletableFuture.completedFuture(new ProviderSearchResult(
                        new ProviderExecutionStatusDto(type.name(), "UNAVAILABLE", 0, "Provider not registered"),
                        List.of())));
            } else if (requestedProviders.size() == 1) {
                futures.put(type, CompletableFuture.completedFuture(provider.search(request)));
            } else {
                futures.put(type, CompletableFuture.supplyAsync(() -> provider.search(request), researchExecutor)
                        .orTimeout(12, TimeUnit.SECONDS)
                        .exceptionally(ex -> new ProviderSearchResult(
                                new ProviderExecutionStatusDto(type.name(), "ERROR", 0,
                                        ex.getCause() != null ? ex.getCause().getMessage() : ex.getMessage()),
                                List.of())));
            }
        }

        for (ProviderType type : requestedProviders) {
            ProviderSearchResult result = futures.get(type).join();
            if (result.isSuccess()) {
                successfulProviders.add(type.name());
                providerResults.put(type.name(), result.items());
            } else {
                failedProviders.add(result.status());
                providerResults.put(type.name(), List.of());
            }
        }

        MarketResearchQuery queryEntity = existingQuery != null ? existingQuery : new MarketResearchQuery();
        queryEntity.setQueryHash(queryHash);
        queryEntity.setIdea(hasIdea ? request.getIdea().trim() : String.join(", ", request.getKeywords()));
        queryEntity.setKeywords(request.getKeywords() != null ? String.join(", ", request.getKeywords()) : "");
        queryEntity.setCountry(country);
        queryEntity.setRequestedSources(requestedProviders.stream().map(Enum::name).reduce((a, b) -> a + "," + b).orElse(""));
        queryEntity.setSuccessfulProviders(String.join(",", successfulProviders));
        queryEntity.setFailedProvidersJson(writeJsonSafe(failedProviders));
        queryEntity.setRetrievedAt(LocalDateTime.now());

        int totalSaved = 0;
        for (List<UnifiedResearchResultDto> list : providerResults.values()) {
            totalSaved += list.size();
        }
        queryEntity.setTotalResults(totalSaved);
        MarketResearchQuery savedQuery = queryRepository.save(queryEntity);

        for (Map.Entry<String, List<UnifiedResearchResultDto>> entry : providerResults.entrySet()) {
            for (UnifiedResearchResultDto dto : entry.getValue()) {
                MarketResearchItem savedItem = persistItem(savedQuery, dto);
                dto.setId(savedItem.getId());
            }
        }

        MarketResearchSearchResponse response = new MarketResearchSearchResponse();
        response.setQueryId(savedQuery.getId());
        response.setIdea(savedQuery.getIdea());
        response.setKeywords(request.getKeywords());
        response.setCountry(country);
        response.setCached(false);
        response.setTotalResults(totalSaved);
        response.setSuccessfulProviders(successfulProviders);
        response.setFailedProviders(failedProviders);
        response.setProviderResults(providerResults);
        response.setDataAccuracyNote(ACCURACY_NOTE);
        response.setRetrievedAt(savedQuery.getRetrievedAt());
        return response;
    }

    public ProviderSearchResult testSingleProvider(ProviderType type, String query, String country,
                                                   String searchDepth, Integer limit,
                                                   String feed, String site) {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("Query parameter 'query' is required");
        }
        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea(query.trim());
        req.setCountry(country != null ? country : "IN");
        req.setSearchDepth(searchDepth != null ? searchDepth : "basic");
        req.setMaxResultsPerProvider(limit != null ? limit : 5);

        if (type == ProviderType.HACKER_NEWS && feed != null && !feed.isBlank()) {
            return hackerNewsProvider.searchByFeed(req, feed);
        }
        if (type == ProviderType.STACK_EXCHANGE && site != null && !site.isBlank()) {
            return stackExchangeProvider.searchSite(req, site);
        }
        ResearchProvider provider = providers.get(type);
        if (provider == null) {
            throw new IllegalArgumentException("Unsupported provider: " + type);
        }
        return provider.search(req);
    }

    public List<MarketResearchQuery> getSearchHistory() {
        return queryRepository.findAll().stream()
                .sorted(java.util.Comparator.comparing(MarketResearchQuery::getRetrievedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .limit(50)
                .toList();
    }

    private MarketResearchSearchResponse buildCachedResponse(MarketResearchQuery queryEntity,
                                                             MarketResearchSearchRequest request) {
        List<MarketResearchItem> items = itemRepository.findByQueryIdOrderByIdAsc(queryEntity.getId());
        Map<String, List<UnifiedResearchResultDto>> grouped = new LinkedHashMap<>();

        for (MarketResearchItem item : items) {
            UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
            dto.setId(item.getId());
            dto.setProvider(item.getProvider());
            dto.setResultType(item.getResultType());
            dto.setTitle(item.getTitle());
            dto.setDescription(item.getDescription());
            dto.setUrl(item.getUrl());
            dto.setPublishedAt(item.getPublishedAt());
            dto.setRetrievedAt(item.getRetrievedAt());
            dto.setScore(item.getScore());
            dto.setCategory(item.getCategory());
            dto.setSourceMetadata(readMetadataSafe(item.getSourceMetadataJson()));
            grouped.computeIfAbsent(item.getProvider(), k -> new ArrayList<>()).add(dto);
        }

        List<String> okProviders = (queryEntity.getSuccessfulProviders() == null || queryEntity.getSuccessfulProviders().isBlank())
                ? List.of()
                : List.of(queryEntity.getSuccessfulProviders().split(","));

        List<ProviderExecutionStatusDto> failed = readFailedSafe(queryEntity.getFailedProvidersJson());

        MarketResearchSearchResponse response = new MarketResearchSearchResponse();
        response.setQueryId(queryEntity.getId());
        response.setIdea(queryEntity.getIdea());
        response.setKeywords(request.getKeywords());
        response.setCountry(queryEntity.getCountry());
        response.setCached(true);
        response.setTotalResults(items.size());
        response.setSuccessfulProviders(okProviders);
        response.setFailedProviders(failed);
        response.setProviderResults(grouped);
        response.setDataAccuracyNote(ACCURACY_NOTE);
        response.setRetrievedAt(queryEntity.getRetrievedAt());
        return response;
    }

    private MarketResearchItem persistItem(MarketResearchQuery query, UnifiedResearchResultDto dto) {
        String urlHash = sha256(dto.getUrl());
        MarketResearchItem existing = itemRepository
                .findByQueryIdAndProviderAndUrlHash(query.getId(), dto.getProvider(), urlHash)
                .orElse(null);

        MarketResearchItem entity = existing != null ? existing : new MarketResearchItem();
        entity.setQuery(query);
        entity.setProvider(dto.getProvider());
        entity.setResultType(dto.getResultType());
        entity.setTitle(truncate(dto.getTitle(), 500));
        entity.setDescription(dto.getDescription());
        entity.setUrl(truncate(dto.getUrl(), 1000));
        entity.setUrlHash(urlHash);
        entity.setPublishedAt(truncate(dto.getPublishedAt(), 80));
        entity.setScore(dto.getScore());
        entity.setCategory(truncate(dto.getCategory(), 100));
        entity.setSourceMetadataJson(writeJsonSafe(dto.getSourceMetadata()));
        entity.setRetrievedAt(dto.getRetrievedAt() != null ? dto.getRetrievedAt() : LocalDateTime.now());
        return itemRepository.save(entity);
    }

    private List<ProviderType> resolveRequestedProviders(List<String> sources) {
        if (sources == null || sources.isEmpty()) {
            return defaultActiveProviders();
        }
        List<ProviderType> result = new ArrayList<>();
        for (String src : sources) {
            if (src == null || src.isBlank()) continue;
            try {
                ProviderType type = ProviderType.valueOf(src.trim().toUpperCase(Locale.ROOT));
                if (!result.contains(type)) result.add(type);
            } catch (IllegalArgumentException ex) {
                throw new IllegalArgumentException("Unsupported provider in 'sources': " + src);
            }
        }
        return result.isEmpty() ? defaultActiveProviders() : result;
    }

    private List<ProviderType> defaultActiveProviders() {
        List<ProviderType> active = new ArrayList<>();
        if (properties.getBrave().isEnabled()
                && properties.getBrave().getApiKey() != null
                && !properties.getBrave().getApiKey().isBlank()) {
            active.add(ProviderType.BRAVE);
        }
        if (properties.getTavily().isEnabled()
                && properties.getTavily().getApiKey() != null
                && !properties.getTavily().getApiKey().isBlank()) {
            active.add(ProviderType.TAVILY);
        }
        if (properties.getHackerNews().isEnabled()) active.add(ProviderType.HACKER_NEWS);
        if (properties.getStackExchange().isEnabled()) active.add(ProviderType.STACK_EXCHANGE);
        active.add(ProviderType.ITUNES_APPS);
        active.add(ProviderType.WIKIPEDIA);
        active.add(ProviderType.OPENALEX);
        active.add(ProviderType.DUCKDUCKGO);
        active.add(ProviderType.INDIA_NEWS);
        return active;
    }

    private boolean isCacheFresh(MarketResearchQuery query) {
        int ttlHours = Math.max(properties.getCacheTtlHours(), 0);
        if (ttlHours == 0) return false;
        return query.getRetrievedAt().isAfter(LocalDateTime.now().minusHours(ttlHours));
    }

    private String computeQueryHash(MarketResearchSearchRequest req, List<ProviderType> sources, String country) {
        String ideaPart = req.getIdea() != null ? req.getIdea().trim().toLowerCase(Locale.ROOT) : "";
        String kwPart = req.getKeywords() != null
                ? req.getKeywords().stream().filter(k -> k != null && !k.isBlank())
                .map(k -> k.trim().toLowerCase(Locale.ROOT)).sorted().reduce((a, b) -> a + "|" + b).orElse("")
                : "";
        String srcPart = sources.stream().map(Enum::name).sorted().reduce((a, b) -> a + "," + b).orElse("");
        String depth = req.getSearchDepth() != null ? req.getSearchDepth().trim().toLowerCase(Locale.ROOT) : "basic";
        int limit = req.getMaxResultsPerProvider() != null ? req.getMaxResultsPerProvider() : 5;
        return sha256(ideaPart + "::" + kwPart + "::" + country + "::" + srcPart + "::" + depth + "::" + limit);
    }

    private String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (Exception ex) {
            throw new IllegalStateException("SHA-256 unavailable", ex);
        }
    }

    private String writeJsonSafe(Object obj) {
        if (obj == null) return null;
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return null;
        }
    }

    private Map<String, Object> readMetadataSafe(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private List<ProviderExecutionStatusDto> readFailedSafe(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private String truncate(String s, int maxLen) {
        if (s == null) return null;
        return s.length() <= maxLen ? s : s.substring(0, maxLen);
    }
}
