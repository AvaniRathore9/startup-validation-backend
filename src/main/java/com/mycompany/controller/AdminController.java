package com.mycompany.controller;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.AdminAuditLogRepository;
import com.mycompany.Repository.FeedbackTicketRepository;
import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.SubscriptionPlanRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.Repository.ValidationReportRepository;
import com.mycompany.dto.report.MarketReportRequest;
import com.mycompany.entity.AdminAuditLog;
import com.mycompany.entity.FeedbackTicket;
import com.mycompany.entity.StartupIdea;
import com.mycompany.entity.SubscriptionPlan;
import com.mycompany.entity.User;
import com.mycompany.entity.ValidationReport;
import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.entity.Business;
import com.mycompany.marketresearch.entity.BusinessCategory;
import com.mycompany.marketresearch.entity.BusinessSource;
import com.mycompany.marketresearch.entity.MarketResearchQuery;
import com.mycompany.marketresearch.repository.BusinessCategoryRepository;
import com.mycompany.marketresearch.repository.BusinessRepository;
import com.mycompany.marketresearch.repository.BusinessSourceRepository;
import com.mycompany.marketresearch.repository.MarketResearchItemRepository;
import com.mycompany.marketresearch.repository.MarketResearchQueryRepository;
import com.mycompany.marketresearch.service.GeocodingService;
import com.mycompany.service.FeedbackService;
import com.mycompany.service.report.MarketReportService;

@RestController
@RequestMapping("/api/admin")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" }, allowCredentials = "true")
public class AdminController {

    private final UserRepository userRepository;
    private final StartupIdeaRepository ideaRepository;
    private final ValidationReportRepository reportRepository;
    private final FeedbackTicketRepository feedbackRepository;
    private final AdminAuditLogRepository auditLogRepository;
    private final SubscriptionPlanRepository planRepository;
    private final MarketResearchQueryRepository queryRepository;
    private final MarketResearchItemRepository itemRepository;
    private final BusinessRepository businessRepository;
    private final BusinessCategoryRepository categoryRepository;
    private final BusinessSourceRepository sourceRepository;
    private final GeocodingService geocodingService;
    private final FeedbackService feedbackService;
    private final MarketReportService reportService;
    private final MarketResearchProperties researchProperties;
    private final JdbcTemplate jdbcTemplate;
    private final String mailUsername;
    private final String supportEmail;

    public AdminController(UserRepository userRepository,
                           StartupIdeaRepository ideaRepository,
                           ValidationReportRepository reportRepository,
                           FeedbackTicketRepository feedbackRepository,
                           AdminAuditLogRepository auditLogRepository,
                           SubscriptionPlanRepository planRepository,
                           MarketResearchQueryRepository queryRepository,
                           MarketResearchItemRepository itemRepository,
                           BusinessRepository businessRepository,
                           BusinessCategoryRepository categoryRepository,
                           BusinessSourceRepository sourceRepository,
                           GeocodingService geocodingService,
                           FeedbackService feedbackService,
                           MarketReportService reportService,
                           MarketResearchProperties researchProperties,
                           JdbcTemplate jdbcTemplate,
                           @Value("${spring.mail.username:}") String mailUsername,
                           @Value("${firstcheck.support.email:}") String supportEmail) {
        this.userRepository = userRepository;
        this.ideaRepository = ideaRepository;
        this.reportRepository = reportRepository;
        this.feedbackRepository = feedbackRepository;
        this.auditLogRepository = auditLogRepository;
        this.planRepository = planRepository;
        this.queryRepository = queryRepository;
        this.itemRepository = itemRepository;
        this.businessRepository = businessRepository;
        this.categoryRepository = categoryRepository;
        this.sourceRepository = sourceRepository;
        this.geocodingService = geocodingService;
        this.feedbackService = feedbackService;
        this.reportService = reportService;
        this.researchProperties = researchProperties;
        this.jdbcTemplate = jdbcTemplate;
        this.mailUsername = mailUsername;
        this.supportEmail = supportEmail;
    }

    // 1. Admin Overview Dashboard (Daily / Weekly / Monthly + Health + Alerts)
    @GetMapping("/dashboard")
    public ResponseEntity<?> getDashboard(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        List<User> users = userRepository.findAll().stream()
                .filter(this::isStandardUser)
                .toList();
        List<StartupIdea> ideas = ideaRepository.findAll();
        List<ValidationReport> reports = reportRepository.findAll();
        List<FeedbackTicket> tickets = feedbackRepository.findAllByOrderByUpdatedAtDesc();
        List<MarketResearchQuery> queries = queryRepository.findAll();

        LocalDateTime now = LocalDateTime.now();
        LocalDateTime dayAgo = now.minusDays(1);
        LocalDateTime weekAgo = now.minusDays(7);
        LocalDateTime monthAgo = now.minusDays(30);

        long activeUsers = users.stream().filter(u -> !Boolean.FALSE.equals(u.getActive())).count();
        long inactiveUsers = users.size() - activeUsers;
        long newUsersToday = users.stream().filter(u -> u.getCreatedAt() != null && u.getCreatedAt().isAfter(dayAgo)).count();
        long newUsersWeek = users.stream().filter(u -> u.getCreatedAt() != null && u.getCreatedAt().isAfter(weekAgo)).count();
        long newUsersMonth = users.stream().filter(u -> u.getCreatedAt() != null && u.getCreatedAt().isAfter(monthAgo)).count();

        long openComplaints = tickets.stream().filter(t ->
                "Submitted".equalsIgnoreCase(t.getStatus()) || "Under Review".equalsIgnoreCase(t.getStatus())
                        || "Waiting for User".equalsIgnoreCase(t.getStatus()) || "Reopened".equalsIgnoreCase(t.getStatus())).count();
        long inProgressComplaints = tickets.stream().filter(t -> "In Progress".equalsIgnoreCase(t.getStatus())).count();
        long resolvedComplaints = tickets.stream().filter(t ->
                "Resolved".equalsIgnoreCase(t.getStatus()) || "Closed".equalsIgnoreCase(t.getStatus())).count();

        long failedSupportEmails = tickets.stream().filter(t -> !t.isSupportEmailSent()).count();
        long failedReports = reports.stream().filter(r -> !"Completed".equalsIgnoreCase(r.getStatus())).count();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("totalUsers", users.size());
        payload.put("activeUsers", activeUsers);
        payload.put("inactiveUsers", inactiveUsers);
        payload.put("newRegistrations", Map.of("daily", newUsersToday, "weekly", newUsersWeek, "monthly", newUsersMonth));
        payload.put("totalIdeas", ideas.size());
        payload.put("totalReports", reports.size());
        payload.put("failedReports", failedReports);
        payload.put("totalResearchSearches", queries.size());
        payload.put("totalResearchItems", itemRepository.count());
        payload.put("totalBusinessesDiscovered", businessRepository.count());
        payload.put("totalFeedback", tickets.size());
        payload.put("openComplaints", openComplaints);
        payload.put("inProgressComplaints", inProgressComplaints);
        payload.put("resolvedComplaints", resolvedComplaints);
        payload.put("failedSupportEmails", failedSupportEmails);
        payload.put("providerStatuses", buildProviderList());
        payload.put("recentActivities", auditLogRepository.findTop100ByOrderByCreatedAtDesc().stream().limit(15).toList());
        payload.put("recentTickets", tickets.stream().limit(8).toList());

        List<String> alerts = new ArrayList<>();
        if (failedSupportEmails > 0) {
            alerts.add(failedSupportEmails + " feedback ticket(s) failed support email delivery — retry available in Feedback Management.");
        }
        if (openComplaints > 0) {
            alerts.add(openComplaints + " open complaint(s) awaiting review or response.");
        }
        payload.put("alerts", alerts);

        return ResponseEntity.ok(payload);
    }

    // 2. User Management
    @GetMapping("/users")
    public ResponseEntity<?> listUsers(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        String st = status != null ? status.trim().toLowerCase(Locale.ROOT) : "";

        List<Map<String, Object>> result = userRepository.findAll().stream()
                .filter(this::isStandardUser)
                .filter(u -> q.isEmpty()
                        || (u.getFullName() != null && u.getFullName().toLowerCase(Locale.ROOT).contains(q))
                        || u.getEmail().toLowerCase(Locale.ROOT).contains(q))
                .filter(u -> st.isEmpty() || "all".equals(st)
                        || ("active".equals(st) && !Boolean.FALSE.equals(u.getActive()))
                        || ("inactive".equals(st) && Boolean.FALSE.equals(u.getActive())))
                .map(this::toSafeUserMap)
                .toList();

        return ResponseEntity.ok(result);
    }

    @GetMapping("/users/{userId}")
    public ResponseEntity<?> getUser(@PathVariable Long userId, Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        User target = userRepository.findById(userId).orElse(null);
        if (target == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "User not found"));
        }
        return ResponseEntity.ok(toSafeUserMap(target));
    }

    @PatchMapping("/users/{userId}/status")
    public ResponseEntity<?> updateUserStatus(
            @PathVariable Long userId,
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        User target = userRepository.findById(userId).orElse(null);
        if (target == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "User not found"));
        }
        if (target.getId().equals(admin.getId())) {
            return ResponseEntity.badRequest().body(Map.of("message", "Admins cannot deactivate their own account"));
        }

        boolean nextActive = body != null && body.get("active") != null
                ? Boolean.parseBoolean(String.valueOf(body.get("active")))
                : Boolean.FALSE.equals(target.getActive());

        target.setActive(nextActive);
        userRepository.save(target);
        recordAudit(admin.getEmail(), nextActive ? "ACTIVATE_USER" : "DEACTIVATE_USER",
                "USER", String.valueOf(target.getId()), "Changed active=" + nextActive + " for " + target.getEmail());

        return ResponseEntity.ok(toSafeUserMap(target));
    }

    @PatchMapping("/users/{userId}/plan")
    public ResponseEntity<?> updateUserPlan(
            @PathVariable Long userId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        User target = userRepository.findById(userId).orElse(null);
        if (target == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "User not found"));
        }
        String planCode = body != null && body.get("subscriptionPlan") != null
                ? body.get("subscriptionPlan").trim().toUpperCase(Locale.ROOT)
                : "FREE";
        target.setSubscriptionPlan(planCode);
        target.setSubscriptionStatus("ACTIVE");
        userRepository.save(target);
        recordAudit(admin.getEmail(), "UPDATE_USER_PLAN", "USER", String.valueOf(target.getId()),
                "Assigned plan " + planCode + " to " + target.getEmail());
        return ResponseEntity.ok(toSafeUserMap(target));
    }

    // 3. Read-Only User Dashboard Viewer (with mandatory Audit Log!)
    @GetMapping("/users/{userId}/dashboard")
    public ResponseEntity<?> viewUserDashboard(@PathVariable Long userId, Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        User target = userRepository.findById(userId).orElse(null);
        if (target == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "User not found"));
        }

        recordAudit(admin.getEmail(), "VIEW_USER_DASHBOARD", "USER", String.valueOf(target.getId()),
                "Read-only support view of " + target.getEmail());

        List<StartupIdea> ideas = ideaRepository.findByUserIdOrderByUpdatedAtDesc(target.getId());
        List<ValidationReport> reports = reportRepository.findByUserIdOrderByCreatedAtDesc(target.getId());
        List<FeedbackTicket> tickets = feedbackRepository.findByUserIdOrderByUpdatedAtDesc(target.getId());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("readOnlyBanner", "Admin viewing this user's account (Read-Only Support Mode)");
        payload.put("viewedByAdmin", admin.getEmail());
        payload.put("viewedAt", LocalDateTime.now().toString());
        payload.put("user", toSafeUserMap(target));
        payload.put("ideas", ideas);
        payload.put("reports", reports);
        payload.put("feedbackTickets", tickets);
        return ResponseEntity.ok(payload);
    }

    // 4. Ideas & Reports Management
    @GetMapping("/ideas")
    public ResponseEntity<?> listAllIdeas(
            @RequestParam(required = false) String search,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        List<Map<String, Object>> result = ideaRepository.findAll().stream()
                .filter(i -> q.isEmpty()
                        || (i.getName() != null && i.getName().toLowerCase(Locale.ROOT).contains(q))
                        || (i.getCategory() != null && i.getCategory().toLowerCase(Locale.ROOT).contains(q)))
                .map(i -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", i.getId());
                    m.put("name", i.getName());
                    m.put("category", i.getCategory());
                    m.put("location", i.getLocation());
                    m.put("status", i.getStatus());
                    m.put("validationScore", i.getValidationScore());
                    m.put("ownerEmail", i.getUser() != null ? i.getUser().getEmail() : "N/A");
                    m.put("updatedAt", i.getUpdatedAt());
                    return m;
                })
                .toList();
        return ResponseEntity.ok(result);
    }

    @GetMapping("/reports")
    public ResponseEntity<?> listAllReports(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        List<Map<String, Object>> list = reportRepository.findAll().stream()
                .sorted(java.util.Comparator.comparing(ValidationReport::getCreatedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", r.getId());
                    m.put("title", r.getTitle());
                    m.put("reportType", r.getReportType());
                    m.put("targetCity", r.getTargetCity());
                    m.put("opportunityScore", r.getOpportunityScore());
                    m.put("topCompetitor1", r.getTopCompetitor1());
                    m.put("topCompetitor2", r.getTopCompetitor2());
                    m.put("researchResultCount", r.getResearchResultCount());
                    m.put("competitorCount", r.getCompetitorCount());
                    m.put("status", r.getStatus());
                    m.put("ownerEmail", r.getUser() != null ? r.getUser().getEmail() : "N/A");
                    m.put("createdAt", r.getCreatedAt());
                    return m;
                })
                .toList();
        return ResponseEntity.ok(list);
    }

    @PostMapping("/reports/{id}/reprocess")
    public ResponseEntity<?> reprocessReport(@PathVariable Long id, Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        ValidationReport existing = reportRepository.findById(id).orElse(null);
        if (existing == null || existing.getUser() == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Report not found"));
        }

        MarketReportRequest req = new MarketReportRequest();
        req.setIdeaId(existing.getIdeaId());
        req.setIdeaName(existing.getTitle());
        req.setTargetCity(existing.getTargetCity() != null ? existing.getTargetCity() : "Jaipur");
        req.setReportType(existing.getReportType());
        var regenerated = reportService.generateReport(existing.getUser(), req);
        recordAudit(admin.getEmail(), "REPROCESS_REPORT", "REPORT", String.valueOf(id),
                "Regenerated report -> new id=" + regenerated.getReportId());
        return ResponseEntity.ok(regenerated);
    }

    // 5. Research Providers & City Coverage
    @GetMapping("/research/providers")
    public ResponseEntity<?> getResearchProviders(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        return ResponseEntity.ok(Map.of(
                "providers", buildProviderList(),
                "totalQueriesCached", queryRepository.count(),
                "totalResearchItems", itemRepository.count(),
                "recentQueries", queryRepository.findAll().stream()
                        .sorted((a, b) -> b.getRetrievedAt().compareTo(a.getRetrievedAt()))
                        .limit(20)
                        .toList()
        ));
    }

    @PatchMapping("/research/providers/{provider}/toggle")
    public ResponseEntity<?> toggleProvider(
            @PathVariable String provider,
            @RequestBody(required = false) Map<String, Boolean> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        boolean enabled = body != null && body.get("enabled") != null ? body.get("enabled") : true;
        switch (provider.toUpperCase(Locale.ROOT)) {
            case "BRAVE" -> researchProperties.getBrave().setEnabled(enabled);
            case "TAVILY" -> researchProperties.getTavily().setEnabled(enabled);
            case "HACKER_NEWS" -> researchProperties.getHackerNews().setEnabled(enabled);
            case "STACK_EXCHANGE" -> researchProperties.getStackExchange().setEnabled(enabled);
            default -> {
                return ResponseEntity.badRequest().body(Map.of("message", "Provider toggle unsupported: " + provider));
            }
        }
        recordAudit(admin.getEmail(), "TOGGLE_PROVIDER", "PROVIDER", provider.toUpperCase(Locale.ROOT),
                "Set enabled=" + enabled);
        return ResponseEntity.ok(buildProviderList());
    }

    @GetMapping("/research/coverage")
    public ResponseEntity<?> getCityCoverage(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        List<Business> all = businessRepository.findAll();
        Map<String, Long> byCity = all.stream()
                .collect(Collectors.groupingBy(
                        b -> b.getCity() != null && !b.getCity().isBlank() ? b.getCity() : "Unspecified",
                        Collectors.counting()));
        List<Map<String, Object>> coverage = byCity.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .map(e -> Map.<String, Object>of(
                        "city", e.getKey(),
                        "businessCount", e.getValue(),
                        "coverageStatus", e.getValue() >= 20 ? "Good" : (e.getValue() >= 5 ? "Moderate" : "Low Coverage")
                ))
                .toList();
        return ResponseEntity.ok(coverage);
    }

    // 5b. Admin Manual Business Management
    @GetMapping("/businesses")
    public ResponseEntity<?> listAdminBusinesses(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        List<Map<String, Object>> items = businessRepository.findAll().stream()
                .sorted((a, b) -> {
                    LocalDateTime ta = a.getUpdatedAt();
                    LocalDateTime tb = b.getUpdatedAt();
                    if (ta == null && tb == null) return 0;
                    if (ta == null) return 1;
                    if (tb == null) return -1;
                    return tb.compareTo(ta);
                })
                .limit(100)
                .map(b -> {
                    BusinessSource src = sourceRepository.findByBusinessId(b.getId()).stream().findFirst().orElse(null);
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("id", b.getId());
                    row.put("name", b.getName());
                    row.put("categoryCode", b.getCategory() != null ? b.getCategory().getCode() : "OFFICE_OTHER");
                    row.put("categoryName", b.getCategory() != null ? b.getCategory().getName() : "Offices & Other Businesses");
                    row.put("city", b.getCity() != null ? b.getCity() : "");
                    row.put("state", b.getState() != null ? b.getState() : "");
                    row.put("pinCode", b.getPinCode() != null ? b.getPinCode() : "");
                    row.put("address", b.getAddress() != null ? b.getAddress() : "");
                    row.put("phone", b.getPhone() != null ? b.getPhone() : "");
                    row.put("website", b.getWebsite() != null ? b.getWebsite() : "");
                    row.put("openingHours", b.getOpeningHours() != null ? b.getOpeningHours() : "");
                    row.put("latitude", b.getLatitude());
                    row.put("longitude", b.getLongitude());
                    row.put("sourceName", src != null ? src.getSourceName() : "UNKNOWN");
                    row.put("updatedAt", b.getUpdatedAt());
                    return row;
                })
                .toList();

        return ResponseEntity.ok(Map.of(
                "businesses", items,
                "categories", categoryRepository.findAll()
        ));
    }

    @PostMapping("/businesses")
    public ResponseEntity<?> addBusinessManually(
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        if (body == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Business details are required"));
        }

        String name = body.get("name") != null ? body.get("name").toString().trim() : "";
        String city = body.get("city") != null ? body.get("city").toString().trim() : "";
        if (name.isBlank() || city.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("message", "Business name and city are required"));
        }

        String catCode = body.get("categoryCode") != null
                ? body.get("categoryCode").toString().trim().toUpperCase(Locale.ROOT)
                : "OFFICE_OTHER";
        BusinessCategory category = categoryRepository.findByCode(catCode)
                .orElseGet(() -> categoryRepository.findByCode("OFFICE_OTHER").orElse(null));

        Double lat = body.get("latitude") instanceof Number n1 ? n1.doubleValue() : null;
        Double lon = body.get("longitude") instanceof Number n2 ? n2.doubleValue() : null;
        String state = body.get("state") != null ? body.get("state").toString().trim() : "";
        String pinCode = body.get("pinCode") != null ? body.get("pinCode").toString().trim() : "";

        if (lat == null || lon == null) {
            try {
                LocationRequest locReq = new LocationRequest();
                locReq.setCity(city);
                if (!state.isBlank()) locReq.setState(state);
                if (!pinCode.isBlank()) locReq.setPinCode(pinCode);
                locReq.setCountry("India");
                LocationResponse resolved = geocodingService.resolveLocation(locReq);
                lat = resolved.getLatitude();
                lon = resolved.getLongitude();
                if (state.isBlank() && resolved.getState() != null) {
                    state = resolved.getState();
                }
            } catch (Exception ex) {
                lat = 23.2599;
                lon = 77.4126;
            }
        }

        Business biz = new Business();
        biz.setName(name);
        biz.setCategory(category);
        biz.setBusinessType(body.get("businessType") != null ? body.get("businessType").toString().trim() : "Local Business");
        biz.setCity(city);
        biz.setState(state.isBlank() ? "India" : state);
        biz.setPinCode(pinCode.isBlank() ? null : pinCode);
        biz.setAddress(body.get("address") != null ? body.get("address").toString().trim() : city);
        biz.setPhone(body.get("phone") != null ? body.get("phone").toString().trim() : null);
        biz.setWebsite(body.get("website") != null ? body.get("website").toString().trim() : null);
        biz.setOpeningHours(body.get("openingHours") != null ? body.get("openingHours").toString().trim() : null);
        biz.setLatitude(lat);
        biz.setLongitude(lon);
        biz.setCreatedAt(LocalDateTime.now());
        biz.setUpdatedAt(LocalDateTime.now());
        Business saved = businessRepository.save(biz);

        BusinessSource source = new BusinessSource();
        source.setBusiness(saved);
        source.setSourceName("ADMIN_MANUAL");
        source.setSourceRecordId("manual-" + saved.getId() + "-" + System.currentTimeMillis());
        source.setSourceUrl(saved.getWebsite());
        source.setAttribution("FirstCheck Admin Curated");
        source.setRetrievedAt(LocalDateTime.now());
        sourceRepository.save(source);

        recordAudit(admin.getEmail(), "ADD_BUSINESS_MANUAL", "BUSINESS", String.valueOf(saved.getId()),
                "Added " + saved.getName() + " in " + saved.getCity());

        return ResponseEntity.status(HttpStatus.CREATED).body(Map.of(
                "message", "Business added successfully",
                "id", saved.getId(),
                "name", saved.getName(),
                "city", saved.getCity(),
                "latitude", saved.getLatitude(),
                "longitude", saved.getLongitude()
        ));
    }

    @DeleteMapping("/businesses/{id}")
    public ResponseEntity<?> deleteAdminBusiness(@PathVariable Long id, Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        Business biz = businessRepository.findById(id).orElse(null);
        if (biz == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Business not found"));
        }
        sourceRepository.deleteAll(sourceRepository.findByBusinessId(id));
        businessRepository.delete(biz);
        recordAudit(admin.getEmail(), "DELETE_BUSINESS_MANUAL", "BUSINESS", String.valueOf(id),
                "Deleted " + biz.getName());
        return ResponseEntity.ok(Map.of("message", "Business deleted"));
    }

    // 6. Admin Feedback Management
    @GetMapping("/feedback")
    public ResponseEntity<?> listAllFeedback(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String category,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        String st = status != null ? status.trim() : "";
        String cat = category != null ? category.trim() : "";

        List<FeedbackTicket> filtered = feedbackRepository.findAllByOrderByUpdatedAtDesc().stream()
                .filter(t -> q.isEmpty()
                        || (t.getTicketId() != null && t.getTicketId().toLowerCase(Locale.ROOT).contains(q))
                        || (t.getUserEmail() != null && t.getUserEmail().toLowerCase(Locale.ROOT).contains(q))
                        || (t.getSubject() != null && t.getSubject().toLowerCase(Locale.ROOT).contains(q)))
                .filter(t -> st.isEmpty() || "All".equalsIgnoreCase(st)
                        || (t.getStatus() != null && t.getStatus().equalsIgnoreCase(st)))
                .filter(t -> cat.isEmpty() || "All".equalsIgnoreCase(cat)
                        || (t.getFeedbackType() != null && t.getFeedbackType().equalsIgnoreCase(cat)))
                .toList();

        return ResponseEntity.ok(filtered);
    }

    @GetMapping("/feedback/{ticketId}")
    public ResponseEntity<?> getFeedbackDetail(@PathVariable String ticketId, Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);
        try {
            return ResponseEntity.ok(feedbackService.getTicketDetailsForAdmin(ticketId));
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", ex.getMessage()));
        }
    }

    @PatchMapping("/feedback/{ticketId}/status")
    public ResponseEntity<?> updateFeedbackStatus(
            @PathVariable String ticketId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        try {
            String status = body != null ? body.get("status") : null;
            String message = body != null ? body.get("message") : null;
            String internalNotes = body != null ? body.get("internalNotes") : null;
            String assignedAdmin = body != null ? body.get("assignedAdmin") : null;

            FeedbackTicket updated = feedbackService.updateTicketByAdmin(
                    ticketId, admin, status, message, internalNotes, assignedAdmin);
            recordAudit(admin.getEmail(), "UPDATE_TICKET_STATUS", "FEEDBACK", ticketId,
                    "Status -> " + updated.getStatus());
            return ResponseEntity.ok(updated);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/feedback/{ticketId}/reply")
    public ResponseEntity<?> replyToFeedback(
            @PathVariable String ticketId,
            @RequestBody(required = false) Map<String, String> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        try {
            String msg = body != null ? body.get("message") : null;
            var saved = feedbackService.addAdminReply(ticketId, admin, msg);
            recordAudit(admin.getEmail(), "REPLY_TICKET", "FEEDBACK", ticketId, "Admin sent reply");
            return ResponseEntity.status(HttpStatus.CREATED).body(saved);
        } catch (IllegalArgumentException ex) {
            return ResponseEntity.badRequest().body(Map.of("message", ex.getMessage()));
        }
    }

    @PostMapping("/feedback/{ticketId}/retry-email")
    public ResponseEntity<?> retryFeedbackEmail(@PathVariable String ticketId, Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        FeedbackTicket updated = feedbackService.retrySupportEmail(ticketId);
        recordAudit(admin.getEmail(), "RETRY_TICKET_EMAIL", "FEEDBACK", ticketId,
                "supportEmailSent=" + updated.isSupportEmailSent());
        return ResponseEntity.ok(updated);
    }

    // 7. Subscription Management
    @GetMapping("/subscriptions")
    public ResponseEntity<?> listSubscriptions(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        List<SubscriptionPlan> plans = planRepository.findAll();
        Map<String, Long> userCounts = userRepository.findAll().stream()
                .filter(this::isStandardUser)
                .collect(Collectors.groupingBy(
                        u -> u.getSubscriptionPlan() != null ? u.getSubscriptionPlan() : "FREE",
                        Collectors.counting()));
        return ResponseEntity.ok(Map.of(
                "plans", plans,
                "userCountsByPlan", userCounts,
                "paymentGatewayStatus", "NOT_INTEGRATED (manual/admin plan assignment only; no live billing)"
        ));
    }

    @PutMapping("/subscriptions/{id}")
    public ResponseEntity<?> updatePlan(
            @PathVariable Long id,
            @RequestBody Map<String, Object> body,
            Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        SubscriptionPlan plan = planRepository.findById(id).orElse(null);
        if (plan == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND).body(Map.of("message", "Plan not found"));
        }
        if (body.get("monthlyPriceInr") instanceof Number p) plan.setMonthlyPriceInr(p.intValue());
        if (body.get("ideaLimit") instanceof Number il) plan.setIdeaLimit(il.intValue());
        if (body.get("reportLimit") instanceof Number rl) plan.setReportLimit(rl.intValue());
        if (body.get("features") != null) plan.setFeatures(body.get("features").toString());
        if (body.get("active") != null) plan.setActive(Boolean.parseBoolean(String.valueOf(body.get("active"))));
        SubscriptionPlan saved = planRepository.save(plan);
        recordAudit(admin.getEmail(), "UPDATE_SUBSCRIPTION_PLAN", "PLAN", plan.getCode(),
                "Updated price=" + saved.getMonthlyPriceInr());
        return ResponseEntity.ok(saved);
    }

    // 8. System Health & Audit Logs & CSV Export
    @GetMapping("/system/health")
    public ResponseEntity<?> getSystemHealth(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        boolean dbUp = false;
        long dbLatencyMs = -1;
        long t0 = System.currentTimeMillis();
        try {
            jdbcTemplate.queryForObject("SELECT 1", Integer.class);
            dbUp = true;
            dbLatencyMs = System.currentTimeMillis() - t0;
        } catch (Exception ignored) {}

        Map<String, Object> health = new LinkedHashMap<>();
        health.put("backendStatus", "UP");
        health.put("databaseStatus", dbUp ? "UP" : "DOWN");
        health.put("databaseLatencyMs", dbLatencyMs);
        health.put("emailConfigured", mailUsername != null && !mailUsername.isBlank());
        health.put("supportEmailConfigured", supportEmail != null && !supportEmail.isBlank());
        health.put("providers", buildProviderList());
        health.put("checkedAt", LocalDateTime.now().toString());
        return ResponseEntity.ok(health);
    }

    @GetMapping("/audit-logs")
    public ResponseEntity<?> getAuditLogs(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);
        return ResponseEntity.ok(auditLogRepository.findTop100ByOrderByCreatedAtDesc());
    }

    @GetMapping("/export/csv")
    public ResponseEntity<?> exportPlatformCsv(Authentication authentication) {
        User admin = requireAdmin(authentication);
        if (admin == null) return forbiddenResponse(authentication);

        StringBuilder csv = new StringBuilder("Type,ID,TitleOrEmail,Status,Date\n");
        for (User u : userRepository.findAll().stream().filter(this::isStandardUser).toList()) {
            csv.append("USER,").append(u.getId()).append(",").append(escapeCsv(u.getEmail())).append(",")
                    .append(!Boolean.FALSE.equals(u.getActive()) ? "ACTIVE" : "INACTIVE").append(",")
                    .append(u.getCreatedAt()).append("\n");
        }
        for (FeedbackTicket f : feedbackRepository.findAllByOrderByUpdatedAtDesc()) {
            csv.append("FEEDBACK,").append(f.getTicketId()).append(",").append(escapeCsv(f.getSubject())).append(",")
                    .append(escapeCsv(f.getStatus())).append(",").append(f.getCreatedAt()).append("\n");
        }
        recordAudit(admin.getEmail(), "EXPORT_ADMIN_CSV", "PLATFORM", "ALL", "Exported platform CSV");

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"firstcheck-admin-export.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv.toString().getBytes(StandardCharsets.UTF_8));
    }

    private List<Map<String, Object>> buildProviderList() {
        List<Map<String, Object>> list = new ArrayList<>();
        list.add(providerInfo("OPENSTREETMAP_OVERPASS", true, true, "Public API (no key)"));
        list.add(providerInfo("INDIA_POST_PIN", true, true, "Official India PIN Code API (no key)"));
        list.add(providerInfo("WORLD_BANK_INDIA", true, true, "World Bank India Macro API (no key)"));
        list.add(providerInfo("INDIA_NEWS", true, true, "Google News India RSS (no key)"));
        list.add(providerInfo("ITUNES_APPS", true, true, "Public India Store API (no key)"));
        list.add(providerInfo("WIKIPEDIA", true, true, "Public API (no key)"));
        list.add(providerInfo("OPENALEX", true, true, "Public API (no key)"));
        list.add(providerInfo("DUCKDUCKGO", true, true, "Public API (no key)"));
        list.add(providerInfo("HACKER_NEWS", researchProperties.getHackerNews().isEnabled(), true, "Public API (no key)"));
        list.add(providerInfo("STACK_EXCHANGE", researchProperties.getStackExchange().isEnabled(), true, "Public API (300/day anon)"));
        boolean braveKey = researchProperties.getBrave().getApiKey() != null && !researchProperties.getBrave().getApiKey().isBlank();
        if (braveKey) {
            list.add(providerInfo("BRAVE", researchProperties.getBrave().isEnabled(), true, "API key configured"));
        }
        boolean tavilyKey = researchProperties.getTavily().getApiKey() != null && !researchProperties.getTavily().getApiKey().isBlank();
        if (tavilyKey) {
            list.add(providerInfo("TAVILY", researchProperties.getTavily().isEnabled(), true, "API key configured"));
        }
        return list;
    }

    private Map<String, Object> providerInfo(String name, boolean enabled, boolean configured, String note) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("provider", name);
        m.put("enabled", enabled);
        m.put("configured", configured);
        m.put("status", !enabled ? "DISABLED" : (configured ? "READY" : "UNCONFIGURED"));
        m.put("note", note);
        return m;
    }

    private Map<String, Object> toSafeUserMap(User u) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", u.getId());
        m.put("fullName", u.getFullName() != null ? u.getFullName() : "");
        m.put("email", u.getEmail());
        m.put("role", u.getRole() != null ? u.getRole() : "USER");
        m.put("active", !Boolean.FALSE.equals(u.getActive()));
        m.put("subscriptionPlan", u.getSubscriptionPlan() != null ? u.getSubscriptionPlan() : "FREE");
        m.put("subscriptionStatus", u.getSubscriptionStatus() != null ? u.getSubscriptionStatus() : "ACTIVE");
        m.put("phone", u.getPhone() != null ? u.getPhone() : "");
        m.put("createdAt", u.getCreatedAt());
        return m;
    }

    private void recordAudit(String adminEmail, String action, String targetType, String targetId, String details) {
        AdminAuditLog logEntry = new AdminAuditLog();
        logEntry.setAdminEmail(adminEmail);
        logEntry.setAction(action);
        logEntry.setTargetType(targetType);
        logEntry.setTargetId(targetId);
        logEntry.setDetails(details);
        logEntry.setCreatedAt(LocalDateTime.now());
        auditLogRepository.save(logEntry);
    }

    private boolean isStandardUser(User user) {
        return user != null && !"ADMIN".equalsIgnoreCase(user.getRole());
    }

    private User requireAdmin(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        User user = userRepository.findByEmail(authentication.getName()).orElse(null);
        if (user == null || !"ADMIN".equalsIgnoreCase(user.getRole())) {
            return null;
        }
        return user;
    }

    private ResponseEntity<?> forbiddenResponse(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED).body(Map.of("message", "Please log in first"));
        }
        return ResponseEntity.status(HttpStatus.FORBIDDEN).body(Map.of("message", "Admin access required"));
    }

    private String escapeCsv(String s) {
        if (s == null) return "";
        return "\"" + s.replace("\"", "\"\"") + "\"";
    }
}
