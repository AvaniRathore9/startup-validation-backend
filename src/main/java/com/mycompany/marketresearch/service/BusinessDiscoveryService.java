package com.mycompany.marketresearch.service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.Collectors;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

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
import jakarta.annotation.PreDestroy;

@Service
public class BusinessDiscoveryService {

    private static final Logger log = LoggerFactory.getLogger(BusinessDiscoveryService.class);
    private static final String SOURCE_OSM_OVERPASS = "OSM_OVERPASS";
    private static final String OSM_ATTRIBUTION = "© OpenStreetMap contributors (https://www.openstreetmap.org/copyright)";

    private static final List<BusinessCategory> DEFAULT_CATEGORIES = List.of(
        new BusinessCategory("RESTAURANT_CAFE", "Restaurants, Cafes & Food", "FOOD",
                "\"amenity\"~\"^(restaurant|cafe|fast_food|bakery|ice_cream|food_court)$\""),
        new BusinessCategory("GROCERY_SUPERMARKET", "Grocery Stores, Kirana & Supermarkets", "RETAIL",
                "\"shop\"~\"^(supermarket|convenience|greengrocer|grocery|general|department_store)$\""),
        new BusinessCategory("CLOTHING_RETAIL", "Clothing, Fashion & Retail Shops", "RETAIL",
                "\"shop\"~\"^(clothes|fashion|shoes|mall|books|boutique|jewelry|gift|bag)$\""),
        new BusinessCategory("HOSPITAL_CLINIC", "Hospitals, Clinics & Healthcare", "HEALTHCARE",
                "\"amenity\"~\"^(hospital|clinic|doctors|dentist)$\";\"healthcare\"~\".*\""),
        new BusinessCategory("PHARMACY_LAB", "Pharmacies & Diagnostic Labs", "HEALTHCARE",
                "\"amenity\"=\"pharmacy\";\"healthcare\"~\"^(laboratory|pharmacy|sample_collection)$\";\"shop\"=\"chemist\""),
        new BusinessCategory("SCHOOL_COLLEGE", "Schools, Colleges & Coaching Centers", "EDUCATION",
                "\"amenity\"~\"^(school|college|university|kindergarten|training|coaching)$\""),
        new BusinessCategory("BANK_ATM", "Banks, ATMs & FinTech Services", "FINANCE",
                "\"amenity\"~\"^(bank|atm)$\";\"office\"~\"^(financial|insurance|accountant|tax_advisor)$\""),
        new BusinessCategory("SALON_BEAUTY", "Salons, Spas & Beauty Services", "LIFESTYLE",
                "\"shop\"~\"^(hairdresser|beauty|massage|cosmetics)$\""),
        new BusinessCategory("HOTEL_ACCOMMODATION", "Hotels, Hostels & Stays", "HOSPITALITY",
                "\"tourism\"~\"^(hotel|guest_house|hostel|motel|resort)$\""),
        new BusinessCategory("FITNESS_SPORTS", "Gyms, Fitness & Sports Centers", "FITNESS",
                "\"leisure\"~\"^(fitness_centre|sports_centre|yoga|swimming_pool)$\";\"shop\"=\"sports\""),
        new BusinessCategory("ELECTRONICS_IT", "Electronics, Mobile & Repair Shops", "TECH_RETAIL",
                "\"shop\"~\"^(electronics|mobile_phone|computer|appliance|repair|telecommunication)$\""),
        new BusinessCategory("AUTOMOTIVE_EV", "Auto Care, EV Charging & Fuel", "MOBILITY",
                "\"amenity\"~\"^(fuel|charging_station|car_wash)$\";\"shop\"~\"^(car|motorcycle|car_repair|tyres|car_parts)$\""),
        new BusinessCategory("COWORKING_TECH", "Coworking, IT & Software Startups", "TECHNOLOGY",
                "\"office\"~\"^(it|coworking|company|startup|consulting)$\";\"amenity\"=\"coworking_space\""),
        new BusinessCategory("REAL_ESTATE_HOME", "Real Estate, Furniture & Home Services", "HOME",
                "\"office\"~\"^(estate_agent|architect)$\";\"shop\"~\"^(furniture|hardware|interior_decoration|paint|kitchen)$\""),
        new BusinessCategory("LOGISTICS_TRAVEL", "Logistics, Couriers & Travel Agencies", "LOGISTICS",
                "\"office\"~\"^(travel_agent|logistics|courier)$\";\"shop\"=\"travel_agency\";\"amenity\"=\"post_office\""),
        new BusinessCategory("PET_VET", "Pet Stores & Veterinary Clinics", "PET_CARE",
                "\"amenity\"=\"veterinary\";\"shop\"=\"pet\""),
        new BusinessCategory("ENTERTAINMENT_MEDIA", "Cinemas, Gaming & Event Venues", "ENTERTAINMENT",
                "\"amenity\"~\"^(cinema|theatre|nightclub|events_venue)$\";\"leisure\"~\"^(amusement_arcade|bowling_alley)$\""),
        new BusinessCategory("OFFICE_OTHER", "Offices & Professional Services", "PROFESSIONAL",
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
    private final java.util.concurrent.ConcurrentHashMap<String, CachedAreaElements> recentAreaCache =
            new java.util.concurrent.ConcurrentHashMap<>();
    private final ExecutorService asyncPersistPool = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "fc-biz-persist");
        t.setDaemon(true);
        return t;
    });

    private record CachedAreaElements(List<ParsedBusinessRecord> records, String sourceName, long expiresAtMs) {}

    @Autowired(required = false)
    private TransactionTemplate transactionTemplate;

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
    public void seedCategoriesOnStartup() {
        try {
            ensureCategoriesSeeded();
        } catch (Exception ex) {
            // Transient cloud DB wakeup/socket resets should not abort application startup;
            // listCategories() and discoverNearbyBusinesses() also invoke ensureCategoriesSeeded().
            log.warn("Deferred initial category seeding due to startup database error: {}", ex.getMessage());
        }
    }

    public void ensureCategoriesSeeded() {
        List<BusinessCategory> existing = categoryRepository.findAll();
        Set<String> existingCodes = existing.stream()
                .map(BusinessCategory::getCode)
                .collect(Collectors.toSet());
        List<BusinessCategory> missing = new ArrayList<>();
        for (BusinessCategory def : DEFAULT_CATEGORIES) {
            if (!existingCodes.contains(def.getCode())) {
                missing.add(new BusinessCategory(
                        def.getCode(), def.getName(), def.getParentGroup(), def.getOsmFilter()));
            }
        }
        if (!missing.isEmpty()) {
            categoryRepository.saveAll(missing);
        }
    }

    @PreDestroy
    public void shutdownPersistPool() {
        asyncPersistPool.shutdownNow();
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
        List<Business> recent = businessRepository.findAll().stream()
                .filter(b -> q.isEmpty()
                        || (b.getName() != null && b.getName().toLowerCase(Locale.ROOT).contains(q))
                        || (b.getCity() != null && b.getCity().toLowerCase(Locale.ROOT).contains(q))
                        || (b.getCategory() != null && b.getCategory().getName().toLowerCase(Locale.ROOT).contains(q)))
                .filter(b -> cat == null || (b.getCategory() != null && cat.equalsIgnoreCase(b.getCategory().getCode())))
                .sorted(Comparator.comparing(Business::getUpdatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(100)
                .toList();

        Map<Long, BusinessSource> sourcesByBizId = loadSourcesByBusinessIds(
                recent.stream().map(Business::getId).toList());

        return recent.stream()
                .map(b -> toSummaryDto(b, sourcesByBizId.get(b.getId()), null))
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

    public NearbyBusinessResponse discoverNearbyBusinesses(LocationRequest locationReq,
                                                         String categoryCode,
                                                         int page,
                                                         int size) {
        return discoverNearbyBusinesses(locationReq, categoryCode, page, size, false);
    }

    public NearbyBusinessResponse discoverNearbyBusinesses(LocationRequest locationReq,
                                                         String categoryCode,
                                                         int page,
                                                         int size,
                                                         boolean forceRefresh) {
        ensureCategoriesSeeded();
        LocationResponse location = geocodingService.resolveLocation(locationReq);
        return discoverNearbyBusinesses(location, categoryCode, page, size, forceRefresh);
    }

    public NearbyBusinessResponse discoverNearbyBusinesses(LocationResponse location,
                                                         String categoryCode,
                                                         int page,
                                                         int size,
                                                         boolean forceRefresh) {
        ensureCategoriesSeeded();
        if (location == null || !location.isActiveMarketCoverage()) {
            throw new InvalidLocationException(
                    "Active FirstCheck business discovery currently covers India only.");
        }

        String normalizedCategory = cleanUpper(categoryCode);
        List<BusinessCategory> allCategories = categoryRepository.findAll();
        BusinessCategory requestedCategory = null;
        if (normalizedCategory != null) {
            requestedCategory = allCategories.stream()
                    .filter(c -> normalizedCategory.equalsIgnoreCase(c.getCode()))
                    .findFirst()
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
        boolean servedFromCache = !forceRefresh
                && existingCache != null
                && existingCache.getCachedAt().isAfter(LocalDateTime.now().minusHours(24));

        List<BusinessSummaryDto> filtered = null;

        String areaCacheKey = String.format(Locale.ROOT, "area:%.3f,%.3f:%dkm",
                location.getLatitude(), location.getLongitude(), radiusKm);

        if (!servedFromCache && normalizedCategory == null && !forceRefresh) {
            CachedAreaElements memHit = recentAreaCache.get(areaCacheKey);
            if (memHit != null && System.currentTimeMillis() < memHit.expiresAtMs()) {
                filtered = memHit.records().stream()
                        .filter(rec -> rec.distanceKm() <= radiusKm)
                        .sorted(Comparator.comparing(ParsedBusinessRecord::distanceKm))
                        .map(ParsedBusinessRecord::dto)
                        .toList();
                servedFromCache = true;
            }
        }

        if (!servedFromCache && filtered == null) {
            List<String> tagFilters = (requestedCategory != null)
                    ? List.of(requestedCategory.getOsmFilter())
                    : allCategories.stream().map(BusinessCategory::getOsmFilter).toList();

            try {
                OverpassBusinessClient.FetchResult fetchResult = overpassClient.fetchNearbyBusinesses(
                        location.getLatitude(), location.getLongitude(), radiusKm * 1000, tagFilters);

                BusinessCategory forcedForElements = "OSM_OVERPASS".equals(fetchResult.sourceName()) ? requestedCategory : null;
                List<ParsedBusinessRecord> parsed = parseElements(
                        fetchResult.elements(), location, forcedForElements, fetchResult.sourceName(), allCategories);

                if (normalizedCategory == null || "OSM_API_V06".equals(fetchResult.sourceName())) {
                    recentAreaCache.put(areaCacheKey, new CachedAreaElements(
                            parsed, fetchResult.sourceName(), System.currentTimeMillis() + 3 * 60_000L));
                }

                filtered = parsed.stream()
                        .filter(rec -> normalizedCategory == null
                                || (rec.category() != null && normalizedCategory.equalsIgnoreCase(rec.category().getCode())))
                        .filter(rec -> rec.distanceKm() <= radiusKm)
                        .sorted(Comparator.comparing(ParsedBusinessRecord::distanceKm))
                        .map(ParsedBusinessRecord::dto)
                        .toList();

                final List<ParsedBusinessRecord> toPersist = parsed;
                final String finalSourceName = fetchResult.sourceName();
                final int savedCount = parsed.size();
                asyncPersistPool.submit(() -> persistElementsBatchSafely(
                        toPersist, finalSourceName, queryKey, savedCount));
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
                filtered = buildSummariesFromEntities(cachedCandidates, location, radiusKm);
            }
        }

        if (filtered == null) {
            List<Business> candidates = businessRepository.findInBoundingBox(
                    location.getLatitude() - latDelta,
                    location.getLatitude() + latDelta,
                    location.getLongitude() - lonDelta,
                    location.getLongitude() + lonDelta,
                    normalizedCategory);
            filtered = buildSummariesFromEntities(candidates, location, radiusKm);
        }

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
                "Data is sourced live from OpenStreetMap (Overpass / OSM API, capped at 100 elements per query). "
                + "OSM does not provide customer ratings, reviews, revenue, or complete coverage of unlisted informal shops.");
        response.setBusinesses(filtered.subList(fromIdx, toIdx));
        return response;
    }

    private List<BusinessSummaryDto> buildSummariesFromEntities(List<Business> candidates,
                                                              LocationResponse location,
                                                              int radiusKm) {
        Map<Long, BusinessSource> sourcesByBizId = loadSourcesByBusinessIds(
                candidates.stream().map(Business::getId).toList());
        List<BusinessSummaryDto> filtered = new ArrayList<>();
        for (Business biz : candidates) {
            double dist = haversineKm(location.getLatitude(), location.getLongitude(),
                    biz.getLatitude(), biz.getLongitude());
            if (dist <= radiusKm) {
                filtered.add(toSummaryDto(biz, sourcesByBizId.get(biz.getId()), Math.round(dist * 100.0) / 100.0));
            }
        }
        filtered.sort(Comparator.comparing(BusinessSummaryDto::getDistanceKm));
        return filtered;
    }

    private Map<Long, BusinessSource> loadSourcesByBusinessIds(List<Long> businessIds) {
        if (businessIds == null || businessIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, BusinessSource> map = new HashMap<>();
        for (BusinessSource src : sourceRepository.findByBusinessIdIn(businessIds)) {
            if (src.getBusiness() != null && src.getBusiness().getId() != null) {
                map.putIfAbsent(src.getBusiness().getId(), src);
            }
        }
        return map;
    }

    private List<ParsedBusinessRecord> parseElements(List<Map<String, Object>> elements,
                                                     LocationResponse resolvedLoc,
                                                     BusinessCategory forcedCategory,
                                                     String sourceName,
                                                     List<BusinessCategory> allCategories) {
        List<ParsedBusinessRecord> parsed = new ArrayList<>();
        Map<String, ParsedBusinessRecord> bySourceKey = new LinkedHashMap<>();
        LocalDateTime now = LocalDateTime.now();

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
            String locality = firstNonBlank(str(tags.get("addr:suburb")), str(tags.get("addr:neighbourhood")), resolvedLoc.getLocality());
            String city = firstNonBlank(str(tags.get("addr:city")), resolvedLoc.getCity());
            String district = firstNonBlank(str(tags.get("addr:district")), resolvedLoc.getDistrict());
            String state = firstNonBlank(str(tags.get("addr:state")), resolvedLoc.getState());
            String pin = firstNonBlank(str(tags.get("addr:postcode")), resolvedLoc.getPinCode());
            String address = buildAddress(tags, locality, city, state, pin);
            String phone = firstNonBlank(str(tags.get("phone")), str(tags.get("contact:phone")));
            String website = firstNonBlank(str(tags.get("website")), str(tags.get("contact:website")));
            String email = firstNonBlank(str(tags.get("email")), str(tags.get("contact:email")));
            String openingHours = str(tags.get("opening_hours"));
            String businessType = extractBusinessType(tags);
            String brand = firstNonBlank(str(tags.get("brand")), str(tags.get("operator")));
            String sizeIndicator = determineSizeIndicator(tags);

            double rawDist = haversineKm(resolvedLoc.getLatitude(), resolvedLoc.getLongitude(), lat, lon);
            double distRounded = Math.round(rawDist * 100.0) / 100.0;

            BusinessSummaryDto dto = new BusinessSummaryDto();
            dto.setName(name);
            dto.setCategoryCode(category.getCode());
            dto.setCategoryName(category.getName());
            dto.setBusinessType(businessType);
            dto.setSizeIndicator(sizeIndicator);
            dto.setAddress(address);
            dto.setLocality(locality);
            dto.setCity(city);
            dto.setDistrict(district);
            dto.setState(state);
            dto.setPinCode(pin);
            dto.setLatitude(lat);
            dto.setLongitude(lon);
            dto.setDistanceKm(distRounded);
            dto.setPhone(phone);
            dto.setWebsite(website);
            dto.setEmail(email);
            dto.setOpeningHours(openingHours);
            dto.setBrand(brand);
            dto.setRating(null);
            dto.setReviewCount(null);
            dto.setSourceName(sourceName);
            dto.setSourceRecordId(sourceRecordId);
            dto.setSourceUrl("https://www.openstreetmap.org/" + sourceRecordId);
            dto.setAttribution(OSM_ATTRIBUTION);
            dto.setRetrievedAt(now);

            List<String> missing = new ArrayList<>();
            if (phone == null) missing.add("phone");
            if (website == null) missing.add("website");
            if (email == null) missing.add("email");
            if (openingHours == null) missing.add("openingHours");
            missing.add("ratings_reviews");
            missing.add("financials");
            dto.setMissingFieldsNote("Not provided by OSM: " + String.join(", ", missing));

            bySourceKey.putIfAbsent(sourceRecordId, new ParsedBusinessRecord(sourceRecordId, category, dto, rawDist));
        }

        parsed.addAll(bySourceKey.values());
        return parsed;
    }

    private void persistElementsBatchSafely(List<ParsedBusinessRecord> parsed,
                                            String sourceName,
                                            String queryKey,
                                            int resultCount) {
        try {
            if (transactionTemplate != null) {
                transactionTemplate.executeWithoutResult(status ->
                        persistElementsBatch(parsed, sourceName, queryKey, resultCount));
            } else {
                persistElementsBatch(parsed, sourceName, queryKey, resultCount);
            }
        } catch (Exception ex) {
            log.warn("Async batch persistence skipped for {}: {}", queryKey, ex.getMessage());
        }
    }

    private void persistElementsBatch(List<ParsedBusinessRecord> parsed,
                                      String sourceName,
                                      String queryKey,
                                      int resultCount) {
        if (!parsed.isEmpty()) {
            List<String> recordIds = parsed.stream().map(ParsedBusinessRecord::sourceRecordId).toList();
            Map<String, BusinessSource> existingSources = new HashMap<>();
            for (BusinessSource src : sourceRepository.findBySourceNameAndSourceRecordIdIn(sourceName, recordIds)) {
                existingSources.put(src.getSourceRecordId(), src);
            }

            List<Business> businessesToSave = new ArrayList<>(parsed.size());
            List<BusinessSource> sourcesToSave = new ArrayList<>(parsed.size());
            LocalDateTime now = LocalDateTime.now();

            for (ParsedBusinessRecord rec : parsed) {
                BusinessSummaryDto dto = rec.dto();
                BusinessSource existingSource = existingSources.get(rec.sourceRecordId());
                Business biz = existingSource != null ? existingSource.getBusiness() : new Business();
                biz.setName(dto.getName());
                biz.setCategory(rec.category());
                biz.setBusinessType(dto.getBusinessType());
                biz.setBrand(dto.getBrand());
                biz.setSizeIndicator(dto.getSizeIndicator());
                biz.setLatitude(dto.getLatitude());
                biz.setLongitude(dto.getLongitude());
                biz.setLocality(dto.getLocality());
                biz.setCity(dto.getCity());
                biz.setDistrict(dto.getDistrict());
                biz.setState(dto.getState());
                biz.setPinCode(dto.getPinCode());
                biz.setAddress(dto.getAddress());
                biz.setPhone(dto.getPhone());
                biz.setWebsite(dto.getWebsite());
                biz.setEmail(dto.getEmail());
                biz.setOpeningHours(dto.getOpeningHours());
                biz.setMissingFieldsNote(dto.getMissingFieldsNote());
                biz.setUpdatedAt(now);
                businessesToSave.add(biz);

                BusinessSource src = existingSource != null ? existingSource : new BusinessSource();
                src.setBusiness(biz);
                src.setSourceName(sourceName);
                src.setSourceRecordId(rec.sourceRecordId());
                src.setSourceUrl(dto.getSourceUrl());
                src.setAttribution(OSM_ATTRIBUTION);
                src.setRetrievedAt(now);
                sourcesToSave.add(src);
            }

            businessRepository.saveAll(businessesToSave);
            sourceRepository.saveAll(sourcesToSave);
        }

        BusinessQueryCache cacheEntry = queryCacheRepository.findByQueryKey(queryKey)
                .orElseGet(BusinessQueryCache::new);
        cacheEntry.setQueryKey(queryKey);
        cacheEntry.setResultCount(resultCount);
        cacheEntry.setCachedAt(LocalDateTime.now());
        queryCacheRepository.save(cacheEntry);
    }

    private record ParsedBusinessRecord(
            String sourceRecordId,
            BusinessCategory category,
            BusinessSummaryDto dto,
            double distanceKm) {}

    public BusinessSummaryDto getBusinessById(Long id) {
        Business biz = businessRepository.findById(id)
                .orElseThrow(() -> new ResourceNotFoundException("Business not found with id: " + id));
        BusinessSource src = sourceRepository.findByBusinessId(biz.getId()).stream().findFirst().orElse(null);
        return toSummaryDto(biz, src, null);
    }

    private BusinessCategory classifyCategory(Map<String, Object> tags, List<BusinessCategory> categories) {
        String amenity = lower(str(tags.get("amenity")));
        String shop = lower(str(tags.get("shop")));
        String tourism = lower(str(tags.get("tourism")));
        String office = lower(str(tags.get("office")));
        String leisure = lower(str(tags.get("leisure")));
        String healthcare = lower(str(tags.get("healthcare")));

        String code = "OFFICE_OTHER";
        if (SetContains(amenity, "restaurant", "cafe", "fast_food", "bakery", "ice_cream", "food_court")
                || SetContains(shop, "bakery", "deli", "confectionery", "tea", "coffee")) {
            code = "RESTAURANT_CAFE";
        } else if (SetContains(shop, "supermarket", "convenience", "greengrocer", "grocery", "general", "department_store")) {
            code = "GROCERY_SUPERMARKET";
        } else if (SetContains(shop, "clothes", "fashion", "shoes", "mall", "books", "boutique", "jewelry", "gift", "bag")) {
            code = "CLOTHING_RETAIL";
        } else if ("pharmacy".equals(amenity) || "chemist".equals(shop)
                || SetContains(healthcare, "laboratory", "pharmacy", "sample_collection")) {
            code = "PHARMACY_LAB";
        } else if (SetContains(amenity, "hospital", "clinic", "doctors", "dentist") || healthcare != null) {
            code = "HOSPITAL_CLINIC";
        } else if (SetContains(amenity, "school", "college", "university", "kindergarten", "training", "coaching")) {
            code = "SCHOOL_COLLEGE";
        } else if (SetContains(amenity, "bank", "atm")
                || SetContains(office, "financial", "insurance", "accountant", "tax_advisor")) {
            code = "BANK_ATM";
        } else if (SetContains(shop, "hairdresser", "beauty", "massage", "cosmetics")) {
            code = "SALON_BEAUTY";
        } else if (SetContains(tourism, "hotel", "guest_house", "hostel", "motel", "resort")) {
            code = "HOTEL_ACCOMMODATION";
        } else if (SetContains(leisure, "fitness_centre", "sports_centre", "yoga", "swimming_pool")
                || "sports".equals(shop)) {
            code = "FITNESS_SPORTS";
        } else if (SetContains(shop, "electronics", "mobile_phone", "computer", "appliance", "repair", "telecommunication")) {
            code = "ELECTRONICS_IT";
        } else if (SetContains(amenity, "fuel", "charging_station", "car_wash")
                || SetContains(shop, "car", "motorcycle", "car_repair", "tyres", "car_parts")) {
            code = "AUTOMOTIVE_EV";
        } else if ("coworking_space".equals(amenity)
                || SetContains(office, "it", "coworking", "company", "startup", "consulting")) {
            code = "COWORKING_TECH";
        } else if (SetContains(office, "estate_agent", "architect")
                || SetContains(shop, "furniture", "hardware", "interior_decoration", "paint", "kitchen")) {
            code = "REAL_ESTATE_HOME";
        } else if ("post_office".equals(amenity) || "travel_agency".equals(shop)
                || SetContains(office, "travel_agent", "logistics", "courier")) {
            code = "LOGISTICS_TRAVEL";
        } else if ("veterinary".equals(amenity) || "pet".equals(shop)) {
            code = "PET_VET";
        } else if (SetContains(amenity, "cinema", "theatre", "nightclub", "events_venue")
                || SetContains(leisure, "amusement_arcade", "bowling_alley")) {
            code = "ENTERTAINMENT_MEDIA";
        } else if (office != null) {
            code = "OFFICE_OTHER";
        }

        String finalCode = code;
        return categories.stream().filter(c -> c.getCode().equals(finalCode)).findFirst()
                .or(() -> categories.stream().filter(c -> "OFFICE_OTHER".equals(c.getCode())).findFirst())
                .orElse(null);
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
        return firstNonBlank(
                str(tags.get("amenity")),
                str(tags.get("shop")),
                str(tags.get("leisure")),
                str(tags.get("healthcare")),
                str(tags.get("tourism")),
                str(tags.get("office")),
                str(tags.get("craft")));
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
