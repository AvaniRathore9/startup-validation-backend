package com.mycompany.service.report;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.mycompany.dto.report.MarketReportResponse.CompetitorProfile;
import com.mycompany.dto.report.MarketReportResponse.CompetitorSummary;
import com.mycompany.dto.report.MarketReportResponse.FinalAssessment;
import com.mycompany.dto.report.MarketReportResponse.MarketOpportunityItem;
import com.mycompany.dto.report.MarketReportResponse.StartupRecommendations;
import com.mycompany.dto.report.MarketReportResponse.SwotAnalysis;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

@Service
public class SwotAnalysisService {

    public SwotAnalysis buildSwot(
            String ideaName,
            String category,
            LocationResponse targetLocation,
            List<CompetitorSummary> competitors,
            List<CompetitorProfile> top2) {

        String city = targetLocation != null && targetLocation.getCity() != null
                ? targetLocation.getCity() : "Target Indian City";

        List<String> strengths = List.of(
                "Focused value proposition tailored to " + category + " customers in " + city + ".",
                "Opportunity to design mobile-first INR pricing without legacy overhead.",
                "Ability to integrate lessons from existing competitor gaps before full launch."
        );

        List<String> weaknesses = List.of(
                "Zero existing brand trust or user review history compared with established players.",
                "Customer acquisition costs and unit economics are unvalidated at this stage.",
                "Dependency on execution quality and local supply/partner onboarding."
        );

        List<String> opportunities = List.of(
                "Local physical competitors often lack online catalogs or transparent pricing.",
                "Growing digital & UPI-first customer adoption across Tier-1 and Tier-2 Indian cities.",
                "Clear wedge by solving specific customer friction points found in public discussions."
        );

        List<String> threats = new ArrayList<>();
        if (!competitors.isEmpty()) {
            threats.add("Existing competition (" + competitors.size() + " discovered competitors including "
                    + (!top2.isEmpty() ? top2.get(0).name() : "incumbents") + ").");
        }
        threats.add("Price sensitivity and free/freemium alternatives in the Indian consumer market.");
        threats.add("Regulatory, compliance, and trust hurdles depending on category execution.");

        return new SwotAnalysis(
                "AI-Assisted Analysis (interpretive strategic assessment — NOT verified business facts)",
                strengths,
                weaknesses,
                opportunities,
                threats
        );
    }

    public StartupRecommendations buildRecommendations(
            String ideaName,
            String category,
            String targetCustomers,
            LocationResponse targetLocation,
            List<MarketOpportunityItem> opportunities) {

        String city = targetLocation != null && targetLocation.getCity() != null
                ? targetLocation.getCity() : "India";
        String audience = (targetCustomers != null && !targetCustomers.isBlank())
                ? targetCustomers
                : "Digitally active early adopters and convenience-seeking households/SMBs in " + city;

        List<String> features = List.of(
                "Core MVP workflow solving the primary customer problem with minimal steps.",
                "Transparent INR pricing, GST/invoice clarity where relevant, and UPI support.",
                "Verified service availability and responsive customer support channel."
        );

        String pricingStrategy = "Launch with a free trial or zero-barrier entry tier to establish trust, paired with a clearly priced INR subscription or low transaction fee.";

        String differentiation = !opportunities.isEmpty()
                ? opportunities.get(0).suggestedSolution()
                : "Deliver superior reliability, localization, and transparent pricing compared with generic incumbents.";

        List<String> marketing = List.of(
                "Run hyperlocal pilot campaigns in specific neighborhoods of " + city + " rather than broad national ads.",
                "Partner with complementary local businesses and communities in the " + category + " ecosystem.",
                "Collect real verified customer testimonials and NPS scores during beta testing."
        );

        List<String> risks = List.of(
                "Low switching motivation if incumbents already offer a 'Free' tier.",
                "Underestimating fulfillment costs or customer support effort in India.",
                "Building unvalidated features before confirming willingness to pay."
        );

        List<String> nextSteps = List.of(
                "Interview 15–20 target customers in " + city + " to verify the top pain point before coding full scale.",
                "Audit Top 2 competitor apps/websites directly for current INR subscription tiers and real user reviews.",
                "Run a small landing-page / WhatsApp concierge MVP for 2–4 weeks to measure repeat usage and paid conversion."
        );

        return new StartupRecommendations(
                audience,
                features,
                pricingStrategy,
                differentiation,
                marketing,
                risks,
                nextSteps
        );
    }

    public FinalAssessment buildFinalAssessment(
            String category,
            LocationResponse targetLocation,
            List<CompetitorSummary> competitors,
            List<CompetitorProfile> top2,
            List<UnifiedResearchResultDto> researchItems) {

        // Transparent heuristic calculation (0-100) from real retrieved signals:
        // 1) Research evidence breadth (max 30 pts)
        int evidencePts = Math.min(30, researchItems.size() * 2);
        // 2) Market validation signal: moderate competition proves demand exists (max 25 pts)
        int demandPts = competitors.size() >= 6 ? 22 : Math.max(8, competitors.size() * 3);
        // 3) Differentiation headroom: missing competitor websites / lower ratings / opaque pricing (max 25 pts)
        long weaknessSignals = top2.stream().mapToLong(c -> c.verifiedWeaknesses().size()).sum();
        int diffPts = (int) Math.min(25, 10 + weaknessSignals * 3);
        // 4) Location readiness (max 20 pts)
        int locPts = (targetLocation != null && targetLocation.isLocationResolved()) ? 18 : 10;

        int score = Math.min(92, evidencePts + demandPts + diffPts + locPts);

        String attractiveness = researchItems.size() >= 5 ? "Moderate to High (active public signals observed)"
                : "Preliminary (limited public API evidence; requires primary interviews)";
        String intensity = competitors.size() >= 8 ? "High (" + competitors.size() + " competitors discovered)"
                : (competitors.size() >= 3 ? "Moderate (" + competitors.size() + " competitors discovered)"
                : "Low-to-Moderate mapped density (unmapped offline competitors may exist)");
        String diffPotential = weaknessSignals >= 3 ? "Strong (verified competitor gaps in digital presence/pricing/UX)"
                : "Moderate (requires clear feature/service wedge)";

        String scoreMethodology = String.format(
                "Calculated Metric (%d/100) = Research Evidence (%d/30) + Demand Validation (%d/25) + Differentiation Room (%d/25) + Target Location Readiness (%d/20).",
                score, evidencePts, demandPts, diffPts, locPts);

        String recommendation = score >= 70
                ? "PROCEED TO CUSTOMER VALIDATION MVP — Real demand signals and visible competitor gaps support running a focused local pilot in " + category + "."
                : "CONDUCT PRIMARY INTERVIEWS FIRST — Public signals are mixed; validate pricing and customer urgency directly before heavy build investment.";

        return new FinalAssessment(
                attractiveness,
                intensity,
                diffPotential,
                researchItems.size() + " public research items and " + competitors.size() + " competitor listings retrieved.",
                List.of(
                        "Direct review text & private competitor financials are unavailable from free APIs.",
                        "Local OSM counts omit unmapped informal businesses.",
                        "Pricing willingness in INR must be validated with real paying pilots."
                ),
                recommendation,
                score,
                scoreMethodology,
                "Analytical Disclaimer: This opportunity score is an AI-assisted indicator derived from available public signals—NOT a guarantee of revenue or startup success."
        );
    }
}
