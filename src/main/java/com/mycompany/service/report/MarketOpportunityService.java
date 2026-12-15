package com.mycompany.service.report;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.mycompany.dto.report.MarketReportResponse.ComparisonRow;
import com.mycompany.dto.report.MarketReportResponse.CompetitorLocationAnalysis;
import com.mycompany.dto.report.MarketReportResponse.CompetitorProfile;
import com.mycompany.dto.report.MarketReportResponse.CompetitorSummary;
import com.mycompany.dto.report.MarketReportResponse.ExecutiveSummary;
import com.mycompany.dto.report.MarketReportResponse.MarketOverview;
import com.mycompany.dto.report.MarketReportResponse.MarketOpportunityItem;
import com.mycompany.dto.report.MarketReportResponse.PricingAnalysis;
import com.mycompany.dto.report.MarketReportResponse.PricingTierRow;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Service
public class MarketOpportunityService {

    public ExecutiveSummary buildExecutiveSummary(
            String ideaName,
            String category,
            String description,
            String problem,
            String targetCustomers,
            LocationResponse targetLocation,
            List<CompetitorSummary> competitors,
            List<CompetitorProfile> top2,
            List<UnifiedResearchResultDto> researchItems) {

        String geo = targetLocation != null && targetLocation.getDisplayName() != null
                ? targetLocation.getDisplayName() : "India";

        String solutionSummary = description != null && !description.isBlank()
                ? description
                : "Digital/local venture in the " + category + " category.";

        String overallSummary = String.format(
                "Evaluated '%s' (%s) for %s. Retrieved %d live/cached research findings across integrated providers and identified %d relevant competitors (including %d mapped Indian businesses/apps).",
                ideaName, category, geo, researchItems.size(), competitors.size(),
                top2.size());

        List<String> keyFindings = new ArrayList<>();
        keyFindings.add("Discovered " + competitors.size() + " relevant digital and/or local Indian competitors.");
        if (!top2.isEmpty()) {
            CompetitorProfile c1 = top2.get(0);
            keyFindings.add("Top matched competitor: " + c1.name() + " (" + c1.industry()
                    + ", Rating: " + (c1.ratings() != null ? c1.ratings().ratingDisplay() : "Rating unavailable") + ").");
        }
        if (top2.size() >= 2) {
            CompetitorProfile c2 = top2.get(1);
            keyFindings.add("Second matched competitor: " + c2.name() + " (" + c2.industry()
                    + ", Rating: " + (c2.ratings() != null ? c2.ratings().ratingDisplay() : "Rating unavailable") + ").");
        }
        long wikiCount = researchItems.stream().filter(i -> "WIKIPEDIA".equals(i.getProvider())).count();
        long studyCount = researchItems.stream().filter(i -> "OPENALEX".equals(i.getProvider())).count();
        keyFindings.add("Industry context backed by " + wikiCount + " encyclopedia reference(s) and " + studyCount + " research publication(s).");

        return new ExecutiveSummary(
                ideaName,
                category,
                description,
                nonBlank(targetCustomers, "Indian consumers & local businesses in " + category),
                geo,
                nonBlank(problem, "Not explicitly specified by founder; infer customer friction from market discussions."),
                solutionSummary,
                overallSummary,
                keyFindings
        );
    }

    public MarketOverview buildMarketOverview(
            String category,
            String targetCustomers,
            LocationResponse targetLocation,
            List<UnifiedResearchResultDto> researchItems,
            CompetitorLocationAnalysis locationAnalysis) {

        List<String> wikiSnippets = researchItems.stream()
                .filter(i -> "WIKIPEDIA".equals(i.getProvider()) && i.getDescription() != null)
                .map(i -> i.getTitle() + ": " + i.getDescription())
                .limit(2)
                .toList();

        List<String> openAlexTitles = researchItems.stream()
                .filter(i -> "OPENALEX".equals(i.getProvider()) && i.getTitle() != null)
                .map(UnifiedResearchResultDto::getTitle)
                .limit(2)
                .toList();

        List<String> hnTitles = researchItems.stream()
                .filter(i -> "HACKER_NEWS".equals(i.getProvider()) && i.getTitle() != null)
                .map(UnifiedResearchResultDto::getTitle)
                .limit(2)
                .toList();

        String industryOverview = !wikiSnippets.isEmpty()
                ? String.join(" | ", wikiSnippets)
                : "Data not available from public encyclopedia search for this query.";

        String marketDemand = !hnTitles.isEmpty()
                ? "Active startup & product interest reflected in public discussions: " + String.join("; ", hnTitles)
                + ". Verified market-size/CAGR numbers are not provided by free open APIs (Data not available)."
                : "Verified demand volume / revenue data is not available from free public APIs.";

        String marketTrends = !openAlexTitles.isEmpty()
                ? "Recent academic & industry research themes: " + String.join("; ", openAlexTitles)
                : "Academic/industry trend studies unavailable for exact query.";

        String cityLabel = targetLocation != null && targetLocation.getCity() != null
                ? targetLocation.getCity() : "Target City";
        int markerCount = locationAnalysis != null && locationAnalysis.mapMarkers() != null
                ? locationAnalysis.mapMarkers().size() : 0;

        String localMarketInfo = String.format(
                "Resolved %s (%s). Mapped %d coordinate-verified market/competitor pins inside the configured radius.",
                cityLabel,
                targetLocation != null && targetLocation.getState() != null ? targetLocation.getState() : "India",
                markerCount);

        String nationalMarketInfo = "India-wide digital competition detected via Indian App Store / web listings. Verified national market share % for private firms is unavailable (Data not available).";

        return new MarketOverview(
                industryOverview,
                marketDemand,
                nonBlank(targetCustomers, "Convenience, transparent pricing, and dependable local service quality in India."),
                marketTrends,
                nonBlank(targetCustomers, "Urban and semi-urban customers across India (" + category + ")."),
                localMarketInfo,
                nationalMarketInfo,
                "Gap between nationwide app platforms (which lack hyperlocal touch) and local shops (many lacking websites/phone listings).",
                "Free public APIs do not expose private startup unit economics, retention curves, or audited revenue.",
                "Verified source facts are shown verbatim; missing macroeconomic figures are marked 'Data not available'."
        );
    }

    public List<ComparisonRow> buildComparisonTable(
            String ideaName,
            String category,
            String targetCustomers,
            String businessModel,
            LocationResponse targetLocation,
            List<CompetitorProfile> top2) {

        CompetitorProfile c1 = top2.size() >= 1 ? top2.get(0) : null;
        CompetitorProfile c2 = top2.size() >= 2 ? top2.get(1) : null;

        List<ComparisonRow> rows = new ArrayList<>();
        rows.add(new ComparisonRow(
                "Products / Services",
                c1 != null ? c1.mainProductsServices() : "Data not available",
                c2 != null ? c2.mainProductsServices() : "Data not available",
                ideaName + " (" + category + ")"
        ));
        rows.add(new ComparisonRow(
                "Pricing",
                c1 != null && c1.pricing() != null ? c1.pricing().subscriptionPrice() : "Unknown",
                c2 != null && c2.pricing() != null ? c2.pricing().subscriptionPrice() : "Unknown",
                nonBlank(businessModel, "To be validated (transparent INR tiers recommended)")
        ));
        rows.add(new ComparisonRow(
                "Key Focus / Features",
                c1 != null ? truncate(c1.description(), 95) : "Data not available",
                c2 != null ? truncate(c2.description(), 95) : "Data not available",
                "Targeted differentiation solving identified competitor gaps"
        ));
        rows.add(new ComparisonRow(
                "Target Customers",
                c1 != null ? c1.targetAudience() : "Unknown",
                c2 != null ? c2.targetAudience() : "Unknown",
                nonBlank(targetCustomers, "Underserved local & digital Indian customers")
        ));
        rows.add(new ComparisonRow(
                "Business Model",
                c1 != null ? c1.businessModel() : "Unknown",
                c2 != null ? c2.businessModel() : "Unknown",
                nonBlank(businessModel, "To be defined")
        ));
        rows.add(new ComparisonRow(
                "Customer Ratings",
                c1 != null && c1.ratings() != null ? c1.ratings().ratingDisplay() : "Rating unavailable",
                c2 != null && c2.ratings() != null ? c2.ratings().ratingDisplay() : "Rating unavailable",
                "Pre-launch (validate with beta users)"
        ));
        rows.add(new ComparisonRow(
                "Online Presence",
                c1 != null && !"Data not available".equals(c1.website()) ? "Active URL / Store Listing" : "Website not listed",
                c2 != null && !"Data not available".equals(c2.website()) ? "Active URL / Store Listing" : "Website not listed",
                "Planned Digital + Web Presence"
        ));
        rows.add(new ComparisonRow(
                "Service Coverage",
                c1 != null ? c1.headquartersOrLocation() : "Unknown",
                c2 != null ? c2.headquartersOrLocation() : "Unknown",
                targetLocation != null && targetLocation.getCity() != null ? targetLocation.getCity() + ", India" : "India"
        ));
        rows.add(new ComparisonRow(
                "Main Strengths",
                c1 != null && !c1.verifiedStrengths().isEmpty() ? c1.verifiedStrengths().get(0).point() : "Unknown",
                c2 != null && !c2.verifiedStrengths().isEmpty() ? c2.verifiedStrengths().get(0).point() : "Unknown",
                "Agility & focus on localized pain points"
        ));
        rows.add(new ComparisonRow(
                "Main Weaknesses",
                c1 != null && !c1.verifiedWeaknesses().isEmpty() ? c1.verifiedWeaknesses().get(0).point() : "Unknown",
                c2 != null && !c2.verifiedWeaknesses().isEmpty() ? c2.verifiedWeaknesses().get(0).point() : "Unknown",
                "Zero existing brand trust & unvalidated demand"
        ));
        return rows;
    }

    public PricingAnalysis buildPricingAnalysis(
            String ideaName,
            String businessModel,
            List<CompetitorProfile> top2) {

        List<PricingTierRow> rows = new ArrayList<>();
        List<Map<String, Object>> chartData = new ArrayList<>();
        long freeCount = 0;
        long paidCount = 0;

        for (CompetitorProfile comp : top2) {
            if (comp.pricing() == null) continue;
            rows.add(new PricingTierRow(
                    comp.name(),
                    comp.pricing().freePlanAvailable(),
                    comp.pricing().basicPlan(),
                    comp.pricing().premiumPlan(),
                    comp.businessModel(),
                    comp.industry(),
                    comp.pricing().pricingSource()
            ));
            if (comp.pricing().freePlanAvailable() != null && comp.pricing().freePlanAvailable().startsWith("Yes")) {
                freeCount++;
            } else if (comp.pricing().numericMonthlyPriceInr() != null && comp.pricing().numericMonthlyPriceInr() > 0) {
                paidCount++;
            }
            if (comp.pricing().numericMonthlyPriceInr() != null) {
                Map<String, Object> pt = new LinkedHashMap<>();
                pt.put("name", truncate(comp.name(), 18));
                pt.put("priceInr", comp.pricing().numericMonthlyPriceInr());
                chartData.add(pt);
            }
        }

        rows.add(new PricingTierRow(
                ideaName + " (Proposed)",
                "Recommended (Free trial or freemium tier)",
                nonBlank(businessModel, "Entry INR tier (to validate with customers)"),
                "Data not available",
                nonBlank(businessModel, "SaaS / Marketplace / Hybrid"),
                "Differentiated local & UX value",
                "Founder Input / Strategy"
        ));

        String freeVsPaid = String.format(
                "Among top competitors: %d offer free upfront access, %d list paid upfront pricing, remaining listings omit public pricing.",
                freeCount, paidCount);

        boolean hasSufficientChart = chartData.size() >= 1;
        String summaryNote = hasSufficientChart
                ? "Numeric listing prices normalized to INR where disclosed by source APIs (excluding undisclosed in-app subscription tiers)."
                : "Insufficient numeric pricing data from public sources to render a quantitative price chart (no prices were invented).";

        return new PricingAnalysis(summaryNote, freeVsPaid, rows, hasSufficientChart, chartData);
    }

    public List<MarketOpportunityItem> buildMarketOpportunities(
            String ideaName,
            List<CompetitorProfile> top2,
            CompetitorLocationAnalysis locationAnalysis,
            List<UnifiedResearchResultDto> researchItems) {

        List<MarketOpportunityItem> list = new ArrayList<>();

        long missingWebsiteCount = top2.stream()
                .filter(c -> "Data not available".equals(c.website()))
                .count();
        if (missingWebsiteCount > 0 || (locationAnalysis != null && !locationAnalysis.topCompetitorLocations().isEmpty())) {
            list.add(new MarketOpportunityItem(
                    "Digital Storefront & Online Discovery Gap",
                    "Local businesses discovered in India frequently omit public websites or phone numbers, creating friction for mobile-first buyers.",
                    missingWebsiteCount + " of top competitors lack a listed official website in retrieved directory records.",
                    top2.stream().map(CompetitorProfile::name).reduce((a, b) -> a + ", " + b).orElse("Local competitors"),
                    "Instant online catalog browsing, transparent service availability, and reliable contact.",
                    "Provide a fast digital storefront and verified contact/availability experience in " + ideaName + "."
            ));
        }

        boolean hasStackOverflowPain = researchItems.stream().anyMatch(i -> "STACK_EXCHANGE".equals(i.getProvider()) || "HACKER_NEWS".equals(i.getProvider()));
        if (hasStackOverflowPain) {
            list.add(new MarketOpportunityItem(
                    "Technical & Workflow Reliability Differentiation",
                    "Community threads reflect recurring operational, reliability, and integration pain points in existing tools.",
                    "Observed in Hacker News & Stack Exchange queries returned for this sector.",
                    "Digital / App competitors",
                    "Simpler onboarding, fewer errors, and transparent pricing.",
                    "Prioritize reliability, transparent INR pricing, and low-friction onboarding before scaling features."
            ));
        }

        list.add(new MarketOpportunityItem(
                "Hyperlocal Indian Execution vs National Generic Apps",
                "National mobile apps often lack neighborhood-level adaptation, while street-level shops lack digital convenience.",
                "Co-occurrence of pan-India App Store listings and un-digitized local OpenStreetMap businesses.",
                top2.stream().map(CompetitorProfile::name).reduce((a, b) -> a + ", " + b).orElse("Category incumbents"),
                "Combines trusted neighborhood delivery/service with modern app convenience.",
                "Start with a tightly focused single-city pilot in "
                        + (locationAnalysis != null && locationAnalysis.targetMarket() != null ? locationAnalysis.targetMarket().city() : "target city")
                        + " before expanding."
        ));

        return list;
    }

    private String nonBlank(String val, String fallback) {
        return (val != null && !val.isBlank()) ? val.trim() : fallback;
    }

    private String truncate(String s, int max) {
        if (s == null) return "Data not available";
        return s.length() <= max ? s : s.substring(0, max) + "...";
    }
}
