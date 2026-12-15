package com.mycompany.marketresearch.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mycompany.marketresearch.dto.BusinessCategoryDto;
import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.NearbyBusinessResponse;
import com.mycompany.marketresearch.entity.Business;
import com.mycompany.marketresearch.entity.BusinessCategory;
import com.mycompany.marketresearch.entity.BusinessQueryCache;
import com.mycompany.marketresearch.entity.BusinessSource;
import com.mycompany.marketresearch.exception.InvalidLocationException;
import com.mycompany.marketresearch.exception.ResourceNotFoundException;
import com.mycompany.marketresearch.repository.BusinessCategoryRepository;
import com.mycompany.marketresearch.repository.BusinessQueryCacheRepository;
import com.mycompany.marketresearch.repository.BusinessRepository;
import com.mycompany.marketresearch.repository.BusinessSourceRepository;

import jakarta.annotation.PostConstruct;

@Service
public class BusinessDiscoveryService {

    private static final String SOURCE_OSM_OVERPASS = "OSM_OVERPASS";
    private static final String OSM_ATTRIBUTION = "© OpenStreetMap contributors (https://www.openstreetmap.org/copyright)";

    private static final List<BusinessCategory> DEFAULT_CATEGORIES = List.of(
        new BusinessCategory("RESTAURANT_CAFE", "Restaurants & Cafes", "FOOD",
                "\"amenity\"~\"^(restaurant|cafe|fast_food|bakery|ice_cream)$\""),
        new BusinessCategory("GROCERY_SUPERMARKET", "Grocery Stores & Supermarkets", "RETAIL",
                "\"shop\"~\"^(supermarket|convenience|greengrocer|grocery|general)$\""),
        new BusinessCategory("CLOTHING_RETAIL", "Clothing & Retail Shops", "RETAIL",
                "\"shop\"~\"^(clothes|fashion|shoes|department_store|mall|electronics|books|boutique)$\""),
        new BusinessCategory("HOSPITAL_CLINIC", "Hospitals & Clinics", "HEALTHCARE",
                "\"amenity\"~\"^(hospital|clinic|doctors|dentist|pharmacy)$\""),
        new BusinessCategory("SCHOOL_COLLEGE", "Schools & Colleges", "EDUCATION",
                "\"amenity\"~\"^(school|college|university|kindergarten|training)$\""),
        new BusinessCategory("BANK_ATM", "Banks & ATMs", "FINANCE",
                "\"amenity\"~\"^(bank|atm)$\""),
        new BusinessCategory("SALON_BEAUTY", "Salons & Beauty Services", "LIFESTYLE",
                "\"shop\"~\"^(hairdresser|beauty|massage)$\""),
        new BusinessCategory("HOTEL_ACCOMMODATION", "Hotels & Accommodation", "HOSPITALITY",
                "\"tourism\"~\"^(hotel|guest_house|hostel|motel|resort)$\""),
        new BusinessCategory("OFFICE_OTHER", "Offices & Other Businesses", "PROFESSIONAL",
                "\"office\"~\".*\"")
    );

    private final GeocodingService geocodingService;
    private final OverpassBusinessClient overpassClient;
    private final BusinessCategoryRepository categoryRepository;
    private final BusinessRepository businessRepository;
    private final BusinessSourceRepository sourceRepository;
    private final BusinessQueryCacheRepository queryCacheRepository;
    private final java.util.concurrent.ConcurrentHashMap<String, CachedComparison> comparisonCache =
            new java.util.concurrent.ConcurrentHashMap<>();

    private record CachedComparison(Map<String, Object> data, long expiresAtMs) {}

    public BusinessDiscoveryService(GeocodingService geocodingService,
                                    OverpassBusinessClient overpassClient,
                                    BusinessCategoryRepository categoryRepository,
                                    BusinessRepository businessRepository,
                                    BusinessSourceRepository sourceRepository,
                                    BusinessQueryCacheRepository queryCacheRepository) {
        this.geocodingService = geocodingService;
        this.overpassClient = overpassClient;
        this.categoryRepository = categoryRepository;
        this.businessRepository = businessRepository;
        this.sourceRepository = sourceRepository;
        this.queryCacheRepository = queryCacheRepository;
    }

    @PostConstruct
    public void ensureCategoriesSeeded() {
        for (BusinessCategory def : DEFAULT_CATEGORIES) {
            if (categoryRepository.findByCode(def.getCode()).isEmpty()) {
                categoryRepository.save(new BusinessCategory(
                        def.getCode(), def.getName(), def.getParentGroup(), def.getOsmFilter()));
            }
        }
    }

    public List<BusinessCategoryDto> listCategories() {
        ensureCategoriesSeeded();
        return categoryRepository.findAll().stream()
                .map(c -> new BusinessCategoryDto(c.getCode(), c.getName(), c.getParentGroup()))
                .toList();
    }

    public List<BusinessSummaryDto> listSavedBusinesses(String query, String categoryCode) {
        String q = query != null ? query.trim().toLowerCase(Locale.ROOT) : "";
        String cat = cleanUpper(categoryCode);
        return businessRepository.findAll().stream()
                .filter(b -> q.isEmpty()
                        || (b.getName() != null && b.getName().toLowerCase(Locale.ROOT).contains(q))
                        || (b.getCity() != null && b.getCity().toLowerCase(Locale.ROOT).contains(q))
                        || (b.getCategory() != null && b.getCategory().getName().toLowerCase(Locale.ROOT).contains(q)))
                .filter(b -> cat == null || (b.getCategory() != null && cat.equalsIgnoreCase(b.getCategory().getCode())))
                .sorted(Comparator.comparing(Business::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(100)
                .map(b -> {
                    BusinessSource src = sourceRepository.findByBusinessId(b.getId()).stream().findFirst().orElse(null);
                    return toSummaryDto(b, src, null);
                })
                .toList();
    }

    public Map<String, Object> compareCities(List<String> cities, String categoryCode, int radiusKm) {
        List<String> targets = (cities == null || cities.isEmpty())
                ? List.of("Indore", "Bhopal", "Ujjain", "Ratlam")
                : cities.stream().filter(c -> c != null && !c.isBlank()).map(String::trim).limit(5).toList();

        String cacheKey = String.join(",", targets).toLowerCase(Locale.ROOT)
                + "|" + (cleanUpper(categoryCode) != null ? cleanUpper(categoryCode) : "ALL")
                + "|" + radiusKm;
        CachedComparison cached = comparisonCache.get(cacheKey);
        if (cached != null && System.currentTimeMillis() < cached.expiresAtMs()) {
            return cached.data();
        }

        List<Map<String, Object>> cityReports = new ArrayList<>();
        for (String city : targets) {
            Map<String, Object> row = new java.util.LinkedHashMap<>();
            row.put("city", city);
            try {
                LocationRequest loc = new LocationRequest();
                loc.setCity(city);
                loc.setCountry("India");
                loc.setRadiusKm(radiusKm);

                NearbyBusinessResponse resp = discoverNearbyBusinesses(loc, categoryCode, 0, 50);
                List<BusinessSummaryDto> list = resp.getBusinesses() != null ? resp.getBusinesses() : List.of();
                Map<String, Long> dist = list.stream()
                        .collect(java.util.stream.Collectors.groupingBy(
                                b -> b.getCategoryName() != null ? b.getCategoryName() : "Other",
                                java.util.stream.Collectors.counting()));

                row.put("status", "OK");
                row.put("state", resp.getLocation() != null ? resp.getLocation().getState() : "India");
                row.put("latitude", resp.getLocation() != null ? resp.getLocation().getLatitude() : null);
                row.put("longitude", resp.getLocation() != null ? resp.getLocation().getLongitude() : null);
                row.put("discoveredBusinessCount", resp.getTotalResults());
                row.put("withWebsiteCount", list.stream().filter(b -> b.getWebsite() != null).count());
                row.put("withPhoneCount", list.stream().filter(b -> b.getPhone() != null).count());
                row.put("categoryDistribution", dist);
                row.put("topCompetitors", list.stream().limit(5).toList());
                row.put("retrievedAt", LocalDateTime.now().toString());
            } catch (Exception ex) {
                row.put("status", "UNAVAILABLE");
                row.put("message", ex.getMessage());
                row.put("discoveredBusinessCount", 0);
                row.put("categoryDistribution", Map.of());
                row.put("topCompetitors", List.of());
            }
            cityReports.add(row);
        }

        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("cities", cityReports);
        result.put("categoryFilter", cleanUpper(categoryCode) != null ? cleanUpper(categoryCode) : "ALL");
        result.put("radiusKm", radiusKm);
        result.put("retrievedAt", LocalDateTime.now().toString());
        result.put("coverageCaveat", "Counts reflect OpenStreetMap listings within the selected radius. Fewer listed businesses do NOT automatically prove lower real-world competition or higher demand.");
        result.put("attribution", OSM_ATTRIBUTION);
        comparisonCache.put(cacheKey, new CachedComparison(result, System.currentTimeMillis() + 15 * 60_000L));
        return result;
    }

    @Transactional
    public NearbyBusinessResponse discoverNearbyBusinesses(LocationRequest locationReq,
                                                         String categoryCode,
                                                         int page,
                                                         int size) {
        ensureCategoriesSeeded();
        LocationResponse location = geocodingService.resolveLocation(locationReq);
        if (!location.isActiveMarketCoverage()) {
            throw new InvalidLocationException(
                    "Active FirstCheck business discovery currently covers India only.");
        }

        String normalizedCategory = cleanUpper(categoryCode);
        BusinessCategory requestedCategory = null;
        if (normalizedCategory != null) {
            requestedCategory = categoryRepository.findByCode(normalizedCategory)
                    .orElseThrow(() -> new InvalidLocationException("Unknown category code: " + categoryCode));
        }

        int safePage = Math.max(page, 0);
        int safeSize = Math.min(Math.max(size, 1), 100);
        int radiusKm = location.getRadiusKm();

        String queryKey = String.format(Locale.ROOT, "osm:%.3f,%.3f:%dkm:%s",
                location.getLatitude(), location.getLongitude(), radiusKm,
                normalizedCategory != null ? normalizedCategory : "ALL");

        double latDelta = radiusKm / 111.0;
        double cosLat = Math.max(0.1, Math.cos(Math.toRadians(location.getLatitude())));
        double lonDelta = radiusKm / (111.0 * cosLat);

        BusinessQueryCache existingCache = queryCacheRepository.findByQueryKey(queryKey).orElse(null);
        boolean servedFromCache = existingCache != null
                && existingCache.getCachedAt().isAfter(LocalDateTime.now().minusHours(24));

        if (!servedFromCache) {
            List<String> tagFilters = (requestedCategory != null)
                    ? List.of(requestedCategory.getOsmFilter())
                    : categoryRepository.findAll().stream().map(BusinessCategory::getOsmFilter).toList();

            try {
                OverpassBusinessClient.FetchResult fetchResult = overpassClient.fetchNearbyBusinesses(
                        location.getLatitude(), location.getLongitude(), radiusKm * 1000, tagFilters);

                BusinessCategory forcedForElements = "OSM_OVERPASS".equals(fetchResult.sourceName()) ? requestedCategory : null;
                int savedCount = persistElements(fetchResult.elements(), location, forcedForElements, fetchResult.sourceName());
                BusinessQueryCache cacheEntry = existingCache != null ? existingCache : new BusinessQueryCache();
                cacheEntry.setQueryKey(queryKey);
                cacheEntry.setResultCount(savedCount);
                cacheEntry.setCachedAt(LocalDateTime.now());
                queryCacheRepository.save(cacheEntry);
            } catch (RuntimeException ex) {
                List<Business> cachedCandidates = businessRepository.findInBoundingBox(
                        location.getLatitude() - latDelta,
                        location.getLatitude() + latDelta,
                        location.getLongitude() - lonDelta,
                        location.getLongitude() + lonDelta,
                        normalizedCategory);
                if (cachedCandidates.isEmpty()) {
                    throw ex;
                }
                servedFromCache = true;
            }
        }

        List<Business> candidates = businessRepository.findInBoundingBox(
                location.getLatitude() - latDelta,
                location.getLatitude() + latDelta,
                location.getLongitude() - lonDelta,
                location.getLongitude() + lonDelta,
                normalizedCategory);

        List<BusinessSummaryDto> filtered = new ArrayList<>();
        for (Business biz : candidates) {
            double dist = haversineKm(location.getLatitude(), location.getLongitude(),
                    biz.getLatitude(), biz.getLongitude());
            if (dist <= radiusKm) {
                BusinessSource src = sourceRepository.findByBusinessId(biz.getId()).stream()
                        .findFirst().orElse(null);
                filtered.add(toSummaryDto(biz, src, Math.round(dist * 100.0) / 100.0));
            }
        }

        filtered.sort(Comparator.comparing(BusinessSummaryDto::getDistanceKm));

        int total = filtered.size();
        int fromIdx = Math.min(safePage * safeSize, total);
        int toIdx = Math.min(fromIdx + safeSize, total);
        int totalPages = total == 0 ? 0 : (int) Math.ceil((double) total / safeSize);

        NearbyBusinessResponse response = new NearbyBusinessResponse();
        response.setLocation(location);
        response.setCategoryFilter(normalizedCategory != null ? normalizedCategory : "ALL");
        response.setPage(safePage);
        response.setSize(safeSize);
        response.setTotalResults(total);
        response.setTotalPages(totalPages);
        response.setCached(servedFromCache);
        response.setAttribution(OSM_ATTRIBUTION);
        response.setDataCoverageNote(
                "Data is sourced from OpenStreetMap via Overpass API (capped at 100 elements per query). "
                + "OSM does not provide customer ratings, reviews, revenue, or complete coverage of unlisted informal shops.");
        response.setBusinesses(filtered.subList(fromIdx, toIdx));
        return response;
    }

    public BusinessSummaryDto getBusinessById(Long id) {
        Business biz = businessRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + id));
        BusinessSource src = sourceRepository.findByBusinessId(biz.getId()).stream().findFirst().orElse(null);
        return toSummaryDto(biz, src, null);
    }

    private int persistElements(List<Map<String, Object>> elements,
                                LocationResponse resolvedLoc,
                                BusinessCategory forcedCategory,
                                String sourceName) {
        List<BusinessCategory> allCategories = categoryRepository.findAll();
        int processed = 0;

        for (Map<String, Object> el : elements) {
            String osmType = str(el.get("type"));
            Object osmIdObj = el.get("id");
            if (osmType == null || osmIdObj == null) continue;

            Double lat = extractCoord(el, "lat");
            Double lon = extractCoord(el, "lon");
            if (lat == null || lon == null) continue;

            Map<String, Object> tags = asMap(el.get("tags"));
            String name = firstNonBlank(str(tags.get("name")), str(tags.get("name:en")));
            if (name == null) continue;

            BusinessCategory category = forcedCategory != null ? forcedCategory : classifyCategory(tags, allCategories);
            if (category == null) continue;

            String sourceRecordId = osmType + "/" + osmIdObj;
            BusinessSource existingSource = sourceRepository
                    .findBySourceNameAndSourceRecordId(sourceName, sourceRecordId)
                    .orElse(null);

            Business biz = (existingSource != null) ? existingSource.getBusiness() : new Business();

            biz.setName(name);
            biz.setCategory(category);
            biz.setBusinessType(extractBusinessType(tags));
            biz.setBrand(firstNonBlank(str(tags.get("brand")), str(tags.get("operator"))));
            biz.setSizeIndicator(determineSizeIndicator(tags));
            biz.setLatitude(lat);
            biz.setLongitude(lon);
            biz.setLocality(firstNonBlank(str(tags.get("addr:suburb")), str(tags.get("addr:neighbourhood")), resolvedLoc.getLocality()));
            biz.setCity(firstNonBlank(str(tags.get("addr:city")), resolvedLoc.getCity()));
            biz.setDistrict(firstNonBlank(str(tags.get("addr:district")), resolvedLoc.getDistrict()));
            biz.setState(firstNonBlank(str(tags.get("addr:state")), resolvedLoc.getState()));
            biz.setPinCode(firstNonBlank(str(tags.get("addr:postcode")), resolvedLoc.getPinCode()));
            biz.setAddress(buildAddress(tags, biz.getLocality(), biz.getCity(), biz.getState(), biz.getPinCode()));
            biz.setPhone(firstNonBlank(str(tags.get("phone")), str(tags.get("contact:phone"))));
            biz.setWebsite(firstNonBlank(str(tags.get("website")), str(tags.get("contact:website"))));
            biz.setEmail(firstNonBlank(str(tags.get("email")), str(tags.get("contact:email"))));
            biz.setOpeningHours(str(tags.get("opening_hours")));
            biz.setMissingFieldsNote(buildMissingNote(biz));
            biz.setUpdatedAt(LocalDateTime.now());

            Business savedBiz = businessRepository.save(biz);

            BusinessSource src = (existingSource != null) ? existingSource : new BusinessSource();
            src.setBusiness(savedBiz);
            src.setSourceName(sourceName);
            src.setSourceRecordId(sourceRecordId);
            src.setSourceUrl("https://www.openstreetmap.org/" + sourceRecordId);
            src.setAttribution(OSM_ATTRIBUTION);
            src.setRetrievedAt(LocalDateTime.now());
            sourceRepository.save(src);

            processed++;
        }
        return processed;
    }

    private BusinessCategory classifyCategory(Map<String, Object> tags, List<BusinessCategory> categories) {
        String amenity = lower(str(tags.get("amenity")));
        String shop = lower(str(tags.get("shop")));
        String tourism = lower(str(tags.get("tourism")));
        String office = lower(str(tags.get("office")));

        String code = "OFFICE_OTHER";
        if (SetContains(amenity, "restaurant", "cafe", "fast_food", "bakery", "ice_cream")) {
            code = "RESTAURANT_CAFE";
        } else if (SetContains(shop, "supermarket", "convenience", "greengrocer", "grocery", "general")) {
            code = "GROCERY_SUPERMARKET";
        } else if (SetContains(shop, "clothes", "fashion", "shoes", "department_store", "mall", "electronics", "books", "boutique")) {
            code = "CLOTHING_RETAIL";
        } else if (SetContains(amenity, "hospital", "clinic", "doctors", "dentist", "pharmacy")) {
            code = "HOSPITAL_CLINIC";
        } else if (SetContains(amenity, "school", "college", "university", "kindergarten", "training")) {
            code = "SCHOOL_COLLEGE";
        } else if (SetContains(amenity, "bank", "atm")) {
            code = "BANK_ATM";
        } else if (SetContains(shop, "hairdresser", "beauty", "massage")) {
            code = "SALON_BEAUTY";
        } else if (SetContains(tourism, "hotel", "guest_house", "hostel", "motel", "resort")) {
            code = "HOTEL_ACCOMMODATION";
        } else if (office != null) {
            code = "OFFICE_OTHER";
        }

        String finalCode = code;
        return categories.stream().filter(c -> c.getCode().equals(finalCode)).findFirst().orElse(null);
    }

    private boolean SetContains(String val, String... candidates) {
        if (val == null) return false;
        for (String c : candidates) {
            if (c.equals(val)) return true;
        }
        return false;
    }

    private String determineSizeIndicator(Map<String, Object> tags) {
        String shop = lower(str(tags.get("shop")));
        String amenity = lower(str(tags.get("amenity")));
        if ("mall".equals(shop) || "department_store".equals(shop) || "university".equals(amenity) || "hospital".equals(amenity)) {
            return "LARGE_FACILITY_INDICATOR";
        }
        if (str(tags.get("brand")) != null || str(tags.get("brand:wikidata")) != null) {
            return "BRANDED_CHAIN_INDICATOR";
        }
        return "NOT_SPECIFIED";
    }

    private String extractBusinessType(Map<String, Object> tags) {
        return firstNonBlank(str(tags.get("amenity")), str(tags.get("shop")),
                str(tags.get("tourism")), str(tags.get("office")));
    }

    private String buildAddress(Map<String, Object> tags, String locality, String city, String state, String pin) {
        String full = str(tags.get("addr:full"));
        if (full != null) return full;

        List<String> parts = new ArrayList<>();
        String house = str(tags.get("addr:housenumber"));
        String street = str(tags.get("addr:street"));
        if (house != null && street != null) parts.add(house + " " + street);
        else if (street != null) parts.add(street);
        if (locality != null) parts.add(locality);
        if (city != null) parts.add(city);
        if (state != null) parts.add(state);
        if (pin != null) parts.add(pin);
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private String buildMissingNote(Business biz) {
        List<String> missing = new ArrayList<>();
        if (biz.getPhone() == null) missing.add("phone");
        if (biz.getWebsite() == null) missing.add("website");
        if (biz.getEmail() == null) missing.add("email");
        if (biz.getOpeningHours() == null) missing.add("openingHours");
        missing.add("ratings_reviews");
        missing.add("financials");
        return "Not provided by OSM: " + String.join(", ", missing);
    }

    @SuppressWarnings("unchecked")
    private Double extractCoord(Map<String, Object> el, String key) {
        Object direct = el.get(key);
        if (direct instanceof Number n) return n.doubleValue();
        if (el.get("center") instanceof Map<?, ?> centerMap) {
            Object nested = ((Map<String, Object>) centerMap).get(key);
            if (nested instanceof Number n) return n.doubleValue();
        }
        return null;
    }

    private BusinessSummaryDto toSummaryDto(Business b, BusinessSource s, Double distanceKm) {
        BusinessSummaryDto dto = new BusinessSummaryDto();
        dto.setId(b.getId());
        dto.setName(b.getName());
        if (b.getCategory() != null) {
            dto.setCategoryCode(b.getCategory().getCode());
            dto.setCategoryName(b.getCategory().getName());
        }
        dto.setBusinessType(b.getBusinessType());
        dto.setSizeIndicator(b.getSizeIndicator());
        dto.setAddress(b.getAddress());
        dto.setLocality(b.getLocality());
        dto.setCity(b.getCity());
        dto.setDistrict(b.getDistrict());
        dto.setState(b.getState());
        dto.setPinCode(b.getPinCode());
        dto.setLatitude(b.getLatitude());
        dto.setLongitude(b.getLongitude());
        dto.setDistanceKm(distanceKm);
        dto.setPhone(b.getPhone());
        dto.setWebsite(b.getWebsite());
        dto.setEmail(b.getEmail());
        dto.setOpeningHours(b.getOpeningHours());
        dto.setBrand(b.getBrand());
        dto.setRating(null);
        dto.setReviewCount(null);
        if (s != null) {
            dto.setSourceName(s.getSourceName());
            dto.setSourceRecordId(s.getSourceRecordId());
            dto.setSourceUrl(s.getSourceUrl());
            dto.setAttribution(s.getAttribution());
            dto.setRetrievedAt(s.getRetrievedAt());
        } else {
            dto.setSourceName(SOURCE_OSM_OVERPASS);
            dto.setAttribution(OSM_ATTRIBUTION);
        }
        dto.setMissingFieldsNote(b.getMissingFieldsNote());
        return dto;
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
        if (val == null) return null;
        String s = String.valueOf(val).trim();
        return s.isEmpty() ? null : s;
    }

    private String lower(String s) {
        return s == null ? null : s.toLowerCase(Locale.ROOT);
    }

    private String cleanUpper(String s) {
        if (s == null) return null;
        String t = s.trim();
        return t.isEmpty() ? null : t.toUpperCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }
}
