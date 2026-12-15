package com.mycompany.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.stereotype.Service;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.SubscriptionPlanRepository;
import com.mycompany.Repository.ValidationReportRepository;
import com.mycompany.dto.report.MarketReportResponse;
import com.mycompany.entity.SubscriptionPlan;
import com.mycompany.entity.User;

@Service
public class SubscriptionEntitlementService {

    private final SubscriptionPlanRepository planRepository;
    private final StartupIdeaRepository ideaRepository;
    private final ValidationReportRepository reportRepository;

    public SubscriptionEntitlementService(SubscriptionPlanRepository planRepository,
                                          StartupIdeaRepository ideaRepository,
                                          ValidationReportRepository reportRepository) {
        this.planRepository = planRepository;
        this.ideaRepository = ideaRepository;
        this.reportRepository = reportRepository;
    }

    public boolean isPremium(User user) {
        if (user == null) {
            return false;
        }
        if ("ADMIN".equalsIgnoreCase(user.getRole())) {
            return true;
        }
        String plan = user.getSubscriptionPlan() != null ? user.getSubscriptionPlan().trim().toUpperCase(Locale.ROOT) : "FREE";
        String status = user.getSubscriptionStatus() != null ? user.getSubscriptionStatus().trim().toUpperCase(Locale.ROOT) : "ACTIVE";
        return "PREMIUM".equals(plan) && "ACTIVE".equals(status);
    }

    public int getIdeaLimit(User user) {
        String code = isPremium(user) ? "PREMIUM" : "FREE";
        return planRepository.findByCode(code)
                .map(SubscriptionPlan::getIdeaLimit)
                .orElse("PREMIUM".equals(code) ? 100 : 3);
    }

    public int getReportLimit(User user) {
        String code = isPremium(user) ? "PREMIUM" : "FREE";
        return planRepository.findByCode(code)
                .map(SubscriptionPlan::getReportLimit)
                .orElse("PREMIUM".equals(code) ? 200 : 5);
    }

    public boolean canCreateIdea(User user) {
        return ideaRepository.countByUserId(user.getId()) < getIdeaLimit(user);
    }

    public boolean canGenerateReport(User user) {
        return reportRepository.countByUserId(user.getId()) < getReportLimit(user);
    }

    public Map<String, Object> getUsageSummary(User user) {
        boolean premium = isPremium(user);
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("plan", premium ? "PREMIUM" : "FREE");
        map.put("status", user.getSubscriptionStatus() != null ? user.getSubscriptionStatus() : "ACTIVE");
        map.put("isPremium", premium);
        map.put("ideasUsed", ideaRepository.countByUserId(user.getId()));
        map.put("ideaLimit", getIdeaLimit(user));
        map.put("reportsUsed", reportRepository.countByUserId(user.getId()));
        map.put("reportLimit", getReportLimit(user));
        return map;
    }

    public MarketReportResponse applyEntitlements(User user, MarketReportResponse report) {
        if (report == null) {
            return null;
        }
        if (isPremium(user)) {
            report.setPremiumLocked(false);
            return report;
        }
        report.setPremiumLocked(true);
        if (report.getCompetitorDiscovery() != null && report.getCompetitorDiscovery().size() > 3) {
            report.setCompetitorDiscovery(List.copyOf(report.getCompetitorDiscovery().subList(0, 3)));
        }
        report.setTopCompetitors(List.of());
        report.setProsAndCons(List.of());
        report.setCustomerReviewAnalysis(null);
        report.setFeatureComparison(List.of());
        report.setPricingAnalysis(null);
        report.setMarketOpportunities(List.of());
        report.setSwotAnalysis(null);
        report.setRecommendations(null);
        return report;
    }
}
