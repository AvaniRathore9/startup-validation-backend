package com.mycompany.service.report;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CompletableFuture;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.ValidationReportRepository;
import com.mycompany.dto.report.MarketReportRequest;
import com.mycompany.dto.report.MarketReportResponse;
import com.mycompany.dto.report.MarketReportResponse.SourceReference;
import com.mycompany.entity.StartupIdea;
import com.mycompany.entity.User;
import com.mycompany.entity.ValidationReport;
import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.MarketResearchSearchResponse;
import com.mycompany.marketresearch.dto.NearbyBusinessResponse;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;
import com.mycompany.marketresearch.service.BusinessDiscoveryService;
import com.mycompany.marketresearch.service.GeocodingService;
import com.mycompany.marketresearch.service.MarketResearchService;
import com.mycompany.service.NotificationService;

import tools.jackson.databind.ObjectMapper;

@Service
public class MarketReportService {

    private static final Logger log = LoggerFactory.getLogger(MarketReportService.class);

    private final ValidationReportRepository reportRepository;
    private final StartupIdeaRepository ideaRepository;
    private final MarketResearchService marketResearchService;
    private final BusinessDiscoveryService businessDiscoveryService;
    private final GeocodingService geocodingService;
    private final CompetitorRankingService competitorRankingService;
    private final CustomerReviewAnalysisService reviewAnalysisService;
    private final MarketOpportunityService opportunityService;
    private final SwotAnalysisService swotAnalysisService;
    private final MarketReportPdfService pdfService;
    private final NotificationService notificationService;
    private final ObjectMapper objectMapper;

    @Autowired(required = false)
    private GeminiAnalysisService geminiAnalysisService;

    public MarketReportService(ValidationReportRepository reportRepository,
                               StartupIdeaRepository ideaRepository,
                               MarketResearchService marketResearchService,
                               BusinessDiscoveryService businessDiscoveryService,
                               GeocodingService geocodingService,
                               CompetitorRankingService competitorRankingService,
                               CustomerReviewAnalysisService reviewAnalysisService,
                               MarketOpportunityService opportunityService,
                               SwotAnalysisService swotAnalysisService,
                               MarketReportPdfService pdfService,
                               NotificationService notificationService,
                               ObjectMapper objectMapper) {
        this.reportRepository = reportRepository;
        this.ideaRepository = ideaRepository;
        this.marketResearchService = marketResearchService;
        this.businessDiscoveryService = businessDiscoveryService;
        this.geocodingService = geocodingService;
        this.competitorRankingService = competitorRankingService;
        this.reviewAnalysisService = reviewAnalysisService;
        this.opportunityService = opportunityService;
        this.swotAnalysisService = swotAnalysisService;
        this.pdfService = pdfService;
        this.notificationService = notificationService;
        this.objectMapper = objectMapper;
    }

    public MarketReportResponse generateReport(User user, MarketReportRequest request) {
        StartupIdea idea = null;
        if (request != null && request.getIdeaId() != null) {
            idea = ideaRepository.findByIdAndUserId(request.getIdeaId(), user.getId())
                    .orElseThrow(() -> new IllegalArgumentException("Selected startup idea not found"));
        }

        String ideaName = firstNonBlank(
                request != null ? request.getIdeaName() : null,
                idea != null ? idea.getName() : null,
                "FirstCheck Market Evaluation"
        );
        String category = firstNonBlank(
                request != null ? request.getCategory() : null,
                idea != null ? idea.getCategory() : null,
                "Startup / Digital Venture"
        );
        String description = firstNonBlank(
                request != null ? request.getDescription() : null,
                idea != null ? idea.getDescription() : null,
                "Market evaluation for " + ideaName
        );
        String problem = firstNonBlank(
                request != null ? request.getProblem() : null,
                idea != null ? idea.getProblem() : null,
                null
        );
        String targetCustomers = firstNonBlank(
                request != null ? request.getTargetCustomers() : null,
                idea != null ? idea.getAudience() : null,
                null
        );
        String businessModel = firstNonBlank(
                request != null ? request.getBusinessModel() : null,
                idea != null ? idea.getBusinessModel() : null,
                null
        );
        String targetCity = firstNonBlank(
                request != null ? request.getTargetCity() : null,
                idea != null ? extractCity(idea.getLocation()) : null,
                "Jaipur"
        );
        int radiusKm = (request != null && request.getRadiusKm() != null) ? request.getRadiusKm() : 2;
        String reportType = firstNonBlank(
                request != null ? request.getReportType() : null,
                "Market & Competitor Intelligence"
        );
        String reportTitle = firstNonBlank(
                request != null ? request.getTitle() : null,
                ideaName + " — " + reportType
        );

        List<String> keywords = new ArrayList<>();
        if (request != null && request.getKeywords() != null) {
            request.getKeywords().stream().filter(k -> k != null && !k.isBlank()).forEach(keywords::add);
        }
        if (keywords.isEmpty()) {
            keywords.add(category);
            keywords.add("India");
        }

        // 1. Resolve target market location safely (Nominatim + India guard)
        LocationRequest locReq = new LocationRequest();
        if (request != null && request.getLatitude() != null && request.getLongitude() != null) {
            locReq.setLatitude(request.getLatitude());
            locReq.setLongitude(request.getLongitude());
        } else if (idea != null && idea.getLatitude() != null && idea.getLongitude() != null) {
            locReq.setLatitude(idea.getLatitude());
            locReq.setLongitude(idea.getLongitude());
        } else {
            if (idea != null && idea.getPinCode() != null && !idea.getPinCode().isBlank()) {
                locReq.setPinCode(idea.getPinCode().trim());
            }
            locReq.setCity(targetCity);
            locReq.setCountry("India");
        }
        locReq.setRadiusKm(radiusKm);

        LocationResponse resolvedLocation = null;
        try {
            resolvedLocation = geocodingService.resolveLocation(locReq);
        } catch (Exception ex) {
            log.warn("Geocoding fallback during report generation for '{}': {}", targetCity, ex.getMessage());
        }

        // 2 & 3. Run web/app research and local business discovery in parallel
        MarketResearchSearchRequest mrReq = new MarketResearchSearchRequest();
        mrReq.setIdea(ideaName);
        mrReq.setKeywords(keywords);
        mrReq.setCountry("IN");
        mrReq.setSources(null);
        mrReq.setMaxResultsPerProvider(5);

        LocationRequest discoveryReq = new LocationRequest();
        if (resolvedLocation != null && resolvedLocation.getLatitude() != null && resolvedLocation.getLongitude() != null) {
            discoveryReq.setLatitude(resolvedLocation.getLatitude());
            discoveryReq.setLongitude(resolvedLocation.getLongitude());
        } else {
            discoveryReq.setLatitude(locReq.getLatitude());
            discoveryReq.setLongitude(locReq.getLongitude());
            discoveryReq.setCity(locReq.getCity());
            discoveryReq.setCountry(locReq.getCountry());
        }
        discoveryReq.setRadiusKm(radiusKm);

        CompletableFuture<List<UnifiedResearchResultDto>> mrFuture = CompletableFuture.supplyAsync(() -> {
            List<UnifiedResearchResultDto> itemsOut = new ArrayList<>();
            try {
                MarketResearchSearchResponse mrResp = marketResearchService.search(mrReq);
                if (mrResp != null && mrResp.getProviderResults() != null) {
                    mrResp.getProviderResults().values().forEach(items -> {
                        for (UnifiedResearchResultDto it : items) {
                            if (it.getTitle() != null) it.setTitle(HtmlUtils.htmlUnescape(it.getTitle()));
                            if (it.getDescription() != null) it.setDescription(HtmlUtils.htmlUnescape(it.getDescription()));
                            itemsOut.add(it);
                        }
                    });
                }
            } catch (Exception ex) {
                log.warn("MarketResearchService fallback during report generation: {}", ex.getMessage());
            }
            return itemsOut;
        });

        CompletableFuture<List<BusinessSummaryDto>> bizFuture = CompletableFuture.supplyAsync(() -> {
            List<BusinessSummaryDto> bizOut = new ArrayList<>();
            try {
                String mappedOsmCategory = mapToOsmCategory(ideaName, category);
                NearbyBusinessResponse nearby = businessDiscoveryService.discoverNearbyBusinesses(discoveryReq, mappedOsmCategory, 0, 25);
                if (nearby != null && nearby.getBusinesses() != null) {
                    bizOut.addAll(nearby.getBusinesses());
                }
                if (bizOut.isEmpty() && mappedOsmCategory != null) {
                    NearbyBusinessResponse allNearby = businessDiscoveryService.discoverNearbyBusinesses(discoveryReq, null, 0, 20);
                    if (allNearby != null && allNearby.getBusinesses() != null) {
                        bizOut.addAll(allNearby.getBusinesses());
                    }
                }
            } catch (Exception ex) {
                log.warn("BusinessDiscovery fallback during report generation: {}", ex.getMessage());
                try {
                    bizOut.addAll(businessDiscoveryService.listSavedBusinesses(targetCity, null));
                } catch (Exception ignored) {
                    // Leave empty gracefully
                }
            }
            return bizOut;
        });

        CompletableFuture.allOf(mrFuture, bizFuture).join();
        List<UnifiedResearchResultDto> researchItems = mrFuture.join();
        List<BusinessSummaryDto> localBusinesses = bizFuture.join();

        // 4. Rank & analyze competitors, location, reviews, opportunities, SWOT
        var ranked = competitorRankingService.rankAndBuild(
                ideaName, category, description, targetCustomers, keywords,
                researchItems, localBusinesses, resolvedLocation);

        var reviews = reviewAnalysisService.analyze(researchItems, ranked.top2Competitors());
        var execSummary = opportunityService.buildExecutiveSummary(
                ideaName, category, description, problem, targetCustomers, resolvedLocation,
                ranked.discoveredCompetitors(), ranked.top2Competitors(), researchItems);
        var marketOverview = opportunityService.buildMarketOverview(
                category, targetCustomers, resolvedLocation, researchItems, ranked.locationAnalysis());
        var comparison = opportunityService.buildComparisonTable(
                ideaName, category, targetCustomers, businessModel, resolvedLocation, ranked.top2Competitors());
        var pricing = opportunityService.buildPricingAnalysis(ideaName, businessModel, ranked.top2Competitors());
        var opportunities = opportunityService.buildMarketOpportunities(
                ideaName, ranked.top2Competitors(), ranked.locationAnalysis(), researchItems);
        var swot = swotAnalysisService.buildSwot(
                ideaName, category, resolvedLocation, ranked.discoveredCompetitors(), ranked.top2Competitors());
        if (geminiAnalysisService != null) {
            swot = geminiAnalysisService.enhanceSwotIfConfigured(
                    ideaName,
                    category,
                    resolvedLocation != null && resolvedLocation.getDisplayName() != null
                            ? resolvedLocation.getDisplayName() : targetCity + ", India",
                    ranked.discoveredCompetitors().size(),
                    swot);
        }
        var recommendations = swotAnalysisService.buildRecommendations(
                ideaName, category, targetCustomers, resolvedLocation, opportunities);
        var finalAssessment = swotAnalysisService.buildFinalAssessment(
                category, resolvedLocation, ranked.discoveredCompetitors(), ranked.top2Competitors(), researchItems);

        List<SourceReference> references = buildReferences(researchItems, localBusinesses, resolvedLocation);

        LocalDateTime now = LocalDateTime.now();
        MarketReportResponse response = new MarketReportResponse();
        response.setIdeaId(idea != null ? idea.getId() : null);
        response.setReportTitle(reportTitle);
        response.setReportType(reportType);
        response.setGeneratedAt(now.toString());
        response.setTargetGeography(resolvedLocation != null && resolvedLocation.getDisplayName() != null
                ? resolvedLocation.getDisplayName() : targetCity + ", India");
        response.setStatus("Completed");
        response.setAiProvider(geminiAnalysisService != null
                ? geminiAnalysisService.getActiveProviderLabel()
                : "RULE_BASED_FALLBACK");
        response.setExecutiveSummary(execSummary);
        response.setMarketOverview(marketOverview);
        response.setCompetitorDiscovery(ranked.discoveredCompetitors());
        response.setTopCompetitors(ranked.top2Competitors());
        response.setCompetitorLocationAnalysis(ranked.locationAnalysis());
        response.setProsAndCons(ranked.prosAndCons());
        response.setCustomerReviewAnalysis(reviews);
        response.setFeatureComparison(comparison);
        response.setPricingAnalysis(pricing);
        response.setMarketOpportunities(opportunities);
        response.setSwotAnalysis(swot);
        response.setRecommendations(recommendations);
        response.setFinalAssessment(finalAssessment);
        response.setSourcesAndReferences(references);

        // 5. Persist report in MySQL ValidationReport
        ValidationReport entity = new ValidationReport();
        entity.setUser(user);
        entity.setIdeaId(idea != null ? idea.getId() : null);
        entity.setTitle(truncate(reportTitle, 240));
        entity.setReportType(truncate(reportType, 75));
        entity.setSummary(truncate(execSummary.overallSummary(), 1950));
        entity.setResearchResultCount(researchItems.size());
        entity.setCompetitorCount(ranked.discoveredCompetitors().size());
        entity.setTargetCity(truncate(targetCity, 115));
        entity.setOpportunityScore(finalAssessment.opportunityScore());
        entity.setTopCompetitor1(!ranked.top2Competitors().isEmpty() ? truncate(ranked.top2Competitors().get(0).name(), 190) : null);
        entity.setTopCompetitor2(ranked.top2Competitors().size() >= 2 ? truncate(ranked.top2Competitors().get(1).name(), 190) : null);
        entity.setStatus("Completed");
        entity.setCreatedAt(now);

        ValidationReport saved = reportRepository.save(entity);
        response.setReportId(saved.getId());
        saved.setContentJson(writeJsonSafe(response));
        reportRepository.save(saved);

        notificationService.notifyUser(
                user,
                "REPORT_READY",
                "Report Ready: " + reportTitle,
                "Your Market & Competitor Intelligence Report scored " + finalAssessment.opportunityScore() + "/100.",
                "REPORT",
                String.valueOf(saved.getId())
        );

        return response;
    }

    public MarketReportResponse parseReportContent(ValidationReport entity) {
        if (entity.getContentJson() == null || entity.getContentJson().isBlank()) {
            return null;
        }
        try {
            MarketReportResponse parsed = objectMapper.readValue(entity.getContentJson(), MarketReportResponse.class);
            if (parsed.getReportId() == null) {
                parsed.setReportId(entity.getId());
            }
            return parsed;
        } catch (Exception ex) {
            return null;
        }
    }

    public byte[] exportPdf(ValidationReport entity) {
        MarketReportResponse structured = parseReportContent(entity);
        if (structured == null) {
            structured = new MarketReportResponse();
            structured.setReportId(entity.getId());
            structured.setReportTitle(entity.getTitle());
            structured.setReportType(entity.getReportType());
            structured.setGeneratedAt(entity.getCreatedAt() != null ? entity.getCreatedAt().toString() : "");
            structured.setExecutiveSummary(new MarketReportResponse.ExecutiveSummary(
                    entity.getTitle(), "N/A", entity.getSummary(), "N/A", "India",
                    "N/A", "N/A", entity.getSummary(), List.of()
            ));
        }
        return pdfService.generatePdf(structured);
    }

    private List<SourceReference> buildReferences(List<UnifiedResearchResultDto> items,
                                                  List<BusinessSummaryDto> businesses,
                                                  LocationResponse loc) {
        List<SourceReference> refs = new ArrayList<>();
        Set<String> seenUrls = new LinkedHashSet<>();

        if (loc != null && loc.isLocationResolved()) {
            refs.add(new SourceReference(
                    firstNonBlank(loc.getSourceName(), "NOMINATIM_OSM"),
                    "Target Market Geocoding: " + loc.getDisplayName(),
                    "Geocoding / Coordinates",
                    "Verified",
                    firstNonBlank(loc.getAttribution(), "Data © OpenStreetMap contributors (ODbL)"),
                    "https://www.openstreetmap.org/",
                    LocalDateTime.now().toString()
            ));
        }

        for (UnifiedResearchResultDto item : items) {
            if (item.getUrl() != null && seenUrls.add(item.getUrl())) {
                refs.add(new SourceReference(
                        item.getProvider(),
                        item.getTitle(),
                        item.getResultType(),
                        "Retrieved live/cached",
                        item.getProvider() + " Public API",
                        item.getUrl(),
                        item.getRetrievedAt() != null ? item.getRetrievedAt().toString() : ""
                ));
            }
        }

        int bizLimit = 0;
        for (BusinessSummaryDto b : businesses) {
            if (bizLimit >= 10) break;
            if (b.getSourceUrl() != null && seenUrls.add(b.getSourceUrl())) {
                refs.add(new SourceReference(
                        firstNonBlank(b.getSourceName(), "OSM_OVERPASS"),
                        b.getName(),
                        "Local Business Listing",
                        b.getMissingFieldsNote() != null ? "Partial (" + b.getMissingFieldsNote() + ")" : "Verified OSM Node/Way",
                        firstNonBlank(b.getAttribution(), "© OpenStreetMap contributors"),
                        b.getSourceUrl(),
                        b.getRetrievedAt() != null ? b.getRetrievedAt().toString() : ""
                ));
                bizLimit++;
            }
        }
        return refs;
    }

    private String mapToOsmCategory(String ideaName, String category) {
        String text = ((ideaName != null ? ideaName : "") + " " + (category != null ? category : "")).toLowerCase(Locale.ROOT);
        if (text.contains("fitness") || text.contains("gym") || text.contains("yoga") || text.contains("sports")) {
            return "FITNESS_SPORTS";
        }
        if (text.contains("pharmacy") || text.contains("chemist") || text.contains("medicine") || text.contains("diagnostic") || text.contains("lab")) {
            return "PHARMACY_LAB";
        }
        if (text.contains("grocery") || text.contains("kirana") || text.contains("supermarket") || text.contains("mart")) {
            return "GROCERY_SUPERMARKET";
        }
        if (text.contains("food") || text.contains("restaurant") || text.contains("cafe") || text.contains("bakery") || text.contains("tiffin") || text.contains("delivery")) {
            return "RESTAURANT_CAFE";
        }
        if (text.contains("salon") || text.contains("beauty") || text.contains("spa") || text.contains("parlour")) {
            return "SALON_BEAUTY";
        }
        if (text.contains("health") || text.contains("clinic") || text.contains("hospital") || text.contains("doctor")) {
            return "HOSPITAL_CLINIC";
        }
        if (text.contains("edtech") || text.contains("school") || text.contains("college") || text.contains("tutor") || text.contains("coaching")) {
            return "SCHOOL_COLLEGE";
        }
        if (text.contains("fintech") || text.contains("finance") || text.contains("bank") || text.contains("loan") || text.contains("insurance")) {
            return "BANK_ATM";
        }
        if (text.contains("electronic") || text.contains("mobile") || text.contains("computer") || text.contains("repair")) {
            return "ELECTRONICS_IT";
        }
        if (text.contains("ev ") || text.contains("auto") || text.contains("car") || text.contains("bike") || text.contains("fuel")) {
            return "AUTOMOTIVE_EV";
        }
        if (text.contains("saas") || text.contains("software") || text.contains("coworking") || text.contains("ai ") || text.contains("tech")) {
            return "COWORKING_TECH";
        }
        if (text.contains("real estate") || text.contains("property") || text.contains("furniture") || text.contains("home")) {
            return "REAL_ESTATE_HOME";
        }
        if (text.contains("logistics") || text.contains("courier") || text.contains("travel") || text.contains("tourism")) {
            return "LOGISTICS_TRAVEL";
        }
        if (text.contains("hotel") || text.contains("hostel") || text.contains("stay") || text.contains("resort")) {
            return "HOTEL_ACCOMMODATION";
        }
        if (text.contains("pet") || text.contains("vet")) {
            return "PET_VET";
        }
        if (text.contains("cinema") || text.contains("gaming") || text.contains("event") || text.contains("entertainment")) {
            return "ENTERTAINMENT_MEDIA";
        }
        if (text.contains("cloth") || text.contains("fashion") || text.contains("retail") || text.contains("ecommerce") || text.contains("e-commerce")) {
            return "CLOTHING_RETAIL";
        }
        return null;
    }

    private String extractCity(String location) {
        if (location == null || location.isBlank()) return null;
        String[] parts = location.split(",");
        for (int i = parts.length - 1; i >= 0; i--) {
            String part = parts[i].trim();
            if (!part.isEmpty() && !part.toUpperCase(Locale.ROOT).startsWith("PIN")) {
                return part;
            }
        }
        return parts[0].trim();
    }

    private String truncate(String val, int maxLen) {
        if (val == null || val.length() <= maxLen) return val;
        return val.substring(0, maxLen);
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v.trim();
        }
        return null;
    }

    private String writeJsonSafe(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception ex) {
            return "{}";
        }
    }
}
