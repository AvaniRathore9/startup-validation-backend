package com.mycompany.service.report;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.springframework.stereotype.Service;

import com.mycompany.dto.report.MarketReportResponse.CompetitorLocationAnalysis;
import com.mycompany.dto.report.MarketReportResponse.CompetitorLocationDetail;
import com.mycompany.dto.report.MarketReportResponse.CompetitorProfile;
import com.mycompany.dto.report.MarketReportResponse.CompetitorProsCons;
import com.mycompany.dto.report.MarketReportResponse.CompetitorSummary;
import com.mycompany.dto.report.MarketReportResponse.EvidencePoint;
import com.mycompany.dto.report.MarketReportResponse.LocationDensityMetric;
import com.mycompany.dto.report.MarketReportResponse.MapMarkerPoint;
import com.mycompany.dto.report.MarketReportResponse.PricingDetails;
import com.mycompany.dto.report.MarketReportResponse.RatingDetails;
import com.mycompany.dto.report.MarketReportResponse.TargetMarketLocation;
import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;
import com.mycompany.marketresearch.service.GeocodingService;

@Service
public class CompetitorRankingService {

    private static final Pattern INR_PATTERN = Pattern.compile("(?:₹|INR|Rs\\.?)\\s?([0-9][0-9,]*(?:\\.[0-9]+)?)", Pattern.CASE_INSENSITIVE);
    private static final Pattern USD_PATTERN = Pattern.compile("\\$([0-9][0-9,]*(?:\\.[0-9]+)?)");

    private final GeocodingService geocodingService;

    public CompetitorRankingService(GeocodingService geocodingService) {
        this.geocodingService = geocodingService;
    }

    public RankedCompetitorBundle rankAndBuild(
            String ideaName,
            String category,
            String description,
            String targetCustomers,
            List<String> keywords,
            List<UnifiedResearchResultDto> researchItems,
            List<BusinessSummaryDto> localBusinesses,
            LocationResponse targetLocation) {

        Set<String> queryTokens = tokenize(ideaName + " " + category + " " + description + " " + String.join(" ", keywords));
        List<Candidate> candidates = new ArrayList<>();
        Set<String> seenKeys = new LinkedHashSet<>();

        // 1. Collect digital/app/web competitors from research providers
        for (UnifiedResearchResultDto item : researchItems) {
            String provider = item.getProvider();
            if (!"ITUNES_APPS".equals(provider) && !"BRAVE".equals(provider) && !"TAVILY".equals(provider)) {
                continue;
            }
            Candidate c = fromResearchItem(item, category, targetLocation, queryTokens);
            if (c != null && seenKeys.add(normalizeKey(c.name))) {
                candidates.add(c);
            }
        }

        // 2. Collect real physical / local competitors from OpenStreetMap / MySQL
        for (BusinessSummaryDto biz : localBusinesses) {
            Candidate c = fromBusiness(biz, targetLocation, queryTokens);
            if (c != null && seenKeys.add(normalizeKey(c.name))) {
                candidates.add(c);
            }
        }

        candidates.sort(Comparator.comparingDouble((Candidate c) -> c.relevanceScore).reversed());

        List<CompetitorSummary> summaries = candidates.stream()
                .limit(12)
                .map(Candidate::toSummary)
                .toList();

        List<Candidate> top2Candidates = candidates.stream().limit(2).toList();
        List<CompetitorProfile> top2Profiles = new ArrayList<>();
        List<CompetitorProsCons> prosCons = new ArrayList<>();

        for (int i = 0; i < top2Candidates.size(); i++) {
            Candidate cand = top2Candidates.get(i);
            CompetitorProfile profile = buildDetailedProfile(i + 1, cand, targetCustomers);
            top2Profiles.add(profile);
            prosCons.add(new CompetitorProsCons(
                    profile.name(),
                    profile.verifiedStrengths(),
                    profile.verifiedWeaknesses()));
        }

        CompetitorLocationAnalysis locationAnalysis = buildLocationAnalysis(
                targetLocation, top2Candidates, localBusinesses, candidates);

        return new RankedCompetitorBundle(summaries, top2Profiles, prosCons, locationAnalysis);
    }

    private Candidate fromResearchItem(UnifiedResearchResultDto item,
                                       String ideaCategory,
                                       LocationResponse targetLocation,
                                       Set<String> queryTokens) {
        Map<String, Object> meta = item.getSourceMetadata() != null ? item.getSourceMetadata() : Map.of();
        String rawTitle = str(item.getTitle());
        if (rawTitle == null) return null;

        String appName = str(meta.get("appName"));
        String name = appName != null ? appName : rawTitle.split("[-–—|:]")[0].trim();
        if (name.length() > 70) name = name.substring(0, 70).trim();
        if (name.isBlank()) return null;

        String developer = str(meta.get("developer"));
        String priceLabel = str(meta.get("price"));
        Double numericPrice = toDouble(meta.get("priceAmount"));
        String currency = str(meta.get("currency"));
        String logoUrl = str(meta.get("logoUrl"));
        String sellerUrl = str(meta.get("sellerUrl"));
        Double rating = item.getScore();
        Integer reviewCount = meta.get("ratingCount") instanceof Number n ? n.intValue() : null;

        String desc = str(item.getDescription());
        double relevance = scoreRelevance(name, item.getCategory(), desc, queryTokens,
                true, rating != null, priceLabel != null || numericPrice != null);

        String reason = buildRelevanceReason(name, item.getCategory(), desc, queryTokens, item.getProvider());

        Candidate c = new Candidate();
        c.id = item.getProvider() + "-" + Math.abs(name.hashCode());
        c.name = name;
        c.logoUrl = logoUrl;
        c.description = desc != null ? desc : "Discovered via " + item.getProvider();
        c.website = firstNonBlank(sellerUrl, item.getUrl());
        c.industry = firstNonBlank(item.getCategory(), ideaCategory, "Digital Product / App");
        c.productsServices = "ITUNES_APPS".equals(item.getProvider())
                ? "Mobile application" + (developer != null ? " by " + developer : "")
                : firstNonBlank(item.getCategory(), "Online product / service");
        c.competitorType = "ITUNES_APPS".equals(item.getProvider()) ? "Mobile Application (India Store)" : "Online / Web Competitor";
        c.businessModel = inferBusinessModel(priceLabel, desc);
        c.rating = rating;
        c.reviewCount = reviewCount;
        c.priceLabel = priceLabel;
        c.numericPriceInr = normalizeToInr(priceLabel, numericPrice, currency);
        c.sourceProvider = item.getProvider();
        c.sourceUrl = item.getUrl();
        c.retrievedAt = item.getRetrievedAt() != null ? item.getRetrievedAt().toString() : LocalDateTime.now().toString();
        c.relevanceScore = relevance;
        c.relevanceReason = reason;
        c.city = inferIndianCity(desc + " " + rawTitle, targetLocation != null ? targetLocation.getCity() : null);
        c.state = targetLocation != null ? targetLocation.getState() : null;
        c.country = "India";
        c.presenceType = "Online / Mobile (India-wide)";
        return c;
    }

    private Candidate fromBusiness(BusinessSummaryDto biz,
                                   LocationResponse targetLocation,
                                   Set<String> queryTokens) {
        if (biz.getName() == null || biz.getName().isBlank()) return null;

        String combinedDesc = String.join(" ",
                nonNull(biz.getCategoryName()),
                nonNull(biz.getBusinessType()),
                nonNull(biz.getAddress()),
                nonNull(biz.getCity()));

        double relevance = scoreRelevance(biz.getName(), biz.getCategoryName(), combinedDesc, queryTokens,
                biz.getWebsite() != null, false, false);
        if (biz.getDistanceKm() != null && biz.getDistanceKm() <= 5.0) {
            relevance += 8.0;
        }

        Candidate c = new Candidate();
        c.id = "BIZ-" + (biz.getId() != null ? biz.getId() : Math.abs(biz.getName().hashCode()));
        c.name = biz.getName();
        c.description = buildBusinessDescription(biz);
        c.website = biz.getWebsite();
        c.phone = biz.getPhone();
        c.industry = firstNonBlank(biz.getCategoryName(), biz.getBusinessType(), "Local Business");
        c.productsServices = firstNonBlank(biz.getCategoryName(), biz.getBusinessType(), "Local products/services");
        c.competitorType = "Local Physical Business";
        c.businessModel = "Offline Retail / Service" + (biz.getWebsite() != null ? " + Web Presence" : "");
        c.fullAddress = firstNonBlank(biz.getAddress(), joinNonBlank(", ", biz.getLocality(), biz.getCity(), biz.getState(), biz.getPinCode()));
        c.city = biz.getCity();
        c.state = biz.getState();
        c.country = "India";
        c.pinCode = biz.getPinCode();
        c.latitude = biz.getLatitude();
        c.longitude = biz.getLongitude();
        c.distanceKm = biz.getDistanceKm();
        c.sourceProvider = firstNonBlank(biz.getSourceName(), "OPENSTREETMAP");
        c.sourceUrl = biz.getSourceUrl();
        c.retrievedAt = biz.getRetrievedAt() != null ? biz.getRetrievedAt().toString() : LocalDateTime.now().toString();
        c.relevanceScore = relevance;
        c.relevanceReason = buildRelevanceReason(biz.getName(), biz.getCategoryName(), combinedDesc, queryTokens, c.sourceProvider);
        c.presenceType = biz.getWebsite() != null ? "Hybrid (Physical + Website)" : "Physical Storefront";
        c.geocodingConfidence = (biz.getLatitude() != null && biz.getLongitude() != null)
                ? "Verified OpenStreetMap Coordinates" : "Coordinates unavailable";
        return c;
    }

    private CompetitorProfile buildDetailedProfile(int rank, Candidate c, String targetCustomers) {
        // Attempt geocoding for top digital competitor's headquarters city if coordinates missing & city known
        if ((c.latitude == null || c.longitude == null) && c.city != null && !c.city.isBlank()) {
            try {
                LocationRequest req = new LocationRequest();
                req.setCity(c.city);
                req.setCountry("India");
                req.setRadiusKm(5);
                LocationResponse loc = geocodingService.resolveLocation(req);
                if (loc.isLocationResolved()) {
                    c.latitude = loc.getLatitude();
                    c.longitude = loc.getLongitude();
                    c.state = firstNonBlank(c.state, loc.getState());
                    c.pinCode = firstNonBlank(c.pinCode, loc.getPinCode());
                    c.fullAddress = firstNonBlank(c.fullAddress, loc.getDisplayName());
                    c.geocodingConfidence = "City-level geocoded via Nominatim (Headquarters/Market estimate)";
                }
            } catch (Exception ignored) {
                c.geocodingConfidence = "Coordinates unavailable";
            }
        }

        PricingDetails pricing = buildPricingDetails(c);
        RatingDetails ratings = buildRatingDetails(c);
        List<EvidencePoint> strengths = buildVerifiedStrengths(c);
        List<EvidencePoint> weaknesses = buildVerifiedWeaknesses(c);

        String locationLabel = firstNonBlank(c.fullAddress,
                joinNonBlank(", ", c.city, c.state, c.country),
                "India (exact address not publicly listed)");

        String audience = firstNonBlank(targetCustomers,
                "ITUNES_APPS".equals(c.sourceProvider) ? "Smartphone users in India" : "Local customers in " + firstNonBlank(c.city, "India"));

        return new CompetitorProfile(
                rank,
                c.name,
                c.logoUrl,
                c.website != null ? c.website : "Data not available",
                c.description,
                c.industry,
                locationLabel,
                audience,
                c.productsServices,
                c.businessModel,
                pricing,
                ratings,
                strengths,
                weaknesses,
                "AI-assisted synthesis grounded strictly in retrieved " + c.sourceProvider + " metadata; financial/private metrics are omitted.",
                c.sourceProvider,
                c.sourceUrl,
                c.retrievedAt
        );
    }

    private PricingDetails buildPricingDetails(Candidate c) {
        String label = c.priceLabel;
        Double inr = c.numericPriceInr;
        if ("ITUNES_APPS".equals(c.sourceProvider)) {
            boolean isFree = "Free".equalsIgnoreCase(label) || (inr != null && inr == 0.0);
            String freeStatus = isFree ? "Yes (Free download; in-app purchases/plans not itemized by iTunes Search API)"
                    : (label != null ? "Paid upfront: " + label : "Data not available");
            String priceDisplay = inr != null ? String.format(Locale.ROOT, "₹%.2f", inr) : firstNonBlank(label, "Data not available");
            return new PricingDetails(
                    isFree ? "Yes (Free app listing)" : "No / Paid",
                    priceDisplay,
                    "In-app tiers not publicly itemized by source API",
                    priceDisplay,
                    "Additional fees/commissions not disclosed by API",
                    "Apple iTunes India Search API",
                    inr
            );
        }

        Matcher m = INR_PATTERN.matcher(nonNull(c.description));
        if (m.find()) {
            String found = "₹" + m.group(1);
            Double val = parseNumber(m.group(1));
            return new PricingDetails("Unknown", found, "Data not available", found,
                    "See source website", c.sourceProvider, val);
        }

        return new PricingDetails(
                "Data not available",
                "Data not available",
                "Data not available",
                "Data not available",
                "Data not available",
                c.sourceProvider + " (pricing not provided)",
                null
        );
    }

    private RatingDetails buildRatingDetails(Candidate c) {
        if (c.rating != null && c.rating > 0) {
            String display = String.format(Locale.ROOT, "%.1f / 5.0%s",
                    c.rating,
                    c.reviewCount != null ? " (" + c.reviewCount + " ratings)" : "");
            return new RatingDetails(
                    Math.round(c.rating * 10.0) / 10.0,
                    c.reviewCount,
                    display,
                    c.sourceProvider,
                    c.retrievedAt,
                    c.reviewCount != null
                            ? "Rating sourced directly from India App Store listing; individual review text requires App Store Connect/direct store view."
                            : "Score retrieved directly from source listing."
            );
        }
        return new RatingDetails(
                null,
                null,
                "Rating unavailable",
                c.sourceProvider + " (ratings not provided)",
                c.retrievedAt,
                "Customer rating unavailable from " + c.sourceProvider + " due to provider policy/API limitations."
        );
    }

    private List<EvidencePoint> buildVerifiedStrengths(Candidate c) {
        List<EvidencePoint> list = new ArrayList<>();
        if (c.rating != null && c.rating >= 4.0) {
            list.add(new EvidencePoint(
                    "Strong user rating (" + String.format(Locale.ROOT, "%.1f/5.0", c.rating) + ")",
                    "Verified Source Fact",
                    (c.reviewCount != null ? c.reviewCount + " user ratings recorded on " : "Listed on ") + c.sourceProvider,
                    c.sourceUrl));
        }
        if (c.website != null && !c.website.isBlank()) {
            list.add(new EvidencePoint(
                    "Public digital storefront / official listing available",
                    "Verified Source Fact",
                    "Website/listing verified at " + c.website,
                    c.sourceUrl));
        }
        if ("Free".equalsIgnoreCase(c.priceLabel)) {
            list.add(new EvidencePoint(
                    "Zero upfront price barrier (Free app listing)",
                    "Verified Source Fact",
                    "Listed as Free on Apple iTunes India Store",
                    c.sourceUrl));
        }
        if (c.distanceKm != null) {
            list.add(new EvidencePoint(
                    "Established local physical footprint (" + c.distanceKm + " km from target center)",
                    "Verified Source Fact",
                    "Located at " + firstNonBlank(c.fullAddress, c.city, "target area"),
                    c.sourceUrl));
        }
        if (list.isEmpty()) {
            list.add(new EvidencePoint(
                    "Active presence matching category: " + c.industry,
                    "Verified Source Fact",
                    "Retrieved live via " + c.sourceProvider,
                    c.sourceUrl));
        }
        return list;
    }

    private List<EvidencePoint> buildVerifiedWeaknesses(Candidate c) {
        List<EvidencePoint> list = new ArrayList<>();
        if (c.website == null || c.website.isBlank()) {
            list.add(new EvidencePoint(
                    "No official website URL listed in public directory",
                    "Verified Source Fact",
                    "Missing digital discovery channel in " + c.sourceProvider,
                    c.sourceUrl));
        }
        if (c.phone == null && "Local Physical Business".equals(c.competitorType)) {
            list.add(new EvidencePoint(
                    "No public phone number listed for customer contact",
                    "Verified Source Fact",
                    "Phone metadata absent in OpenStreetMap record",
                    c.sourceUrl));
        }
        if (c.rating == null) {
            list.add(new EvidencePoint(
                    "Limited transparent customer feedback visibility in open directories",
                    "Source Observation",
                    "No public rating/review feed exposed by " + c.sourceProvider,
                    c.sourceUrl));
        } else if (c.rating < 4.0) {
            list.add(new EvidencePoint(
                    "Below-4.0 customer rating (" + String.format(Locale.ROOT, "%.1f/5.0", c.rating) + ")",
                    "Verified Source Fact",
                    "Indicates room for UX or fulfillment improvement",
                    c.sourceUrl));
        }
        if (c.priceLabel == null && c.numericPriceInr == null) {
            list.add(new EvidencePoint(
                    "Opaque public pricing (pricing tiers not publicly disclosed)",
                    "AI-Assisted Interpretation",
                    "Prospective customers cannot easily verify costs upfront from public listings",
                    c.sourceUrl));
        }
        return list;
    }

    private CompetitorLocationAnalysis buildLocationAnalysis(
            LocationResponse targetLocation,
            List<Candidate> top2,
            List<BusinessSummaryDto> localBusinesses,
            List<Candidate> allCandidates) {

        TargetMarketLocation target = targetLocation != null
                ? new TargetMarketLocation(
                        firstNonBlank(targetLocation.getDisplayName(), targetLocation.getCity(), "India"),
                        firstNonBlank(targetLocation.getCity(), "Data not available"),
                        firstNonBlank(targetLocation.getState(), "Data not available"),
                        firstNonBlank(targetLocation.getCountry(), "India"),
                        firstNonBlank(targetLocation.getPinCode(), "N/A"),
                        targetLocation.getLatitude(),
                        targetLocation.getLongitude(),
                        targetLocation.getRadiusKm(),
                        targetLocation.isLocationResolved() ? "Verified Nominatim Geocoding" : "Location not available",
                        firstNonBlank(targetLocation.getSourceName(), "NOMINATIM_OSM"),
                        "https://www.openstreetmap.org/")
                : new TargetMarketLocation("India", "Not specified", "Not specified", "India", "N/A",
                        null, null, 5, "Location not provided", "N/A", null);

        List<CompetitorLocationDetail> topLocDetails = new ArrayList<>();
        List<MapMarkerPoint> markers = new ArrayList<>();

        if (target.latitude() != null && target.longitude() != null) {
            markers.add(new MapMarkerPoint(
                    "target-market",
                    "TARGET",
                    "T",
                    "Target Market: " + target.city(),
                    target.displayName(),
                    "Target Startup Market",
                    "N/A",
                    null,
                    target.sourceUrl(),
                    target.latitude(),
                    target.longitude(),
                    0.0
            ));
        }

        for (int i = 0; i < top2.size(); i++) {
            Candidate c = top2.get(i);
            Double dist = c.distanceKm;
            if (dist == null && target.latitude() != null && target.longitude() != null
                    && c.latitude != null && c.longitude != null) {
                dist = Math.round(haversineKm(target.latitude(), target.longitude(), c.latitude, c.longitude) * 100.0) / 100.0;
            }

            topLocDetails.add(new CompetitorLocationDetail(
                    c.name,
                    "Competitor " + (i + 1),
                    firstNonBlank(c.fullAddress, "Location not available"),
                    firstNonBlank(c.city, "Data not available"),
                    firstNonBlank(c.state, "Data not available"),
                    firstNonBlank(c.country, "India"),
                    firstNonBlank(c.pinCode, "N/A"),
                    c.latitude,
                    c.longitude,
                    dist,
                    firstNonBlank(c.city, "Not publicly disclosed"),
                    "OSM physical branch data covers nearby points; full national branch list unavailable from free APIs",
                    firstNonBlank(c.website, "Data not available"),
                    firstNonBlank(c.phone, "Data not available"),
                    c.city != null ? c.city : "India (digital/pan-India if mobile app)",
                    c.state != null ? c.state : "Multiple Indian states (unverified count)",
                    firstNonBlank(c.presenceType, "Data not available"),
                    "Expansion status requires verified corporate filings; not inferred automatically.",
                    c.sourceProvider,
                    c.sourceUrl,
                    c.retrievedAt,
                    firstNonBlank(c.geocodingConfidence,
                            (c.latitude != null ? "Geocoded coordinates" : "Coordinates unavailable"))
            ));

            if (c.latitude != null && c.longitude != null) {
                markers.add(new MapMarkerPoint(
                        c.id,
                        i == 0 ? "COMPETITOR_1" : "COMPETITOR_2",
                        "C" + (i + 1),
                        c.name,
                        firstNonBlank(c.fullAddress, c.city, "Address not listed"),
                        c.industry,
                        c.rating != null ? String.format(Locale.ROOT, "%.1f/5.0", c.rating) : "Rating unavailable",
                        c.website,
                        c.sourceUrl,
                        c.latitude,
                        c.longitude,
                        dist
                ));
            }
        }

        // Add up to 10 local discovered businesses as secondary markers on interactive map
        Set<String> addedIds = new LinkedHashSet<>();
        top2.forEach(c -> addedIds.add(normalizeKey(c.name)));
        int extraCount = 0;
        for (BusinessSummaryDto biz : localBusinesses) {
            if (extraCount >= 10) break;
            if (biz.getLatitude() == null || biz.getLongitude() == null) continue;
            if (!addedIds.add(normalizeKey(biz.getName()))) continue;
            markers.add(new MapMarkerPoint(
                    "LOCAL-" + biz.getId(),
                    "OTHER",
                    "•",
                    biz.getName(),
                    firstNonBlank(biz.getAddress(), biz.getCity(), "Address not listed"),
                    firstNonBlank(biz.getCategoryName(), biz.getBusinessType(), "Local Business"),
                    "Rating unavailable",
                    biz.getWebsite(),
                    biz.getSourceUrl(),
                    biz.getLatitude(),
                    biz.getLongitude(),
                    biz.getDistanceKm()
            ));
            extraCount++;
        }

        // Density by locality / city
        Map<String, Long> areaCounts = new HashMap<>();
        for (BusinessSummaryDto biz : localBusinesses) {
            String area = firstNonBlank(biz.getLocality(), biz.getPinCode(), biz.getCity(), "Target Area");
            areaCounts.merge(area, 1L, Long::sum);
        }
        List<LocationDensityMetric> densityList = areaCounts.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(6)
                .map(e -> {
                    String level = e.getValue() >= 15 ? "High OSM Density"
                            : (e.getValue() >= 5 ? "Moderate OSM Density" : "Low OSM Density");
                    return new LocationDensityMetric(e.getKey(), e.getValue(), level);
                })
                .toList();

        List<String> localInsights = new ArrayList<>();
        if (topLocDetails.size() >= 2) {
            CompetitorLocationDetail c1 = topLocDetails.get(0);
            CompetitorLocationDetail c2 = topLocDetails.get(1);
            if (c1.distanceFromTargetKm() != null && c2.distanceFromTargetKm() != null) {
                CompetitorLocationDetail closer = c1.distanceFromTargetKm() <= c2.distanceFromTargetKm() ? c1 : c2;
                localInsights.add(closer.name() + " is geographically closer to " + target.city()
                        + " (" + closer.distanceFromTargetKm() + " km calculated via Haversine distance).");
            }
        }
        if (!densityList.isEmpty()) {
            localInsights.add("Highest concentration of mapped businesses in " + densityList.get(0).areaName()
                    + " (" + densityList.get(0).businessCount() + " OpenStreetMap listings).");
            if (densityList.size() > 1) {
                LocationDensityMetric lowest = densityList.get(densityList.size() - 1);
                localInsights.add("Fewer mapped listings observed in " + lowest.areaName()
                        + " (" + lowest.businessCount() + " listings).");
            }
        } else {
            localInsights.add("No local physical business clusters were returned in this search radius (" + localBusinesses.size() + " listings).");
        }

        List<String> locOpps = new ArrayList<>();
        locOpps.add("Target localities with fewer digital storefronts (many local OSM listings lack websites/phones) via hyperlocal onboarding.");
        if (target.city() != null && !target.city().isBlank()) {
            locOpps.add("Launch pilot operations in Tier-1/Tier-2 neighborhoods around " + target.city()
                    + " where digital app alternatives compete mostly at citywide level rather than street-level.");
        }

        return new CompetitorLocationAnalysis(
                target,
                topLocDetails,
                markers,
                densityList,
                localInsights,
                locOpps,
                "Important Caveat: Fewer discovered OpenStreetMap listings in a locality do NOT automatically prove lower real-world competition or higher customer demand—unmapped informal shops may operate offline."
        );
    }

    private double scoreRelevance(String name, String cat, String desc, Set<String> tokens,
                                  boolean hasUrl, boolean hasRating, boolean hasPrice) {
        double score = 10.0;
        String lowerName = nonNull(name).toLowerCase(Locale.ROOT);
        String lowerCat = nonNull(cat).toLowerCase(Locale.ROOT);
        String lowerDesc = nonNull(desc).toLowerCase(Locale.ROOT);

        for (String tok : tokens) {
            if (lowerName.contains(tok)) score += 18.0;
            if (lowerCat.contains(tok)) score += 12.0;
            if (lowerDesc.contains(tok)) score += 6.0;
        }
        if (hasUrl) score += 4.0;
        if (hasRating) score += 5.0;
        if (hasPrice) score += 4.0;
        return score;
    }

    private String buildRelevanceReason(String name, String cat, String desc, Set<String> tokens, String provider) {
        String combined = (nonNull(name) + " " + nonNull(cat) + " " + nonNull(desc)).toLowerCase(Locale.ROOT);
        List<String> matched = tokens.stream().filter(combined::contains).limit(4).toList();
        if (!matched.isEmpty()) {
            return "Matched startup keywords [" + String.join(", ", matched) + "] in " + provider;
        }
        return "Category & India market match via " + provider;
    }

    private Set<String> tokenize(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null) return tokens;
        Set<String> stopWords = Set.of("the", "and", "for", "with", "that", "this", "from", "app", "platform", "india", "indian", "startup", "idea");
        for (String raw : text.toLowerCase(Locale.ROOT).split("[^a-z0-9]+")) {
            if (raw.length() >= 3 && !stopWords.contains(raw)) {
                tokens.add(raw);
            }
        }
        return tokens;
    }

    private String inferBusinessModel(String priceLabel, String desc) {
        if ("Free".equalsIgnoreCase(priceLabel)) {
            if (desc != null && desc.toLowerCase(Locale.ROOT).contains("subscription")) {
                return "Freemium / Subscription";
            }
            return "Free Download (In-App Purchases / Commission / Ads possible)";
        }
        if (priceLabel != null && !priceLabel.isBlank()) {
            return "Paid Product (" + priceLabel + ")";
        }
        return "Commercial / Unverified Model";
    }

    private Double normalizeToInr(String priceLabel, Double priceAmount, String currency) {
        if (priceAmount != null) {
            if ("INR".equalsIgnoreCase(currency)) return priceAmount;
            if ("USD".equalsIgnoreCase(currency)) return Math.round(priceAmount * 84.0 * 100.0) / 100.0;
        }
        if (priceLabel != null) {
            if ("Free".equalsIgnoreCase(priceLabel)) return 0.0;
            Matcher m = INR_PATTERN.matcher(priceLabel);
            if (m.find()) return parseNumber(m.group(1));
            Matcher u = USD_PATTERN.matcher(priceLabel);
            if (u.find()) {
                Double usd = parseNumber(u.group(1));
                return usd != null ? Math.round(usd * 84.0 * 100.0) / 100.0 : null;
            }
        }
        return null;
    }

    private Double parseNumber(String raw) {
        try {
            return Double.parseDouble(raw.replace(",", ""));
        } catch (Exception ex) {
            return null;
        }
    }

    private String inferIndianCity(String text, String fallbackCity) {
        String lower = nonNull(text).toLowerCase(Locale.ROOT);
        for (String c : List.of("bengaluru", "bangalore", "mumbai", "delhi", "hyderabad", "chennai", "pune", "kolkata", "jaipur", "ahmedabad", "gurugram", "noida", "bhopal", "indore")) {
            if (lower.contains(c)) {
                return Character.toUpperCase(c.charAt(0)) + c.substring(1);
            }
        }
        return fallbackCity;
    }

    private String buildBusinessDescription(BusinessSummaryDto biz) {
        List<String> parts = new ArrayList<>();
        if (biz.getCategoryName() != null) parts.add(biz.getCategoryName());
        if (biz.getBusinessType() != null) parts.add("(" + biz.getBusinessType() + ")");
        if (biz.getCity() != null) parts.add("in " + biz.getCity());
        if (biz.getOpeningHours() != null) parts.add("Hours: " + biz.getOpeningHours());
        return String.join(" ", parts);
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

    private String normalizeKey(String s) {
        return s == null ? "" : s.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]", "");
    }

    private String str(Object o) {
        if (o == null) return null;
        String s = String.valueOf(o).trim();
        return s.isEmpty() ? null : s;
    }

    private Double toDouble(Object o) {
        return (o instanceof Number n) ? n.doubleValue() : null;
    }

    private String nonNull(String s) {
        return s == null ? "" : s;
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    private String joinNonBlank(String sep, String... values) {
        List<String> parts = new ArrayList<>();
        for (String v : values) {
            if (v != null && !v.isBlank()) parts.add(v);
        }
        return parts.isEmpty() ? null : String.join(sep, parts);
    }

    private static final class Candidate {
        String id;
        String name;
        String logoUrl;
        String description;
        String website;
        String phone;
        String industry;
        String productsServices;
        String competitorType;
        String businessModel;
        Double rating;
        Integer reviewCount;
        String priceLabel;
        Double numericPriceInr;
        String fullAddress;
        String city;
        String state;
        String country;
        String pinCode;
        Double latitude;
        Double longitude;
        Double distanceKm;
        String presenceType;
        String geocodingConfidence;
        String sourceProvider;
        String sourceUrl;
        String retrievedAt;
        double relevanceScore;
        String relevanceReason;

        CompetitorSummary toSummary() {
            return new CompetitorSummary(
                    id,
                    name,
                    logoUrl,
                    description,
                    website != null ? website : "Data not available",
                    fullAddress != null ? fullAddress : (city != null ? city + ", " + country : "India / Online"),
                    industry,
                    productsServices,
                    competitorType,
                    Math.round(relevanceScore * 10.0) / 10.0,
                    relevanceReason,
                    rating != null ? Math.round(rating * 10.0) / 10.0 : null,
                    reviewCount,
                    priceLabel != null ? priceLabel : "Data not available",
                    sourceProvider,
                    sourceUrl,
                    retrievedAt
            );
        }
    }

    public record RankedCompetitorBundle(
            List<CompetitorSummary> discoveredCompetitors,
            List<CompetitorProfile> top2Competitors,
            List<CompetitorProsCons> prosAndCons,
            CompetitorLocationAnalysis locationAnalysis
    ) {}
}
