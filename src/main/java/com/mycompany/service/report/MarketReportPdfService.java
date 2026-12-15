package com.mycompany.service.report;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.mycompany.dto.report.MarketReportResponse;
import com.mycompany.dto.report.MarketReportResponse.ComparisonRow;
import com.mycompany.dto.report.MarketReportResponse.CompetitorLocationDetail;
import com.mycompany.dto.report.MarketReportResponse.CompetitorProfile;
import com.mycompany.dto.report.MarketReportResponse.CompetitorProsCons;
import com.mycompany.dto.report.MarketReportResponse.CompetitorSummary;
import com.mycompany.dto.report.MarketReportResponse.MarketOpportunityItem;
import com.mycompany.dto.report.MarketReportResponse.PricingTierRow;
import com.mycompany.dto.report.MarketReportResponse.SourceReference;

@Service
public class MarketReportPdfService {

    private static final float PAGE_WIDTH = 595f;
    private static final float PAGE_HEIGHT = 842f;
    private static final float MARGIN_LEFT = 45f;
    private static final float MARGIN_BOTTOM = 55f;
    private static final float TOP_START = 775f;
    private static final int WRAP_CHARS = 88;

    public byte[] generatePdf(MarketReportResponse report) {
        PdfWriterSession session = new PdfWriterSession();
        session.addTitleBanner(report);

        // 1. Executive Summary
        session.addSectionHeader("1. Executive Summary");
        if (report.getExecutiveSummary() != null) {
            var ex = report.getExecutiveSummary();
            session.addKeyValue("Startup Idea", ex.ideaName());
            session.addKeyValue("Category", ex.category());
            session.addKeyValue("Target Geography", ex.targetGeography());
            session.addKeyValue("Target Customers", ex.targetCustomers());
            session.addKeyValue("Description", ex.businessDescription());
            session.addKeyValue("Problem", ex.mainProblem());
            session.addKeyValue("Overall Summary", ex.overallSummary());
            if (ex.keyFindings() != null) {
                for (String f : ex.keyFindings()) session.addBullet(f);
            }
        }

        // 2. Market Overview
        session.addSectionHeader("2. Market Overview");
        if (report.getMarketOverview() != null) {
            var mo = report.getMarketOverview();
            session.addKeyValue("Industry Overview", mo.industryOverview());
            session.addKeyValue("Market Demand", mo.marketDemand());
            session.addKeyValue("Customer Needs", mo.customerNeeds());
            session.addKeyValue("Market Trends", mo.marketTrends());
            session.addKeyValue("Local Market (India)", mo.localMarketInfo());
            session.addKeyValue("National Market (India)", mo.nationalMarketInfo());
            session.addKeyValue("Data Note", mo.dataAvailabilityNote());
        }

        // 3. Competitor Discovery
        session.addSectionHeader("3. Competitor Discovery");
        if (report.getCompetitorDiscovery() != null && !report.getCompetitorDiscovery().isEmpty()) {
            for (CompetitorSummary c : report.getCompetitorDiscovery()) {
                session.addBullet(String.format("%s | %s | Location: %s | Rating: %s | Source: %s (%s)",
                        safe(c.name()), safe(c.industry()), safe(c.location()),
                        c.rating() != null ? c.rating() + "/5" : "Rating unavailable",
                        safe(c.sourceProvider()), safe(c.sourceUrl())));
            }
        } else {
            session.addLine("No competitors discovered from current public data.", false);
        }

        // 4. Top 2 Competitor Detailed Analysis
        session.addSectionHeader("4. Top 2 Competitor Detailed Analysis");
        if (report.getTopCompetitors() != null) {
            for (CompetitorProfile c : report.getTopCompetitors()) {
                session.addSubHeader("Competitor #" + c.rank() + ": " + safe(c.name()));
                session.addKeyValue("Industry", c.industry());
                session.addKeyValue("Location / HQ", c.headquartersOrLocation());
                session.addKeyValue("Website", c.website());
                session.addKeyValue("Products / Services", c.mainProductsServices());
                session.addKeyValue("Business Model", c.businessModel());
                if (c.pricing() != null) {
                    session.addKeyValue("Pricing", c.pricing().subscriptionPrice() + " (Free: " + c.pricing().freePlanAvailable() + ")");
                }
                if (c.ratings() != null) {
                    session.addKeyValue("Ratings", c.ratings().ratingDisplay() + " [" + safe(c.ratings().ratingSource()) + "]");
                }
                session.addKeyValue("Source", c.sourceProvider() + " - " + safe(c.sourceUrl()));
            }
        }

        // 5. Competitor Location Analysis
        session.addSectionHeader("5. Competitor Location Analysis & Map Summary");
        if (report.getCompetitorLocationAnalysis() != null) {
            var loc = report.getCompetitorLocationAnalysis();
            if (loc.targetMarket() != null) {
                session.addKeyValue("Target Market", loc.targetMarket().displayName()
                        + " (" + loc.targetMarket().latitude() + ", " + loc.targetMarket().longitude() + ")");
            }
            if (loc.topCompetitorLocations() != null) {
                for (CompetitorLocationDetail d : loc.topCompetitorLocations()) {
                    session.addBullet(d.rankLabel() + " - " + d.name() + ": " + d.fullAddress()
                            + (d.distanceFromTargetKm() != null ? " [" + d.distanceFromTargetKm() + " km]" : "")
                            + " (" + d.geocodingConfidence() + ")");
                }
            }
            if (loc.localComparisonInsights() != null) {
                for (String s : loc.localComparisonInsights()) session.addBullet(s);
            }
            session.addKeyValue("Reliability Caveat", loc.reliabilityCaveat());
        }

        // 6. Pros and Cons
        session.addSectionHeader("6. Pros and Cons");
        if (report.getProsAndCons() != null) {
            for (CompetitorProsCons pc : report.getProsAndCons()) {
                session.addSubHeader(pc.competitorName());
                if (pc.pros() != null) {
                    pc.pros().forEach(p -> session.addBullet("[PRO - " + p.basisType() + "] " + p.point()));
                }
                if (pc.cons() != null) {
                    pc.cons().forEach(c -> session.addBullet("[CON - " + c.basisType() + "] " + c.point()));
                }
            }
        }

        // 7. Customer Ratings and Reviews
        session.addSectionHeader("7. Customer Ratings and Reviews Analysis");
        if (report.getCustomerReviewAnalysis() != null) {
            var cr = report.getCustomerReviewAnalysis();
            session.addKeyValue("Data Reliability", cr.dataStatusNote());
            cr.positiveThemes().forEach(t -> session.addBullet("Positive: " + t));
            cr.negativeThemes().forEach(t -> session.addBullet("Negative: " + t));
            cr.commonComplaints().forEach(t -> session.addBullet("Complaint: " + t));
            cr.unmetNeeds().forEach(t -> session.addBullet("Unmet Need: " + t));
        }

        // 8. Feature & Competitor Comparison
        session.addSectionHeader("8. Side-by-Side Feature Comparison");
        if (report.getFeatureComparison() != null) {
            for (ComparisonRow row : report.getFeatureComparison()) {
                session.addBullet(row.dimension() + " -> C1: " + safe(row.competitor1Value())
                        + " | C2: " + safe(row.competitor2Value())
                        + " | Idea: " + safe(row.startupIdeaValue()));
            }
        }

        // 9. Pricing Analysis
        session.addSectionHeader("9. Pricing Analysis");
        if (report.getPricingAnalysis() != null) {
            session.addKeyValue("Free vs Paid", report.getPricingAnalysis().freeVsPaidComparison());
            session.addKeyValue("Note", report.getPricingAnalysis().summaryNote());
            for (PricingTierRow pr : report.getPricingAnalysis().rows()) {
                session.addBullet(pr.entityName() + ": Entry=" + pr.entryPrice()
                        + ", Free=" + pr.freePlan() + ", Model=" + pr.subscriptionModel());
            }
        }

        // 10. Market Gaps and Opportunities
        session.addSectionHeader("10. Market Gaps and Opportunities");
        if (report.getMarketOpportunities() != null) {
            for (MarketOpportunityItem opp : report.getMarketOpportunities()) {
                session.addSubHeader(opp.title());
                session.addKeyValue("Opportunity", opp.opportunityDescription());
                session.addKeyValue("Evidence", opp.supportingEvidence());
                session.addKeyValue("Suggested Solution", opp.suggestedSolution());
            }
        }

        // 11. SWOT Analysis
        session.addSectionHeader("11. SWOT Analysis");
        if (report.getSwotAnalysis() != null) {
            var swot = report.getSwotAnalysis();
            session.addLine(swot.label(), true);
            swot.strengths().forEach(s -> session.addBullet("Strength: " + s));
            swot.weaknesses().forEach(s -> session.addBullet("Weakness: " + s));
            swot.opportunities().forEach(s -> session.addBullet("Opportunity: " + s));
            swot.threats().forEach(s -> session.addBullet("Threat: " + s));
        }

        // 12. Startup Recommendations
        session.addSectionHeader("12. Startup Recommendations");
        if (report.getRecommendations() != null) {
            var rec = report.getRecommendations();
            session.addKeyValue("Target Audience", rec.suggestedTargetAudience());
            session.addKeyValue("Pricing Strategy", rec.possiblePricingStrategy());
            session.addKeyValue("Differentiation", rec.businessDifferentiation());
            rec.recommendedFeatures().forEach(f -> session.addBullet("Feature: " + f));
            rec.validateNextSteps().forEach(s -> session.addBullet("Next Step: " + s));
        }

        // 13. Final Market Opportunity Assessment
        session.addSectionHeader("13. Final Market Opportunity Assessment");
        if (report.getFinalAssessment() != null) {
            var fa = report.getFinalAssessment();
            session.addKeyValue("Calculated Opportunity Score", fa.opportunityScore() + " / 100");
            session.addKeyValue("Formula", fa.scoreMethodology());
            session.addKeyValue("Attractiveness", fa.marketAttractiveness());
            session.addKeyValue("Competitive Intensity", fa.competitiveIntensity());
            session.addKeyValue("Recommendation", fa.overallRecommendation());
            session.addKeyValue("Disclaimer", fa.analyticalDisclaimer());
        }

        // 14. Sources and References
        session.addSectionHeader("14. Sources and References");
        if (report.getSourcesAndReferences() != null) {
            for (SourceReference ref : report.getSourcesAndReferences()) {
                session.addBullet("[" + safe(ref.provider()) + "] " + safe(ref.title())
                        + " | " + safe(ref.url()) + " (Retrieved: " + safe(ref.retrievedAt()) + ")");
            }
        }

        return session.buildPdfBytes();
    }

    private String safe(Object o) {
        return o == null ? "N/A" : String.valueOf(o);
    }

    private static final class PdfWriterSession {
        private final List<StringBuilder> pages = new ArrayList<>();
        private StringBuilder currentContent;
        private float cursorY;

        private PdfWriterSession() {
            newPage();
        }

        private void newPage() {
            currentContent = new StringBuilder();
            pages.add(currentContent);
            cursorY = TOP_START;
        }

        private void ensureSpace(float needed) {
            if (cursorY - needed < MARGIN_BOTTOM) {
                newPage();
            }
        }

        private void addTitleBanner(MarketReportResponse report) {
            // Indigo header bar
            currentContent.append("0.31 0.27 0.90 rg 40 762 515 52 re f\n");
            drawText(currentContent, 54, 793, "F2", 16, 1f, 1f, 1f, "FirstCheck Market & Competitor Intelligence Report");
            drawText(currentContent, 54, 773, "F1", 10, 0.92f, 0.94f, 1f,
                    "Idea: " + sanitizeAscii(report.getReportTitle()) + " | Generated: " + sanitizeAscii(report.getGeneratedAt()));
            cursorY = 740f;
        }

        private void addSectionHeader(String title) {
            ensureSpace(34f);
            cursorY -= 8f;
            currentContent.append("0.93 0.94 0.98 rg 40 ").append(cursorY - 5f).append(" 515 20 re f\n");
            drawText(currentContent, MARGIN_LEFT, cursorY, "F2", 12, 0.16f, 0.18f, 0.35f, title);
            cursorY -= 22f;
        }

        private void addSubHeader(String title) {
            ensureSpace(22f);
            cursorY -= 4f;
            drawText(currentContent, MARGIN_LEFT, cursorY, "F2", 10.5f, 0.25f, 0.25f, 0.55f, title);
            cursorY -= 15f;
        }

        private void addKeyValue(String key, String value) {
            String full = key + ": " + (value != null && !value.isBlank() ? value : "Data not available");
            addWrappedLines(full, "F1", 9.5f, MARGIN_LEFT, 13f);
        }

        private void addBullet(String text) {
            addWrappedLines("- " + (text != null ? text : ""), "F1", 9.2f, MARGIN_LEFT + 6f, 12.5f);
        }

        private void addLine(String text, boolean bold) {
            addWrappedLines(text != null ? text : "", bold ? "F2" : "F1", 9.5f, MARGIN_LEFT, 13f);
        }

        private void addWrappedLines(String text, String font, float size, float x, float leading) {
            String clean = sanitizeAscii(text);
            for (String line : wrap(clean, WRAP_CHARS)) {
                ensureSpace(leading);
                drawText(currentContent, x, cursorY, font, size, 0.15f, 0.17f, 0.22f, line);
                cursorY -= leading;
            }
        }

        private List<String> wrap(String text, int maxChars) {
            List<String> lines = new ArrayList<>();
            if (text.isEmpty()) return lines;
            String[] words = text.split("\\s+");
            StringBuilder line = new StringBuilder();
            for (String w : words) {
                if (w.length() > maxChars) {
                    if (!line.isEmpty()) {
                        lines.add(line.toString());
                        line.setLength(0);
                    }
                    lines.add(w.substring(0, maxChars - 3) + "...");
                    continue;
                }
                if (line.length() + w.length() + 1 > maxChars) {
                    lines.add(line.toString());
                    line.setLength(0);
                }
                if (!line.isEmpty()) line.append(' ');
                line.append(w);
            }
            if (!line.isEmpty()) lines.add(line.toString());
            return lines;
        }

        private void drawText(StringBuilder sb, float x, float y, String font, float size,
                              float r, float g, float b, String text) {
            sb.append(String.format("%.2f %.2f %.2f rg BT /%s %.1f Tf %.1f %.1f Td (%s) Tj ET\n",
                    r, g, b, font, size, x, y, escapePdf(text)));
        }

        private String escapePdf(String s) {
            return s.replace("\\", "\\\\").replace("(", "\\(").replace(")", "\\)");
        }

        private String sanitizeAscii(String s) {
            if (s == null) return "";
            String replaced = s
                    .replace("₹", "INR ")
                    .replace("—", "-")
                    .replace("–", "-")
                    .replace("•", "*")
                    .replace("©", "(c)");
            StringBuilder out = new StringBuilder(replaced.length());
            for (int i = 0; i < replaced.length(); i++) {
                char c = replaced.charAt(i);
                if (c >= 32 && c <= 126) {
                    out.append(c);
                } else if (c == '\n' || c == '\r' || c == '\t') {
                    out.append(' ');
                }
            }
            return out.toString();
        }

        private byte[] buildPdfBytes() {
            // Object layout:
            // 1: Catalog, 2: Pages, 3: F1 Helvetica, 4: F2 Helvetica-Bold
            // For each page i: (5 + 2*i): Page, (6 + 2*i): Content stream
            int totalPages = pages.size();
            for (int i = 0; i < totalPages; i++) {
                drawText(pages.get(i), 265, 28, "F1", 8.5f, 0.45f, 0.48f, 0.55f,
                        "FirstCheck Intelligence Report  |  Page " + (i + 1) + " of " + totalPages);
            }

            List<String> objects = new ArrayList<>();
            objects.add("<< /Type /Catalog /Pages 2 0 R >>");

            StringBuilder kids = new StringBuilder();
            for (int i = 0; i < totalPages; i++) {
                kids.append(5 + i * 2).append(" 0 R ");
            }
            objects.add("<< /Type /Pages /Kids [ " + kids + "] /Count " + totalPages + " >>");
            objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica >>");
            objects.add("<< /Type /Font /Subtype /Type1 /BaseFont /Helvetica-Bold >>");

            for (int i = 0; i < totalPages; i++) {
                int pageObjId = 5 + i * 2;
                int contentObjId = pageObjId + 1;
                byte[] streamBytes = pages.get(i).toString().getBytes(StandardCharsets.ISO_8859_1);
                objects.add(String.format(
                        "<< /Type /Page /Parent 2 0 R /MediaBox [0 0 %.0f %.0f] /Resources << /Font << /F1 3 0 R /F2 4 0 R >> >> /Contents %d 0 R >>",
                        PAGE_WIDTH, PAGE_HEIGHT, contentObjId));
                objects.add("<< /Length " + streamBytes.length + " >>\nstream\n"
                        + new String(streamBytes, StandardCharsets.ISO_8859_1) + "\nendstream");
            }

            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            writeAscii(baos, "%PDF-1.4\n");
            List<Integer> offsets = new ArrayList<>();
            for (int i = 0; i < objects.size(); i++) {
                offsets.add(baos.size());
                writeAscii(baos, (i + 1) + " 0 obj\n" + objects.get(i) + "\nendobj\n");
            }
            int xrefStart = baos.size();
            writeAscii(baos, "xref\n0 " + (objects.size() + 1) + "\n");
            writeAscii(baos, "0000000000 65535 f \n");
            for (int offset : offsets) {
                writeAscii(baos, String.format("%010d 00000 n \n", offset));
            }
            writeAscii(baos, "trailer\n<< /Size " + (objects.size() + 1) + " /Root 1 0 R >>\nstartxref\n" + xrefStart + "\n%%EOF");
            return baos.toByteArray();
        }

        private void writeAscii(ByteArrayOutputStream out, String text) {
            out.writeBytes(text.getBytes(StandardCharsets.ISO_8859_1));
        }
    }
}
