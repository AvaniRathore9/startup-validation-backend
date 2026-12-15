package com.mycompany.dto.report;

import java.util.List;
import java.util.Map;

public class MarketReportResponse {

    private Long reportId;
    private Long ideaId;
    private String reportTitle;
    private String reportType;
    private String generatedAt;
    private String targetGeography;
    private String status;
    private boolean premiumLocked;
    private String aiProvider;

    // 1. Executive Summary
    private ExecutiveSummary executiveSummary;

    // 2. Market Overview
    private MarketOverview marketOverview;

    // 3. Competitor Discovery
    private List<CompetitorSummary> competitorDiscovery;

    // 4. Top 2 Competitor Detailed Analysis
    private List<CompetitorProfile> topCompetitors;

    // 5. Competitor Location Analysis & Interactive Map
    private CompetitorLocationAnalysis competitorLocationAnalysis;

    // 6. Pros and Cons
    private List<CompetitorProsCons> prosAndCons;

    // 7. Customer Ratings and Reviews
    private CustomerReviewAnalysis customerReviewAnalysis;

    // 8. Feature Comparison
    private List<ComparisonRow> featureComparison;

    // 9. Pricing Analysis
    private PricingAnalysis pricingAnalysis;

    // 10. Market Gaps and Opportunities
    private List<MarketOpportunityItem> marketOpportunities;

    // 11. SWOT Analysis (AI-Assisted)
    private SwotAnalysis swotAnalysis;

    // 12. Startup Recommendations
    private StartupRecommendations recommendations;

    // 13. Final Market Opportunity Assessment
    private FinalAssessment finalAssessment;

    // 14. Sources and References
    private List<SourceReference> sourcesAndReferences;

    public Long getReportId() { return reportId; }
    public void setReportId(Long reportId) { this.reportId = reportId; }
    public boolean isPremiumLocked() { return premiumLocked; }
    public void setPremiumLocked(boolean premiumLocked) { this.premiumLocked = premiumLocked; }
    public String getAiProvider() { return aiProvider; }
    public void setAiProvider(String aiProvider) { this.aiProvider = aiProvider; }
    public Long getIdeaId() { return ideaId; }
    public void setIdeaId(Long ideaId) { this.ideaId = ideaId; }
    public String getReportTitle() { return reportTitle; }
    public void setReportTitle(String reportTitle) { this.reportTitle = reportTitle; }
    public String getReportType() { return reportType; }
    public void setReportType(String reportType) { this.reportType = reportType; }
    public String getGeneratedAt() { return generatedAt; }
    public void setGeneratedAt(String generatedAt) { this.generatedAt = generatedAt; }
    public String getTargetGeography() { return targetGeography; }
    public void setTargetGeography(String targetGeography) { this.targetGeography = targetGeography; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public ExecutiveSummary getExecutiveSummary() { return executiveSummary; }
    public void setExecutiveSummary(ExecutiveSummary executiveSummary) { this.executiveSummary = executiveSummary; }
    public MarketOverview getMarketOverview() { return marketOverview; }
    public void setMarketOverview(MarketOverview marketOverview) { this.marketOverview = marketOverview; }
    public List<CompetitorSummary> getCompetitorDiscovery() { return competitorDiscovery; }
    public void setCompetitorDiscovery(List<CompetitorSummary> competitorDiscovery) { this.competitorDiscovery = competitorDiscovery; }
    public List<CompetitorProfile> getTopCompetitors() { return topCompetitors; }
    public void setTopCompetitors(List<CompetitorProfile> topCompetitors) { this.topCompetitors = topCompetitors; }
    public CompetitorLocationAnalysis getCompetitorLocationAnalysis() { return competitorLocationAnalysis; }
    public void setCompetitorLocationAnalysis(CompetitorLocationAnalysis competitorLocationAnalysis) { this.competitorLocationAnalysis = competitorLocationAnalysis; }
    public List<CompetitorProsCons> getProsAndCons() { return prosAndCons; }
    public void setProsAndCons(List<CompetitorProsCons> prosAndCons) { this.prosAndCons = prosAndCons; }
    public CustomerReviewAnalysis getCustomerReviewAnalysis() { return customerReviewAnalysis; }
    public void setCustomerReviewAnalysis(CustomerReviewAnalysis customerReviewAnalysis) { this.customerReviewAnalysis = customerReviewAnalysis; }
    public List<ComparisonRow> getFeatureComparison() { return featureComparison; }
    public void setFeatureComparison(List<ComparisonRow> featureComparison) { this.featureComparison = featureComparison; }
    public PricingAnalysis getPricingAnalysis() { return pricingAnalysis; }
    public void setPricingAnalysis(PricingAnalysis pricingAnalysis) { this.pricingAnalysis = pricingAnalysis; }
    public List<MarketOpportunityItem> getMarketOpportunities() { return marketOpportunities; }
    public void setMarketOpportunities(List<MarketOpportunityItem> marketOpportunities) { this.marketOpportunities = marketOpportunities; }
    public SwotAnalysis getSwotAnalysis() { return swotAnalysis; }
    public void setSwotAnalysis(SwotAnalysis swotAnalysis) { this.swotAnalysis = swotAnalysis; }
    public StartupRecommendations getRecommendations() { return recommendations; }
    public void setRecommendations(StartupRecommendations recommendations) { this.recommendations = recommendations; }
    public FinalAssessment getFinalAssessment() { return finalAssessment; }
    public void setFinalAssessment(FinalAssessment finalAssessment) { this.finalAssessment = finalAssessment; }
    public List<SourceReference> getSourcesAndReferences() { return sourcesAndReferences; }
    public void setSourcesAndReferences(List<SourceReference> sourcesAndReferences) { this.sourcesAndReferences = sourcesAndReferences; }

    public record ExecutiveSummary(
            String ideaName,
            String category,
            String businessDescription,
            String targetCustomers,
            String targetGeography,
            String mainProblem,
            String proposedSolution,
            String overallSummary,
            List<String> keyFindings
    ) {}

    public record MarketOverview(
            String industryOverview,
            String marketDemand,
            String customerNeeds,
            String marketTrends,
            String targetAudience,
            String localMarketInfo,
            String nationalMarketInfo,
            String marketOpportunitiesSummary,
            String potentialChallenges,
            String dataAvailabilityNote
    ) {}

    public record CompetitorSummary(
            String id,
            String name,
            String logoUrl,
            String description,
            String website,
            String location,
            String industry,
            String mainProductsServices,
            String competitorType,
            Double relevanceScore,
            String relevanceReason,
            Double rating,
            Integer reviewCount,
            String priceLabel,
            String sourceProvider,
            String sourceUrl,
            String retrievedAt
    ) {}

    public record CompetitorProfile(
            int rank,
            String name,
            String logoUrl,
            String website,
            String description,
            String industry,
            String headquartersOrLocation,
            String targetAudience,
            String mainProductsServices,
            String businessModel,
            PricingDetails pricing,
            RatingDetails ratings,
            List<EvidencePoint> verifiedStrengths,
            List<EvidencePoint> verifiedWeaknesses,
            String aiAssessmentNote,
            String sourceProvider,
            String sourceUrl,
            String retrievedAt
    ) {}

    public record PricingDetails(
            String freePlanAvailable,
            String basicPlan,
            String premiumPlan,
            String subscriptionPrice,
            String additionalCharges,
            String pricingSource,
            Double numericMonthlyPriceInr
    ) {}

    public record RatingDetails(
            Double averageRating,
            Integer reviewCount,
            String ratingDisplay,
            String ratingSource,
            String retrievedDate,
            String customerFeedbackSummary
    ) {}

    public record EvidencePoint(
            String point,
            String basisType,
            String evidenceDetail,
            String sourceUrl
    ) {}

    public record CompetitorLocationAnalysis(
            TargetMarketLocation targetMarket,
            List<CompetitorLocationDetail> topCompetitorLocations,
            List<MapMarkerPoint> mapMarkers,
            List<LocationDensityMetric> areaDensity,
            List<String> localComparisonInsights,
            List<String> locationOpportunities,
            String reliabilityCaveat
    ) {}

    public record TargetMarketLocation(
            String displayName,
            String city,
            String state,
            String country,
            String pinCode,
            Double latitude,
            Double longitude,
            Integer radiusKm,
            String geocodingStatus,
            String sourceName,
            String sourceUrl
    ) {}

    public record CompetitorLocationDetail(
            String name,
            String rankLabel,
            String fullAddress,
            String city,
            String state,
            String country,
            String pinCode,
            Double latitude,
            Double longitude,
            Double distanceFromTargetKm,
            String headquartersLocation,
            String branchLocations,
            String website,
            String phone,
            String citiesCovered,
            String statesCovered,
            String presenceType,
            String expansionNote,
            String dataSource,
            String sourceUrl,
            String retrievedAt,
            String geocodingConfidence
    ) {}

    public record MapMarkerPoint(
            String id,
            String roleType,
            String label,
            String name,
            String address,
            String category,
            String ratingDisplay,
            String website,
            String sourceUrl,
            Double latitude,
            Double longitude,
            Double distanceKm
    ) {}

    public record LocationDensityMetric(
            String areaName,
            long businessCount,
            String densityLevel
    ) {}

    public record CompetitorProsCons(
            String competitorName,
            List<EvidencePoint> pros,
            List<EvidencePoint> cons
    ) {}

    public record CustomerReviewAnalysis(
            String dataStatusNote,
            List<String> positiveThemes,
            List<String> negativeThemes,
            List<String> commonComplaints,
            List<String> appreciatedFeatures,
            List<String> customerExpectations,
            List<String> unmetNeeds,
            List<ReviewEvidenceItem> supportingEvidence
    ) {}

    public record ReviewEvidenceItem(
            String title,
            String snippet,
            String provider,
            String sourceUrl,
            String publishedAt
    ) {}

    public record ComparisonRow(
            String dimension,
            String competitor1Value,
            String competitor2Value,
            String startupIdeaValue
    ) {}

    public record PricingAnalysis(
            String summaryNote,
            String freeVsPaidComparison,
            List<PricingTierRow> rows,
            boolean sufficientChartData,
            List<Map<String, Object>> chartData
    ) {}

    public record PricingTierRow(
            String entityName,
            String freePlan,
            String entryPrice,
            String premiumPrice,
            String subscriptionModel,
            String valueOffered,
            String sourceName
    ) {}

    public record MarketOpportunityItem(
            String title,
            String opportunityDescription,
            String supportingEvidence,
            String affectedCompetitors,
            String customerBenefit,
            String suggestedSolution
    ) {}

    public record SwotAnalysis(
            String label,
            List<String> strengths,
            List<String> weaknesses,
            List<String> opportunities,
            List<String> threats
    ) {}

    public record StartupRecommendations(
            String suggestedTargetAudience,
            List<String> recommendedFeatures,
            String possiblePricingStrategy,
            String businessDifferentiation,
            List<String> marketingOpportunities,
            List<String> importantRisks,
            List<String> validateNextSteps
    ) {}

    public record FinalAssessment(
            String marketAttractiveness,
            String competitiveIntensity,
            String differentiationPotential,
            String customerDemandEvidence,
            List<String> mainRisks,
            String overallRecommendation,
            Integer opportunityScore,
            String scoreMethodology,
            String analyticalDisclaimer
    ) {}

    public record SourceReference(
            String provider,
            String title,
            String dataType,
            String availability,
            String attribution,
            String url,
            String retrievedAt
    ) {}
}
