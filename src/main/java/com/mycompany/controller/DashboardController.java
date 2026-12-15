package com.mycompany.controller;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.Repository.ValidationReportRepository;
import com.mycompany.entity.StartupIdea;
import com.mycompany.entity.User;
import com.mycompany.entity.ValidationReport;
import com.mycompany.marketresearch.entity.Business;
import com.mycompany.marketresearch.entity.MarketResearchItem;
import com.mycompany.marketresearch.entity.MarketResearchQuery;
import com.mycompany.marketresearch.repository.BusinessRepository;
import com.mycompany.marketresearch.repository.MarketResearchItemRepository;
import com.mycompany.marketresearch.repository.MarketResearchQueryRepository;

@RestController
@RequestMapping("/api")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" }, allowCredentials = "true")
public class DashboardController {

    private final UserRepository userRepository;
    private final StartupIdeaRepository ideaRepository;
    private final ValidationReportRepository reportRepository;
    private final MarketResearchQueryRepository queryRepository;
    private final MarketResearchItemRepository itemRepository;
    private final BusinessRepository businessRepository;

    public DashboardController(UserRepository userRepository,
                               StartupIdeaRepository ideaRepository,
                               ValidationReportRepository reportRepository,
                               MarketResearchQueryRepository queryRepository,
                               MarketResearchItemRepository itemRepository,
                               BusinessRepository businessRepository) {
        this.userRepository = userRepository;
        this.ideaRepository = ideaRepository;
        this.reportRepository = reportRepository;
        this.queryRepository = queryRepository;
        this.itemRepository = itemRepository;
        this.businessRepository = businessRepository;
    }

    @GetMapping("/dashboard/summary")
    public ResponseEntity<?> getDashboardSummary(Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        List<StartupIdea> ideas = ideaRepository.findByUserIdOrderByUpdatedAtDesc(user.getId());
        List<ValidationReport> reports = reportRepository.findByUserIdOrderByCreatedAtDesc(user.getId());
        List<MarketResearchQuery> queries = queryRepository.findAll();
        long researchItemsCount = itemRepository.count();
        long businessesCount = businessRepository.count();

        long highPotentialCount = ideas.stream()
                .filter(i -> "High potential".equalsIgnoreCase(i.getStatus())
                        || "Validated".equalsIgnoreCase(i.getStatus()))
                .count();

        List<Integer> scores = ideas.stream()
                .map(StartupIdea::getValidationScore)
                .filter(s -> s != null)
                .toList();

        Integer averageScore = scores.isEmpty()
                ? null
                : (int) Math.round(scores.stream().mapToInt(Integer::intValue).average().orElse(0));

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("totalIdeas", ideas.size());
        payload.put("validatedIdeas", highPotentialCount);
        payload.put("averageScore", averageScore);
        payload.put("researchQueries", queries.size());
        payload.put("researchResults", researchItemsCount);
        payload.put("competitorsTracked", businessesCount);
        payload.put("totalReports", reports.size());
        payload.put("recentIdeas", ideas.stream().limit(5).toList());
        payload.put("recentResearch", queries.stream()
                .sorted(java.util.Comparator.comparing(MarketResearchQuery::getRetrievedAt,
                        java.util.Comparator.nullsLast(java.util.Comparator.reverseOrder())))
                .limit(5)
                .toList());

        return ResponseEntity.ok(payload);
    }

    @GetMapping("/analytics/summary")
    public ResponseEntity<?> getAnalyticsSummary(Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        List<StartupIdea> ideas = ideaRepository.findByUserIdOrderByUpdatedAtDesc(user.getId());
        List<MarketResearchItem> items = itemRepository.findAll();
        List<Business> businesses = businessRepository.findAll();
        List<ValidationReport> reports = reportRepository.findByUserIdOrderByCreatedAtDesc(user.getId());

        long highPotential = ideas.stream()
                .filter(i -> "High potential".equalsIgnoreCase(i.getStatus())
                        || "Validated".equalsIgnoreCase(i.getStatus()))
                .count();

        List<Integer> scores = ideas.stream()
                .map(StartupIdea::getValidationScore)
                .filter(s -> s != null)
                .toList();
        Integer averageScore = scores.isEmpty()
                ? null
                : (int) Math.round(scores.stream().mapToInt(Integer::intValue).average().orElse(0));

        Map<String, Long> byProvider = items.stream()
                .collect(Collectors.groupingBy(MarketResearchItem::getProvider, Collectors.counting()));
        List<Map<String, Object>> providerBreakdown = byProvider.entrySet().stream()
                .map(e -> Map.<String, Object>of("name", e.getKey(), "count", e.getValue()))
                .toList();

        Map<String, Long> byBizCategory = businesses.stream()
                .collect(Collectors.groupingBy(
                        b -> b.getCategory() != null ? b.getCategory().getName() : "Uncategorized",
                        Collectors.counting()));
        List<Map<String, Object>> businessBreakdown = byBizCategory.entrySet().stream()
                .map(e -> Map.<String, Object>of("name", e.getKey(), "count", e.getValue()))
                .toList();

        Map<String, Long> byIdeaCategory = ideas.stream()
                .collect(Collectors.groupingBy(StartupIdea::getCategory, Collectors.counting()));
        List<Map<String, Object>> ideaCategoryBreakdown = byIdeaCategory.entrySet().stream()
                .map(e -> Map.<String, Object>of("name", e.getKey(), "count", e.getValue()))
                .toList();

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("totalIdeas", ideas.size());
        payload.put("highPotentialIdeas", highPotential);
        payload.put("averageScore", averageScore);
        payload.put("totalResearchQueries", queryRepository.count());
        payload.put("totalResearchItems", items.size());
        payload.put("totalCompetitors", businesses.size());
        payload.put("totalReports", reports.size());
        payload.put("researchByProvider", providerBreakdown);
        payload.put("businessesByCategory", businessBreakdown);
        payload.put("ideasByCategory", ideaCategoryBreakdown);

        return ResponseEntity.ok(payload);
    }

    private User resolveUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return userRepository.findByEmail(authentication.getName()).orElse(null);
    }
}
