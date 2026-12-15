package com.mycompany.controller;

import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.UserRepository;
import com.mycompany.dto.report.MarketReportRequest;
import com.mycompany.entity.AnalysisJob;
import com.mycompany.entity.User;
import com.mycompany.service.AnalysisJobService;
import com.mycompany.service.SubscriptionEntitlementService;

@RestController
@RequestMapping("/api/analyses")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" }, allowCredentials = "true")
public class AnalysisJobController {

    private final AnalysisJobService jobService;
    private final UserRepository userRepository;
    private final SubscriptionEntitlementService entitlementService;

    public AnalysisJobController(AnalysisJobService jobService,
                                 UserRepository userRepository,
                                 SubscriptionEntitlementService entitlementService) {
        this.jobService = jobService;
        this.userRepository = userRepository;
        this.entitlementService = entitlementService;
    }

    @PostMapping
    public ResponseEntity<?> queueAnalysis(
            @RequestBody(required = false) MarketReportRequest request,
            Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }
        if (request == null || (request.getIdeaId() == null && (request.getIdeaName() == null || request.getIdeaName().isBlank()))) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Provide ideaId or ideaName to queue analysis"));
        }
        if (!entitlementService.canGenerateReport(user)) {
            int limit = entitlementService.getReportLimit(user);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "code", "PREMIUM_REQUIRED",
                            "message", "Free plan limit reached (" + limit + " reports). Upgrade to Premium to queue more analyses."
                    ));
        }
        AnalysisJob job = jobService.enqueueJob(user, request);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(job);
    }

    @GetMapping
    public ResponseEntity<?> listJobs(Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }
        return ResponseEntity.ok(jobService.listUserJobs(user.getId()));
    }

    @GetMapping("/{jobId}")
    public ResponseEntity<?> getJob(@PathVariable Long jobId, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }
        AnalysisJob job = jobService.getUserJob(jobId, user.getId());
        if (job == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Analysis job not found"));
        }
        return ResponseEntity.ok(job);
    }

    private User resolveUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return userRepository.findByEmail(authentication.getName()).orElse(null);
    }
}
