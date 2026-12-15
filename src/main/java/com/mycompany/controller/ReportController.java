package com.mycompany.controller;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.UserRepository;
import com.mycompany.Repository.ValidationReportRepository;
import com.mycompany.dto.report.MarketReportRequest;
import com.mycompany.dto.report.MarketReportResponse;
import com.mycompany.entity.User;
import com.mycompany.entity.ValidationReport;
import com.mycompany.service.SubscriptionEntitlementService;
import com.mycompany.service.report.GeminiAnalysisService;
import com.mycompany.service.report.MarketReportService;

@RestController
@RequestMapping("/api/reports")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" }, allowCredentials = "true")
public class ReportController {

    private final ValidationReportRepository reportRepository;
    private final UserRepository userRepository;
    private final MarketReportService marketReportService;
    private final SubscriptionEntitlementService entitlementService;
    private final GeminiAnalysisService geminiAnalysisService;

    public ReportController(ValidationReportRepository reportRepository,
                            UserRepository userRepository,
                            MarketReportService marketReportService,
                            SubscriptionEntitlementService entitlementService,
                            GeminiAnalysisService geminiAnalysisService) {
        this.reportRepository = reportRepository;
        this.userRepository = userRepository;
        this.marketReportService = marketReportService;
        this.entitlementService = entitlementService;
        this.geminiAnalysisService = geminiAnalysisService;
    }

    @GetMapping
    public ResponseEntity<?> listReports(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) Integer minScore,
            @RequestParam(defaultValue = "false") boolean smart,
            Authentication authentication) {

        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        List<ValidationReport> reports = reportRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        if (smart || (city != null && !city.isBlank()) || minScore != null) {
            Map<String, Object> result = geminiAnalysisService.filterAndRankReports(
                    search, city, minScore, null, reports);
            return ResponseEntity.ok(result.get("reports"));
        }

        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        List<ValidationReport> filtered = reports.stream()
                .filter(r -> q.isEmpty()
                        || (r.getTitle() != null && r.getTitle().toLowerCase(Locale.ROOT).contains(q))
                        || (r.getReportType() != null && r.getReportType().toLowerCase(Locale.ROOT).contains(q))
                        || (r.getTargetCity() != null && r.getTargetCity().toLowerCase(Locale.ROOT).contains(q)))
                .toList();

        return ResponseEntity.ok(filtered);
    }

    @PostMapping("/ai-search")
    public ResponseEntity<?> aiSearchReports(
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        String query = body != null && body.get("query") != null ? body.get("query").toString() : "";
        String city = body != null && body.get("city") != null ? body.get("city").toString() : "";
        String reportType = body != null && body.get("reportType") != null ? body.get("reportType").toString() : "";
        Integer minScore = body != null && body.get("minScore") instanceof Number n ? n.intValue() : null;

        List<ValidationReport> reports = reportRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        return ResponseEntity.ok(geminiAnalysisService.filterAndRankReports(
                query, city, minScore, reportType, reports));
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getReport(@PathVariable Long id, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        ValidationReport entity = reportRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (entity == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Report not found"));
        }

        MarketReportResponse structured = entitlementService.applyEntitlements(
                user, marketReportService.parseReportContent(entity));
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", entity.getId());
        payload.put("ideaId", entity.getIdeaId());
        payload.put("title", entity.getTitle());
        payload.put("reportType", entity.getReportType());
        payload.put("summary", entity.getSummary());
        payload.put("targetCity", entity.getTargetCity());
        payload.put("opportunityScore", entity.getOpportunityScore());
        payload.put("topCompetitor1", entity.getTopCompetitor1());
        payload.put("topCompetitor2", entity.getTopCompetitor2());
        payload.put("researchResultCount", entity.getResearchResultCount());
        payload.put("competitorCount", entity.getCompetitorCount());
        payload.put("status", entity.getStatus());
        payload.put("shareToken", entity.getShareToken());
        payload.put("createdAt", entity.getCreatedAt());
        payload.put("contentJson", entity.getContentJson());
        payload.put("structuredReport", structured);
        return ResponseEntity.ok(payload);
    }

    @PostMapping("/{id}/share")
    public ResponseEntity<?> createShareLink(@PathVariable Long id, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        if (!entitlementService.isPremium(user)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "code", "PREMIUM_REQUIRED",
                            "message", "Shareable investor links are a Premium feature. Upgrade to Premium to share reports."
                    ));
        }

        ValidationReport report = reportRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Report not found"));
        }

        if (report.getShareToken() == null || report.getShareToken().isBlank()) {
            report.setShareToken(UUID.randomUUID().toString().replace("-", ""));
            reportRepository.save(report);
        }

        return ResponseEntity.ok(Map.of(
                "reportId", report.getId(),
                "shareToken", report.getShareToken(),
                "sharePath", "/?shareReport=" + report.getShareToken()
        ));
    }

    @GetMapping("/shared/{token}")
    public ResponseEntity<?> getSharedReport(@PathVariable String token) {
        if (token == null || token.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Share token is required"));
        }

        ValidationReport entity = reportRepository.findByShareToken(token.trim()).orElse(null);
        if (entity == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Shared report link is invalid or expired"));
        }

        MarketReportResponse structured = marketReportService.parseReportContent(entity);
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("id", entity.getId());
        payload.put("title", entity.getTitle());
        payload.put("reportType", entity.getReportType());
        payload.put("summary", entity.getSummary());
        payload.put("targetCity", entity.getTargetCity());
        payload.put("opportunityScore", entity.getOpportunityScore());
        payload.put("createdAt", entity.getCreatedAt());
        payload.put("readOnly", true);
        payload.put("structuredReport", structured);
        return ResponseEntity.ok(payload);
    }

    @PostMapping({ "", "/generate" })
    public ResponseEntity<?> generateReport(
            @RequestBody(required = false) MarketReportRequest request,
            Authentication authentication) {

        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        if (!entitlementService.canGenerateReport(user)) {
            int limit = entitlementService.getReportLimit(user);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "code", "PREMIUM_REQUIRED",
                            "message", "Free plan limit reached (" + limit + " reports). Upgrade to Premium to generate more."
                    ));
        }

        try {
            MarketReportResponse generated = entitlementService.applyEntitlements(
                    user, marketReportService.generateReport(user, request));
            return ResponseEntity.status(HttpStatus.CREATED).body(generated);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @GetMapping("/{id}/competitors")
    public ResponseEntity<?> getReportCompetitors(@PathVariable Long id, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        ValidationReport entity = reportRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (entity == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Report not found"));
        }

        MarketReportResponse structured = marketReportService.parseReportContent(entity);
        if (structured == null) {
            return ResponseEntity.ok(Map.of(
                    "reportId", entity.getId(),
                    "competitorDiscovery", List.of(),
                    "topCompetitors", List.of()
            ));
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("reportId", entity.getId());
        result.put("competitorDiscovery", structured.getCompetitorDiscovery());
        result.put("topCompetitors", structured.getTopCompetitors());
        result.put("competitorLocationAnalysis", structured.getCompetitorLocationAnalysis());
        return ResponseEntity.ok(result);
    }

    @GetMapping("/{id}/download")
    public ResponseEntity<?> downloadReport(
            @PathVariable Long id,
            @RequestParam(defaultValue = "pdf") String format,
            Authentication authentication) {

        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        if (!entitlementService.isPremium(user)) {
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "code", "PREMIUM_REQUIRED",
                            "message", "PDF/Markdown report export is a Premium feature. Upgrade to Premium to download."
                    ));
        }

        ValidationReport report = reportRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Report not found"));
        }

        if ("md".equalsIgnoreCase(format)) {
            String md = "# " + report.getTitle() + "\n\n"
                    + (report.getSummary() != null ? report.getSummary() : "") + "\n\n```json\n"
                    + (report.getContentJson() != null ? report.getContentJson() : "{}") + "\n```\n";
            return ResponseEntity.ok()
                    .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"firstcheck-report-" + report.getId() + ".md\"")
                    .contentType(MediaType.TEXT_MARKDOWN)
                    .body(md.getBytes(StandardCharsets.UTF_8));
        }

        byte[] pdfBytes = marketReportService.exportPdf(report);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"firstcheck-report-" + report.getId() + ".pdf\"")
                .contentType(MediaType.APPLICATION_PDF)
                .body(pdfBytes);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteReport(@PathVariable Long id, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        ValidationReport report = reportRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (report == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Report not found"));
        }

        reportRepository.delete(report);
        return ResponseEntity.ok(Map.of("message", "Report deleted successfully"));
    }

    private User resolveUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return userRepository.findByEmail(authentication.getName()).orElse(null);
    }
}
