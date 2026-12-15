package com.mycompany.marketresearch.service;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LiveCompetitorSearchRequest;
import com.mycompany.marketresearch.dto.LiveCompetitorSearchResponse;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.NearbyBusinessResponse;
import com.mycompany.marketresearch.dto.ProviderExecutionStatusDto;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;
import com.mycompany.marketresearch.exception.InvalidLocationException;
import com.mycompany.marketresearch.provider.IndiaNewsProvider;
import com.mycompany.marketresearch.provider.ItunesAppSearchProvider;
import com.mycompany.marketresearch.provider.ProviderSearchResult;
import com.mycompany.marketresearch.provider.WikipediaSearchProvider;

@Service
public class LiveCompetitorSearchService {

    private static final Logger log = LoggerFactory.getLogger(LiveCompetitorSearchService.class);
    private static final String PHOTON_URL = "https://photon.komoot.io/api/";
    private static final String OSM_ATTRIBUTION = "© OpenStreetMap contributors (https://www.openstreetmap.org/copyright)";
    private static final int DEFAULT_LIVE_RADIUS_KM = 2;

    private final GeocodingService geocodingService;
    private final BusinessDiscoveryService businessDiscoveryService;
    private final ItunesAppSearchProvider itunesProvider;
    private final IndiaNewsProvider indiaNewsProvider;
    private final WikipediaSearchProvider wikipediaProvider;
    private final RestClient fastRestClient;

    private final ExecutorService executor = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "fc-live-competitors");
        t.setDaemon(true);
        return t;
    });

    public LiveCompetitorSearchService(GeocodingService geocodingService,
                                       BusinessDiscoveryService businessDiscoveryService,
                                       ItunesAppSearchProvider itunesProvider,
                                       IndiaNewsProvider indiaNewsProvider,
                                       WikipediaSearchProvider wikipediaProvider,
                                       @Qualifier("fastLiveRestClient") RestClient fastLiveRestClient) {
        this.geocodingService = geocodingService;
        this.businessDiscoveryService = businessDiscoveryService;
        this.itunesProvider = itunesProvider;
        this.indiaNewsProvider = indiaNewsProvider;
        this.wikipediaProvider = wikipediaProvider;
        this.fastRestClient = fastLiveRestClient;
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }

    public LiveCompetitorSearchResponse searchLive(LiveCompetitorSearchRequest req) {
        if (req == null) {
            throw new IllegalArgumentException("Search request body is required");
        }
        String ideaName = clean(req.getIdeaName());
        String category = clean(req.getCategory());
        String description = clean(req.getDescription());
        if (ideaName == null && category == null) {
            throw new IllegalArgumentException("Provide ideaName or category to search competitors");
        }

        long t0 = System.currentTimeMillis();
        int radiusKm = req.getRadiusKm() != null ? req.getRadiusKm() : DEFAULT_LIVE_RADIUS_KM;
        boolean forceRefresh = Boolean.TRUE.equals(req.getForceRefresh());
        boolean includeAllIfEmpty = !Boolean.FALSE.equals(req.getIncludeAllNearbyIfEmpty());

        LocationRequest locReq = buildLocationRequest(req, radiusKm);
        LocationResponse location = geocodingService.resolveLocation(locReq);
        if (!location.isActiveMarketCoverage()) {
            throw new InvalidLocationException(
                    "Active FirstCheck local discovery currently covers India only.");
        }

        String mappedOsmCategory = mapToOsmCategoryCode(ideaName, category, description);
        String conciseQuery = buildConciseSearchQuery(ideaName, category);
        String photonKeyword = resolvePhotonKeyword(mappedOsmCategory, category, ideaName);

        // 1. Run all 4 real-time sources in parallel with strict per-source timeouts.
        CompletableFuture<NearbyBusinessResponse> overpassFuture = CompletableFuture.supplyAsync(
                () -> businessDiscoveryService.discoverNearbyBusinesses(
                        location, mappedOsmCategory, 0, 50, forceRefresh),
                executor)
                .orTimeout(5, TimeUnit.SECONDS)
                .exceptionally(ex -> {
                    log.warn("Overpass live call timed out/failed: {}", ex.getMessage());
                    return null;
                });

        CompletableFuture<List<BusinessSummaryDto>> photonFuture = CompletableFuture.supplyAsync(
                () -> fetchPhotonPoisInRadius(
                        location.getLatitude(), location.getLongitude(), location.getRadiusKm(),
                        photonKeyword, null),
                executor)
                .orTimeout(4, TimeUnit.SECONDS)
                .exceptionally(ex -> List.of());

        MarketResearchSearchRequest onlineReq = new MarketResearchSearchRequest();
        onlineReq.setIdea(conciseQuery);
        onlineReq.setKeywords(req.getKeywords());
        onlineReq.setCountry("IN");
        onlineReq.setMaxResultsPerProvider(8);

        CompletableFuture<ProviderSearchResult> itunesFuture = CompletableFuture.supplyAsync(
                () -> itunesProvider.search(onlineReq), executor)
                .orTimeout(4, TimeUnit.SECONDS)
                .exceptionally(ex -> new ProviderSearchResult(
                        new ProviderExecutionStatusDto("ITUNES_APPS", "TIMEOUT", 0, "iTunes request timed out"),
                        List.of()));

        MarketResearchSearchRequest newsReq = new MarketResearchSearchRequest();
        String placeHint = firstNonBlank(location.getCity(), location.getDistrict(), "India");
        newsReq.setIdea(conciseQuery + " " + placeHint);
        newsReq.setCountry("IN");
        newsReq.setMaxResultsPerProvider(6);

        CompletableFuture<ProviderSearchResult> newsFuture = CompletableFuture.supplyAsync(
                () -> indiaNewsProvider.search(newsReq), executor)
                .orTimeout(4, TimeUnit.SECONDS)
                .exceptionally(ex -> new ProviderSearchResult(
                        new ProviderExecutionStatusDto("INDIA_NEWS", "TIMEOUT", 0, "Google News RSS timed out"),
                        List.of()));

        CompletableFuture<ProviderSearchResult> wikiFuture = CompletableFuture.supplyAsync(
                () -> wikipediaProvider.search(onlineReq), executor)
                .orTimeout(4, TimeUnit.SECONDS)
                .exceptionally(ex -> new ProviderSearchResult(
                        new ProviderExecutionStatusDto("WIKIPEDIA", "TIMEOUT", 0, "Wikipedia timed out"),
                        List.of()));

        CompletableFuture.allOf(overpassFuture, photonFuture, itunesFuture, newsFuture, wikiFuture).join();

        NearbyBusinessResponse overpassResp = overpassFuture.join();
        List<BusinessSummaryDto> photonPois = photonFuture.join();
        ProviderSearchResult itunesRes = itunesFuture.join();
        ProviderSearchResult newsRes = newsFuture.join();
        ProviderSearchResult wikiRes = wikiFuture.join();

        List<BusinessSummaryDto> mergedOffline = mergeOfflineBusinesses(
                overpassResp != null ? overpassResp.getBusinesses() : List.of(),
                photonPois,
                location.getRadiusKm());

        boolean broadened = false;
        if (mergedOffline.isEmpty() && includeAllIfEmpty && mappedOsmCategory != null) {
            broadened = true;
            CompletableFuture<NearbyBusinessResponse> broadOverpass = CompletableFuture.supplyAsync(
                    () -> businessDiscoveryService.discoverNearbyBusinesses(
                            location, null, 0, 50, false),
                    executor)
                    .orTimeout(4, TimeUnit.SECONDS)
                    .exceptionally(ex -> null);
            CompletableFuture<List<BusinessSummaryDto>> broadPhoton = CompletableFuture.supplyAsync(
                    () -> fetchPhotonPoisInRadius(
                            location.getLatitude(), location.getLongitude(), location.getRadiusKm(),
                            "a", List.of("amenity", "shop")),
                    executor)
                    .orTimeout(3, TimeUnit.SECONDS)
                    .exceptionally(ex -> List.of());

            CompletableFuture.allOf(broadOverpass, broadPhoton).join();
            NearbyBusinessResponse broadResp = broadOverpass.join();
            mergedOffline = mergeOfflineBusinesses(
                    broadResp != null ? broadResp.getBusinesses() : List.of(),
                    broadPhoton.join(),
                    location.getRadiusKm());
        }

        List<UnifiedResearchResultDto> onlineCompetitors = new ArrayList<>();
        Set<String> seenOnline = new LinkedHashSet<>();
        if (itunesRes != null && itunesRes.items() != null) {
            List<UnifiedResearchResultDto> sortedApps = itunesRes.items().stream()
                    .sorted(Comparator
                            .comparingInt((UnifiedResearchResultDto it) -> {
                                Object rc = it.getSourceMetadata() != null ? it.getSourceMetadata().get("ratingCount") : null;
                                return rc instanceof Number n ? n.intValue() : 0;
                            })
                            .reversed()
                            .thenComparing(it -> it.getScore() != null ? it.getScore() : 0.0, Comparator.reverseOrder()))
                    .toList();
            for (UnifiedResearchResultDto item : sortedApps) {
                if (item.getTitle() != null && seenOnline.add(item.getTitle().toLowerCase(Locale.ROOT))) {
                    onlineCompetitors.add(item);
                }
            }
        }
        if (wikiRes != null && wikiRes.items() != null) {
            for (UnifiedResearchResultDto item : wikiRes.items()) {
                if (item.getTitle() != null && seenOnline.add(item.getTitle().toLowerCase(Locale.ROOT))) {
                    onlineCompetitors.add(item);
                }
            }
        }

        List<UnifiedResearchResultDto> marketNews = (newsRes != null && newsRes.items() != null)
                ? newsRes.items()
                : List.of();

        Set<String> sourcesUsed = new LinkedHashSet<>();
        List<ProviderExecutionStatusDto> sourceStatuses = new ArrayList<>();

        int overpassCount = (overpassResp != null && overpassResp.getBusinesses() != null)
                ? overpassResp.getBusinesses().size() : 0;
        if (overpassResp != null) {
            sourcesUsed.add(overpassResp.isCached() ? "OSM_CACHE" : "OSM_OVERPASS");
            sourceStatuses.add(new ProviderExecutionStatusDto(
                    "OPENSTREETMAP", "SUCCESS", overpassCount,
                    overpassResp.isCached() ? "Served from local cache" : "Live OpenStreetMap query"));
        } else {
            sourceStatuses.add(new ProviderExecutionStatusDto(
                    "OPENSTREETMAP", "PARTIAL_OR_BUSY", 0, "Overpass busy; supplemented with Photon OSM"));
        }

        if (!photonPois.isEmpty()) {
            sourcesUsed.add("PHOTON_OSM");
        }
        sourceStatuses.add(new ProviderExecutionStatusDto(
                "PHOTON_OSM", photonPois.isEmpty() ? "NO_MATCHES" : "SUCCESS",
                photonPois.size(), "Live 2km OSM POI search"));

        if (itunesRes != null) {
            if (itunesRes.isSuccess()) sourcesUsed.add("ITUNES_APPS");
            sourceStatuses.add(itunesRes.status());
        }
        if (newsRes != null) {
            if (newsRes.isSuccess()) sourcesUsed.add("INDIA_NEWS");
            sourceStatuses.add(newsRes.status());
        }
        if (wikiRes != null) {
            if (wikiRes.isSuccess()) sourcesUsed.add("WIKIPEDIA");
            sourceStatuses.add(wikiRes.status());
        }

        long elapsedMs = System.currentTimeMillis() - t0;

        LiveCompetitorSearchResponse response = new LiveCompetitorSearchResponse();
        response.setIdeaName(firstNonBlank(ideaName, category));
        response.setIdeaCategory(category);
        response.setMappedOsmCategory(mappedOsmCategory != null ? mappedOsmCategory : "ALL");
        response.setRadiusKm(location.getRadiusKm());
        response.setResponseTimeMs(elapsedMs);
        response.setLocation(location);
        response.setOfflineCompetitors(mergedOffline);
        response.setOnlineCompetitors(onlineCompetitors);
        response.setMarketNews(marketNews);
        response.setOfflineCount(mergedOffline.size());
        response.setOnlineCount(onlineCompetitors.size());
        response.setTotalCompetitors(mergedOffline.size() + onlineCompetitors.size());
        response.setBroadenedToAllCategories(broadened);
        response.setDataSourcesUsed(new ArrayList<>(sourcesUsed));
        response.setSourceStatuses(sourceStatuses);
        response.setRetrievedAt(LocalDateTime.now());
        response.setCoverageNote(
                "100% real-time free public sources (OpenStreetMap Overpass/Photon for "
                + location.getRadiusKm() + " km offline area, Apple App Store India & Wikipedia for online competitors, "
                + "and Google News India RSS for live market coverage). Unlisted informal shops or OSM ratings are omitted rather than estimated.");
        return response;
    }

    @SuppressWarnings("unchecked")
    private List<BusinessSummaryDto> fetchPhotonPoisInRadius(double lat, double lon, int radiusKm,
                                                             String keyword, List<String> osmTags) {
        if (keyword == null || keyword.isBlank()) {
            return List.of();
        }
        double latDelta = radiusKm / 111.0;
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(lat)));
        double lonDelta = radiusKm / (111.0 * cosLat);
        String bbox = String.format(Locale.ROOT, "%.5f,%.5f,%.5f,%.5f",
                lon - lonDelta, lat - latDelta, lon + lonDelta, lat + latDelta);

        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString(PHOTON_URL)
                .queryParam("q", keyword)
                .queryParam("bbox", bbox)
                .queryParam("limit", 20);
        if (osmTags != null) {
            for (String tag : osmTags) {
                builder.queryParam("osm_tag", tag);
            }
        }
        URI uri = builder.build().encode().toUri();

        try {
            Map<String, Object> body = fastRestClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            if (body == null || !(body.get("features") instanceof List<?> features)) {
                return List.of();
            }

            List<BusinessSummaryDto> results = new ArrayList<>();
            LocalDateTime now = LocalDateTime.now();

            for (Object fObj : features) {
                if (!(fObj instanceof Map<?, ?> feature)) continue;
                Map<String, Object> props = asMap(feature.get("properties"));
                Map<String, Object> geom = asMap(feature.get("geometry"));
                if (!(geom.get("coordinates") instanceof List<?> coords) || coords.size() < 2) continue;

                double featLon = ((Number) coords.get(0)).doubleValue();
                double featLat = ((Number) coords.get(1)).doubleValue();
                double dist = haversineKm(lat, lon, featLat, featLon);
                if (dist > radiusKm) continue;

                String name = str(props.get("name"));
                String osmKey = str(props.get("osm_key"));
                String osmVal = str(props.get("osm_value"));
                if (name == null || osmKey == null) continue;
                if (!Set.of("amenity", "shop", "leisure", "healthcare", "tourism", "office", "craft")
                        .contains(osmKey.toLowerCase(Locale.ROOT))) {
                    continue;
                }

                String osmType = normalizePhotonOsmType(str(props.get("osm_type")));
                Object osmIdObj = props.get("osm_id");
                String recordId = (osmType != null && osmIdObj != null) ? osmType + "/" + osmIdObj : null;

                BusinessSummaryDto dto = new BusinessSummaryDto();
                dto.setName(name);
                dto.setCategoryCode(mapPhotonTagToCategoryCode(osmKey, osmVal));
                dto.setCategoryName(formatOsmLabel(osmKey, osmVal));
                dto.setBusinessType(osmVal != null ? osmVal : osmKey);
                dto.setLocality(str(props.get("locality")));
                dto.setCity(str(props.get("city")));
                dto.setDistrict(str(props.get("district")));
                dto.setState(str(props.get("state")));
                dto.setPinCode(str(props.get("postcode")));
                dto.setAddress(buildPhotonAddress(props));
                dto.setLatitude(featLat);
                dto.setLongitude(featLon);
                dto.setDistanceKm(Math.round(dist * 100.0) / 100.0);
                dto.setSourceName("PHOTON_OSM");
                dto.setSourceRecordId(recordId);
                dto.setSourceUrl(recordId != null ? "https://www.openstreetmap.org/" + recordId : null);
                dto.setAttribution(OSM_ATTRIBUTION);
                dto.setRetrievedAt(now);
                dto.setMissingFieldsNote("Not provided by OSM Photon: phone, website, ratings_reviews");
                results.add(dto);
            }
            results.sort(Comparator.comparing(BusinessSummaryDto::getDistanceKm));
            return results;
        } catch (Exception ex) {
            log.debug("Photon POI search skipped: {}", ex.getMessage());
            return List.of();
        }
    }

    private List<BusinessSummaryDto> mergeOfflineBusinesses(List<BusinessSummaryDto> primary,
                                                            List<BusinessSummaryDto> secondary,
                                                            int radiusKm) {
        Map<String, BusinessSummaryDto> merged = new LinkedHashMap<>();
        for (BusinessSummaryDto b : primary) {
            if (b != null && b.getName() != null && (b.getDistanceKm() == null || b.getDistanceKm() <= radiusKm)) {
                merged.putIfAbsent(dedupeKey(b), b);
            }
        }
        for (BusinessSummaryDto b : secondary) {
            if (b != null && b.getName() != null && (b.getDistanceKm() == null || b.getDistanceKm() <= radiusKm)) {
                merged.putIfAbsent(dedupeKey(b), b);
            }
        }
        return merged.values().stream()
                .sorted(Comparator.comparing(b -> b.getDistanceKm() != null ? b.getDistanceKm() : Double.MAX_VALUE))
                .toList();
    }

    private String dedupeKey(BusinessSummaryDto b) {
        String normName = b.getName().trim().toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
        String bucket = (b.getLatitude() != null && b.getLongitude() != null)
                ? String.format(Locale.ROOT, "%.3f,%.3f", b.getLatitude(), b.getLongitude())
                : "";
        return normName + "|" + bucket;
    }

    private LocationRequest buildLocationRequest(LiveCompetitorSearchRequest req, int radiusKm) {
        LocationRequest loc = new LocationRequest();
        loc.setRadiusKm(radiusKm);
        if (req.getLatitude() != null && req.getLongitude() != null) {
            loc.setLatitude(req.getLatitude());
            loc.setLongitude(req.getLongitude());
            return loc;
        }
        loc.setPinCode(clean(req.getPinCode()));
        loc.setLocality(clean(req.getLocality()));
        loc.setCity(clean(req.getCity()));
        loc.setState(clean(req.getState()));
        loc.setCountry(firstNonBlank(clean(req.getCountry()), "India"));
        return loc;
    }

    public String mapToOsmCategoryCode(String ideaName, String category, String description) {
        String text = String.join(" ",
                ideaName != null ? ideaName : "",
                category != null ? category : "",
                description != null ? description : "").toLowerCase(Locale.ROOT);

        if (containsAny(text, "fitness", "gym", "workout", "yoga", "pilates", "sports", "crossfit")) {
            return "FITNESS_SPORTS";
        }
        if (containsAny(text, "pharmacy", "chemist", "medicine", "medical store", "diagnostic", "pathology", "lab")) {
            return "PHARMACY_LAB";
        }
        if (containsAny(text, "health", "healthtech", "clinic", "hospital", "doctor", "dental", "telemedicine")) {
            return "HOSPITAL_CLINIC";
        }
        if (containsAny(text, "grocery", "kirana", "supermarket", "vegetable", "mart", "dairy", "quick commerce")) {
            return "GROCERY_SUPERMARKET";
        }
        if (containsAny(text, "food", "restaurant", "cafe", "coffee", "bakery", "tiffin", "cloud kitchen", "catering", "biryani", "pizza")) {
            return "RESTAURANT_CAFE";
        }
        if (containsAny(text, "salon", "beauty", "spa", "parlour", "grooming", "makeup", "barber")) {
            return "SALON_BEAUTY";
        }
        if (containsAny(text, "edtech", "school", "college", "tutor", "coaching", "tuition", "academy", "learning", "course")) {
            return "SCHOOL_COLLEGE";
        }
        if (containsAny(text, "fintech", "finance", "bank", "loan", "upi", "payment", "wealth", "invest", "insurance", "tax")) {
            return "BANK_ATM";
        }
        if (containsAny(text, "electronics", "mobile", "laptop", "computer", "hardware", "repair", "gadget", "appliance")) {
            return "ELECTRONICS_IT";
        }
        if (containsAny(text, "ev ", "electric vehicle", "charging", "auto", "car", "bike", "garage", "mechanic", "fuel", "mobility")) {
            return "AUTOMOTIVE_EV";
        }
        if (containsAny(text, "coworking", "saas", "software", "ai ", "tech", "it ", "startup", "agency", "cloud")) {
            return "COWORKING_TECH";
        }
        if (containsAny(text, "real estate", "property", "housing", "furniture", "interior", "home service", "decor")) {
            return "REAL_ESTATE_HOME";
        }
        if (containsAny(text, "logistics", "courier", "shipping", "parcel", "travel", "tourism", "cab", "transport")) {
            return "LOGISTICS_TRAVEL";
        }
        if (containsAny(text, "hotel", "hostel", "pg ", "paying guest", "stay", "resort", "hospitality")) {
            return "HOTEL_ACCOMMODATION";
        }
        if (containsAny(text, "pet", "vet", "veterinary", "dog", "cat")) {
            return "PET_VET";
        }
        if (containsAny(text, "cinema", "gaming", "esports", "event", "music", "entertainment", "media", "studio")) {
            return "ENTERTAINMENT_MEDIA";
        }
        if (containsAny(text, "cloth", "fashion", "apparel", "boutique", "footwear", "shoes", "retail", "e-commerce", "ecommerce", "jewelry")) {
            return "CLOTHING_RETAIL";
        }
        return null;
    }

    private String resolvePhotonKeyword(String mappedCode, String category, String ideaName) {
        if (mappedCode == null) {
            return firstNonBlank(category, ideaName, "shop");
        }
        return switch (mappedCode) {
            case "RESTAURANT_CAFE" -> "cafe";
            case "GROCERY_SUPERMARKET" -> "supermarket";
            case "CLOTHING_RETAIL" -> "fashion";
            case "HOSPITAL_CLINIC" -> "clinic";
            case "PHARMACY_LAB" -> "pharmacy";
            case "SCHOOL_COLLEGE" -> "school";
            case "BANK_ATM" -> "bank";
            case "SALON_BEAUTY" -> "salon";
            case "HOTEL_ACCOMMODATION" -> "hotel";
            case "FITNESS_SPORTS" -> "gym";
            case "ELECTRONICS_IT" -> "electronics";
            case "AUTOMOTIVE_EV" -> "auto";
            case "COWORKING_TECH" -> "tech";
            case "REAL_ESTATE_HOME" -> "furniture";
            case "LOGISTICS_TRAVEL" -> "travel";
            case "PET_VET" -> "pet";
            case "ENTERTAINMENT_MEDIA" -> "cinema";
            default -> firstNonBlank(category, "office");
        };
    }

    private String buildConciseSearchQuery(String ideaName, String category) {
        if (ideaName != null && !ideaName.isBlank()) {
            String[] words = ideaName.trim().split("\\s+");
            if (words.length <= 4) {
                return ideaName.trim();
            }
            return String.join(" ", words[0], words[1], words[2], words[3]);
        }
        return category != null ? category.trim() : "startup";
    }

    private String mapPhotonTagToCategoryCode(String key, String val) {
        String v = val != null ? val.toLowerCase(Locale.ROOT) : "";
        if (Set.of("restaurant", "cafe", "fast_food", "bakery", "ice_cream", "food_court").contains(v)) {
            return "RESTAURANT_CAFE";
        }
        if (Set.of("supermarket", "convenience", "greengrocer", "grocery", "general", "department_store").contains(v)) {
            return "GROCERY_SUPERMARKET";
        }
        if (Set.of("pharmacy", "chemist", "laboratory").contains(v)) return "PHARMACY_LAB";
        if (Set.of("hospital", "clinic", "doctors", "dentist").contains(v) || "healthcare".equals(key)) return "HOSPITAL_CLINIC";
        if (Set.of("school", "college", "university", "kindergarten", "coaching", "training").contains(v)) return "SCHOOL_COLLEGE";
        if (Set.of("bank", "atm").contains(v)) return "BANK_ATM";
        if (Set.of("hairdresser", "beauty", "massage", "cosmetics").contains(v)) return "SALON_BEAUTY";
        if (Set.of("hotel", "guest_house", "hostel", "motel", "resort").contains(v)) return "HOTEL_ACCOMMODATION";
        if (Set.of("fitness_centre", "sports_centre", "yoga", "sports", "swimming_pool").contains(v)) return "FITNESS_SPORTS";
        if (Set.of("electronics", "mobile_phone", "computer", "appliance", "repair").contains(v)) return "ELECTRONICS_IT";
        if (Set.of("fuel", "charging_station", "car_wash", "car", "car_repair", "motorcycle").contains(v)) return "AUTOMOTIVE_EV";
        if (Set.of("clothes", "fashion", "shoes", "mall", "books", "boutique", "jewelry").contains(v)) return "CLOTHING_RETAIL";
        return "OFFICE_OTHER";
    }

    private String formatOsmLabel(String key, String val) {
        if (val == null || val.isBlank()) {
            return key != null ? capitalize(key) : "Local Business";
        }
        return capitalize(val.replace('_', ' '));
    }

    private String capitalize(String s) {
        if (s == null || s.isEmpty()) return s;
        return Character.toUpperCase(s.charAt(0)) + s.substring(1);
    }

    private String normalizePhotonOsmType(String shortType) {
        if ("N".equalsIgnoreCase(shortType)) return "node";
        if ("W".equalsIgnoreCase(shortType)) return "way";
        if ("R".equalsIgnoreCase(shortType)) return "relation";
        return null;
    }

    private String buildPhotonAddress(Map<String, Object> props) {
        List<String> parts = new ArrayList<>();
        for (String k : List.of("street", "locality", "city", "district", "state", "postcode")) {
            String v = str(props.get(k));
            if (v != null && !parts.contains(v)) parts.add(v);
        }
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private boolean containsAny(String haystack, String... needles) {
        for (String n : needles) {
            if (haystack.contains(n)) return true;
        }
        return false;
    }

    private double haversineKm(double lat1, double lon1, double lat2, double lon2) {
        final double r = 6371.0;
        double dLat = Math.toRadians(lat2 - lat1);
        double dLon = Math.toRadians(lon2 - lon1);
        double a = Math.sin(dLat / 2) * Math.sin(dLat / 2)
                + Math.cos(Math.toRadians(lat1)) * Math.cos(Math.toRadians(lat2))
                * Math.sin(dLon / 2) * Math.sin(dLon / 2);
        return r * 2 * Math.atan2(Math.sqrt(a), Math.sqrt(1 - a));
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        return (obj instanceof Map<?, ?> map) ? (Map<String, Object>) map : Map.of();
    }

    private String str(Object val) {
        return val == null ? null : clean(String.valueOf(val));
    }

    private String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
