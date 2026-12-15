package com.mycompany.marketresearch.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.entity.StartupIdea;
import com.mycompany.entity.User;
import com.mycompany.marketresearch.dto.LiveCompetitorSearchRequest;
import com.mycompany.marketresearch.dto.LiveCompetitorSearchResponse;
import com.mycompany.marketresearch.service.LiveCompetitorSearchService;

@RestController
@RequestMapping("/api/market/competitors")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" }, allowCredentials = "true")
public class LiveCompetitorController {

    private final LiveCompetitorSearchService liveSearchService;
    private final StartupIdeaRepository ideaRepository;
    private final UserRepository userRepository;

    public LiveCompetitorController(LiveCompetitorSearchService liveSearchService,
                                    StartupIdeaRepository ideaRepository,
                                    UserRepository userRepository) {
        this.liveSearchService = liveSearchService;
        this.ideaRepository = ideaRepository;
        this.userRepository = userRepository;
    }

    @PostMapping("/live")
    public ResponseEntity<LiveCompetitorSearchResponse> searchLiveCompetitors(
            @RequestBody(required = false) LiveCompetitorSearchRequest request,
            Authentication authentication) {

        if (request != null && request.getIdeaId() != null && authentication != null && authentication.isAuthenticated()) {
            User user = userRepository.findByEmail(authentication.getName()).orElse(null);
            if (user != null) {
                StartupIdea idea = ideaRepository.findByIdAndUserId(request.getIdeaId(), user.getId()).orElse(null);
                if (idea != null) {
                    if (isBlank(request.getIdeaName())) request.setIdeaName(idea.getName());
                    if (isBlank(request.getCategory())) request.setCategory(idea.getCategory());
                    if (isBlank(request.getDescription())) request.setDescription(idea.getDescription());
                    if (request.getLatitude() == null && request.getLongitude() == null
                            && isBlank(request.getPinCode()) && isBlank(request.getCity())) {
                        if (idea.getLatitude() != null && idea.getLongitude() != null) {
                            request.setLatitude(idea.getLatitude());
                            request.setLongitude(idea.getLongitude());
                        } else if (!isBlank(idea.getPinCode())) {
                            request.setPinCode(idea.getPinCode());
                        } else if (!isBlank(idea.getLocation())) {
                            request.setCity(idea.getLocation().split(",")[0].trim());
                        }
                    }
                }
            }
        }

        return ResponseEntity.ok(liveSearchService.searchLive(request));
    }

    private boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
