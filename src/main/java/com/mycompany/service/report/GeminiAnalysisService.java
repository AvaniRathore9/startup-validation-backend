package com.mycompany.service.report;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import com.mycompany.dto.report.MarketReportResponse.SwotAnalysis;
import com.mycompany.entity.ValidationReport;

import tools.jackson.databind.ObjectMapper;

/**
 * Optional Gemini API integration for AI-assisted SWOT & strategic insights.
 * Falls back cleanly to deterministic rule-based insights when GEMINI_API_KEY is not configured.
 */
@Service
public class GeminiAnalysisService {

    private static final Logger log = LoggerFactory.getLogger(GeminiAnalysisService.class);

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final String apiKey;
    private final String model;

    public GeminiAnalysisService(RestClient marketResearchRestClient,
                                 ObjectMapper objectMapper,
                                 @Value("${firstcheck.ai.gemini.api-key:}") String apiKey,
                                 @Value("${firstcheck.ai.gemini.model:gemini-2.0-flash}") String model) {
        this.restClient = marketResearchRestClient;
        this.objectMapper = objectMapper;
        this.apiKey = apiKey != null ? apiKey.trim() : "";
        this.model = model != null && !model.isBlank() ? model.trim() : "gemini-2.0-flash";
    }

    public boolean isConfigured() {
        return !apiKey.isBlank();
    }

    public String getActiveProviderLabel() {
        return isConfigured() ? "GEMINI (" + model + ")" : "RULE_BASED_FALLBACK";
    }

    /**
     * Returns an AI-enriched SwotAnalysis when GEMINI_API_KEY is configured, or the fallback SWOT otherwise.
     */
    @SuppressWarnings("unchecked")
    public SwotAnalysis enhanceSwotIfConfigured(String ideaName,
                                                String category,
                                                String geography,
                                                int competitorCount,
                                                SwotAnalysis fallback) {
        if (!isConfigured() || fallback == null) {
            return fallback;
        }
        try {
            String prompt = "You are a startup market analyst. Return ONLY valid JSON with keys "
                    + "\"strengths\", \"weaknesses\", \"opportunities\", \"threats\" (each an array of 3 concise strings). "
                    + "Idea: " + ideaName + ", Category: " + category + ", Market: " + geography
                    + ", Discovered competitors: " + competitorCount + ". Do not invent financial numbers.";

            Map<String, Object> body = Map.of(
                    "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))
            );

            String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                    + model + ":generateContent?key=" + apiKey;

            Map<String, Object> response = restClient.post()
                    .uri(url)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response == null || !(response.get("candidates") instanceof List<?> candidates) || candidates.isEmpty()) {
                return fallback;
            }
            Map<String, Object> first = (Map<String, Object>) candidates.get(0);
            Map<String, Object> content = (Map<String, Object>) first.get("content");
            List<Map<String, Object>> parts = (List<Map<String, Object>>) content.get("parts");
            String text = String.valueOf(parts.get(0).get("text")).trim();
            if (text.startsWith("```")) {
                text = text.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "").trim();
            }
            Map<String, Object> parsed = objectMapper.readValue(text, Map.class);
            List<String> s = toStringList(parsed.get("strengths"), fallback.strengths());
            List<String> w = toStringList(parsed.get("weaknesses"), fallback.weaknesses());
            List<String> o = toStringList(parsed.get("opportunities"), fallback.opportunities());
            List<String> t = toStringList(parsed.get("threats"), fallback.threats());
            return new SwotAnalysis(
                    "AI-Assisted Analysis (" + model + ") — informational only, not verified business facts.",
                    s, w, o, t
            );
        } catch (Exception ex) {
            log.warn("Gemini SWOT enrichment fell back to rule-based analysis: {}", ex.getMessage());
            return fallback;
        }
    }

    private List<String> toStringList(Object raw, List<String> fallback) {
        if (raw instanceof List<?> list && !list.isEmpty()) {
            return list.stream().map(String::valueOf).limit(4).toList();
        }
        return fallback;
    }

    /**
     * Filters and ranks saved ValidationReports using Gemini AI when GEMINI_API_KEY is configured,
     * with a deterministic multi-token relevance fallback when no key is set.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Object> filterAndRankReports(String query,
                                                    String cityFilter,
                                                    Integer minScore,
                                                    String reportType,
                                                    List<ValidationReport> allReports) {
        String cleanCity = cityFilter != null ? cityFilter.trim().toLowerCase(Locale.ROOT) : "";
        String cleanType = reportType != null ? reportType.trim().toLowerCase(Locale.ROOT) : "";
        String cleanQuery = query != null ? query.trim() : "";

        List<ValidationReport> candidates = allReports.stream()
                .filter(r -> cleanCity.isEmpty()
                        || (r.getTargetCity() != null && r.getTargetCity().toLowerCase(Locale.ROOT).contains(cleanCity)))
                .filter(r -> minScore == null
                        || (r.getOpportunityScore() != null && r.getOpportunityScore() >= minScore))
                .filter(r -> cleanType.isEmpty() || "all".equals(cleanType)
                        || (r.getReportType() != null && r.getReportType().toLowerCase(Locale.ROOT).contains(cleanType)))
                .toList();

        if (cleanQuery.isBlank() || candidates.isEmpty()) {
            return buildFilterResponse(candidates, false, getActiveProviderLabel(),
                    "Filtered by structured criteria (" + candidates.size() + " report(s)).");
        }

        if (isConfigured()) {
            try {
                List<Map<String, Object>> compact = candidates.stream().limit(40).map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", r.getId());
                    m.put("title", r.getTitle());
                    m.put("city", r.getTargetCity());
                    m.put("type", r.getReportType());
                    m.put("score", r.getOpportunityScore());
                    m.put("competitors", List.of(
                            r.getTopCompetitor1() != null ? r.getTopCompetitor1() : "",
                            r.getTopCompetitor2() != null ? r.getTopCompetitor2() : ""
                    ));
                    String sum = r.getSummary() != null ? r.getSummary() : "";
                    m.put("summary", sum.length() > 180 ? sum.substring(0, 180) : sum);
                    return m;
                }).toList();

                String prompt = "You are a report search engine. Given the user query \"" + cleanQuery
                        + "\" and the JSON array of startup reports below, return ONLY valid JSON: "
                        + "{\"matchedIds\": [<ordered matching numeric IDs>], \"explanation\": \"<one short sentence>\"}. "
                        + "Reports: " + objectMapper.writeValueAsString(compact);

                Map<String, Object> body = Map.of(
                        "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt))))
                );
                String url = "https://generativelanguage.googleapis.com/v1beta/models/"
                        + model + ":generateContent?key=" + apiKey;

                Map<String, Object> response = restClient.post()
                        .uri(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(body)
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {});

                if (response != null && response.get("candidates") instanceof List<?> cands && !cands.isEmpty()) {
                    Map<String, Object> first = (Map<String, Object>) cands.get(0);
                    Map<String, Object> content = (Map<String, Object>) first.get("content");
                    List<Map<String, Object>> parts = (List<Map<String, Object>>) content.get("parts");
                    String text = String.valueOf(parts.get(0).get("text")).trim();
                    if (text.startsWith("```")) {
                        text = text.replaceAll("^```(?:json)?\\s*", "").replaceAll("\\s*```$", "").trim();
                    }
                    Map<String, Object> parsed = objectMapper.readValue(text, Map.class);
                    if (parsed.get("matchedIds") instanceof List<?> idList) {
                        Map<Long, ValidationReport> byId = new LinkedHashMap<>();
                        for (ValidationReport r : candidates) byId.put(r.getId(), r);
                        List<ValidationReport> ranked = new ArrayList<>();
                        for (Object rawId : idList) {
                            if (rawId instanceof Number n) {
                                ValidationReport match = byId.get(n.longValue());
                                if (match != null && !ranked.contains(match)) ranked.add(match);
                            }
                        }
                        String exp = parsed.get("explanation") != null
                                ? String.valueOf(parsed.get("explanation"))
                                : "Ranked semantically by Gemini (" + model + ").";
                        return buildFilterResponse(ranked, true, "GEMINI (" + model + ")", exp);
                    }
                }
            } catch (Exception ex) {
                log.warn("Gemini report search fell back to smart token search: {}", ex.getMessage());
            }
        }

        // Deterministic multi-token semantic fallback
        String[] tokens = cleanQuery.toLowerCase(Locale.ROOT).split("\\s+");
        record Scored(ValidationReport report, int score) {}
        List<Scored> scored = new ArrayList<>();
        for (ValidationReport r : candidates) {
            String haystack = (
                    Objects.toString(r.getTitle(), "") + " "
                    + Objects.toString(r.getReportType(), "") + " "
                    + Objects.toString(r.getTargetCity(), "") + " "
                    + Objects.toString(r.getSummary(), "") + " "
                    + Objects.toString(r.getTopCompetitor1(), "") + " "
                    + Objects.toString(r.getTopCompetitor2(), "")
            ).toLowerCase(Locale.ROOT);

            int hits = 0;
            for (String tok : tokens) {
                if (tok.length() >= 2 && haystack.contains(tok)) {
                    hits += (Objects.toString(r.getTitle(), "").toLowerCase(Locale.ROOT).contains(tok) ? 3 : 1);
                }
            }
            if (hits > 0) {
                scored.add(new Scored(r, hits));
            }
        }
        scored.sort((a, b) -> Integer.compare(b.score(), a.score()));
        List<ValidationReport> matched = scored.stream().map(Scored::report).toList();
        return buildFilterResponse(matched, false, getActiveProviderLabel(),
                "Matched " + matched.size() + " report(s) using smart keyword ranking.");
    }

    private Map<String, Object> buildFilterResponse(List<ValidationReport> reports,
                                                    boolean aiPowered,
                                                    String aiMode,
                                                    String explanation) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("reports", reports);
        out.put("totalMatched", reports.size());
        out.put("aiPowered", aiPowered);
        out.put("aiMode", aiMode);
        out.put("explanation", explanation);
        return out;
    }
}
