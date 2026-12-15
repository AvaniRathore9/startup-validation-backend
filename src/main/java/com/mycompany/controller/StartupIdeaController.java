package com.mycompany.controller;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.entity.StartupIdea;
import com.mycompany.entity.User;
import com.mycompany.service.SubscriptionEntitlementService;

@RestController
@RequestMapping("/api/ideas")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" }, allowCredentials = "true")
public class StartupIdeaController {

    private final StartupIdeaRepository ideaRepository;
    private final UserRepository userRepository;
    private final SubscriptionEntitlementService entitlementService;

    public StartupIdeaController(StartupIdeaRepository ideaRepository,
                                 UserRepository userRepository,
                                 SubscriptionEntitlementService entitlementService) {
        this.ideaRepository = ideaRepository;
        this.userRepository = userRepository;
        this.entitlementService = entitlementService;
    }

    @GetMapping
    public ResponseEntity<?> listIdeas(
            @RequestParam(required = false) String search,
            @RequestParam(required = false) String status,
            Authentication authentication) {

        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        List<StartupIdea> ideas = ideaRepository.findByUserIdOrderByUpdatedAtDesc(user.getId());
        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";
        String st = status != null ? status.trim() : "";

        List<StartupIdea> filtered = ideas.stream()
                .filter(idea -> q.isEmpty()
                        || (idea.getName() != null && idea.getName().toLowerCase(Locale.ROOT).contains(q))
                        || (idea.getCategory() != null && idea.getCategory().toLowerCase(Locale.ROOT).contains(q))
                        || (idea.getDescription() != null && idea.getDescription().toLowerCase(Locale.ROOT).contains(q)))
                .filter(idea -> st.isEmpty() || "All".equalsIgnoreCase(st)
                        || (idea.getStatus() != null && idea.getStatus().equalsIgnoreCase(st)))
                .toList();

        return ResponseEntity.ok(filtered);
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> getIdea(@PathVariable Long id, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        return ideaRepository.findByIdAndUserId(id, user.getId())
                .<ResponseEntity<?>>map(ResponseEntity::ok)
                .orElseGet(() -> ResponseEntity.status(HttpStatus.NOT_FOUND)
                        .body(Map.of("message", "Idea not found")));
    }

    @PostMapping
    public ResponseEntity<?> createIdea(
            @RequestBody(required = false) Map<String, Object> request,
            Authentication authentication) {

        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        if (!entitlementService.canCreateIdea(user)) {
            int limit = entitlementService.getIdeaLimit(user);
            return ResponseEntity.status(HttpStatus.FORBIDDEN)
                    .body(Map.of(
                            "code", "PREMIUM_REQUIRED",
                            "message", "Free plan limit reached (" + limit + " ideas). Upgrade to Premium to add more ideas."
                    ));
        }

        if (request == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Idea details are required"));
        }

        String name = str(request.get("name"));
        String category = str(request.get("category"));
        String description = str(request.get("description"));

        if (name.isBlank() || category.isBlank() || description.isBlank()) {
            return ResponseEntity.badRequest()
                    .body(Map.of("message", "Name, category, and description are required"));
        }

        StartupIdea idea = new StartupIdea();
        idea.setUser(user);
        idea.setName(name);
        idea.setCategory(category);
        idea.setDescription(description);
        idea.setProblem(str(request.get("problem")));
        idea.setAudience(str(request.get("audience")));
        idea.setLocation(str(request.get("location")));
        idea.setPinCode(str(request.get("pinCode")));
        if (request.get("latitude") instanceof Number latNum) {
            idea.setLatitude(latNum.doubleValue());
        }
        if (request.get("longitude") instanceof Number lonNum) {
            idea.setLongitude(lonNum.doubleValue());
        }
        idea.setBusinessModel(str(request.get("businessModel")));
        if (request.get("validationScore") instanceof Number scoreNum) {
            int score = Math.max(0, Math.min(100, scoreNum.intValue()));
            idea.setValidationScore(score);
            idea.setStatus(determineStatus(str(request.get("status")), score));
        } else {
            idea.setStatus(determineStatus(str(request.get("status")), null));
        }
        idea.setCreatedAt(LocalDateTime.now());
        idea.setUpdatedAt(LocalDateTime.now());

        StartupIdea saved = ideaRepository.save(idea);
        return ResponseEntity.status(HttpStatus.CREATED).body(saved);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> updateIdea(
            @PathVariable Long id,
            @RequestBody(required = false) Map<String, Object> request,
            Authentication authentication) {

        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        StartupIdea idea = ideaRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (idea == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Idea not found"));
        }

        if (request == null) {
            return ResponseEntity.badRequest().body(Map.of("message", "Update details are required"));
        }

        if (request.containsKey("name")) {
            String name = str(request.get("name"));
            if (name.isBlank()) {
                return ResponseEntity.badRequest().body(Map.of("message", "Name cannot be blank"));
            }
            idea.setName(name);
        }
        if (request.containsKey("category")) {
            String category = str(request.get("category"));
            if (!category.isBlank()) idea.setCategory(category);
        }
        if (request.containsKey("description")) {
            String desc = str(request.get("description"));
            if (!desc.isBlank()) idea.setDescription(desc);
        }
        if (request.containsKey("problem")) idea.setProblem(str(request.get("problem")));
        if (request.containsKey("audience")) idea.setAudience(str(request.get("audience")));
        if (request.containsKey("location")) idea.setLocation(str(request.get("location")));
        if (request.containsKey("pinCode")) idea.setPinCode(str(request.get("pinCode")));
        if (request.containsKey("latitude") && request.get("latitude") instanceof Number latNum) {
            idea.setLatitude(latNum.doubleValue());
        }
        if (request.containsKey("longitude") && request.get("longitude") instanceof Number lonNum) {
            idea.setLongitude(lonNum.doubleValue());
        }
        if (request.containsKey("businessModel")) idea.setBusinessModel(str(request.get("businessModel")));
        if (request.containsKey("status")) {
            String nextStatus = str(request.get("status"));
            if (!nextStatus.isBlank()) idea.setStatus(nextStatus);
        }
        if (request.containsKey("validationScore") && request.get("validationScore") instanceof Number num) {
            int score = Math.max(0, Math.min(100, num.intValue()));
            idea.setValidationScore(score);
        }

        idea.setUpdatedAt(LocalDateTime.now());
        return ResponseEntity.ok(ideaRepository.save(idea));
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<?> deleteIdea(@PathVariable Long id, Authentication authentication) {
        User user = resolveUser(authentication);
        if (user == null) {
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .body(Map.of("message", "Please log in first"));
        }

        StartupIdea idea = ideaRepository.findByIdAndUserId(id, user.getId()).orElse(null);
        if (idea == null) {
            return ResponseEntity.status(HttpStatus.NOT_FOUND)
                    .body(Map.of("message", "Idea not found"));
        }

        ideaRepository.delete(idea);
        return ResponseEntity.ok(Map.of("message", "Idea deleted successfully"));
    }

    private User resolveUser(Authentication authentication) {
        if (authentication == null || !authentication.isAuthenticated()) {
            return null;
        }
        return userRepository.findByEmail(authentication.getName()).orElse(null);
    }

    private String str(Object obj) {
        return obj != null ? obj.toString().trim() : "";
    }

    private String determineStatus(String requested, Integer score) {
        if (requested != null && !requested.isBlank()) {
            return requested;
        }
        if (score != null) {
            if (score >= 80) return "High potential";
            if (score >= 60) return "Promising";
        }
        return "Needs research";
    }
}
