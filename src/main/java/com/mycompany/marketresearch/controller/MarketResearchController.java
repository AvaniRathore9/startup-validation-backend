package com.mycompany.marketresearch.controller;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.MarketResearchSearchResponse;
import com.mycompany.marketresearch.entity.MarketResearchQuery;
import com.mycompany.marketresearch.provider.ProviderSearchResult;
import com.mycompany.marketresearch.provider.ProviderType;
import com.mycompany.marketresearch.service.MarketResearchService;
import com.mycompany.marketresearch.service.WorldBankIndiaClient;

@RestController
@RequestMapping("/api/market/research")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" })
public class MarketResearchController {

    private final MarketResearchService researchService;
    private final WorldBankIndiaClient worldBankIndiaClient;

    public MarketResearchController(MarketResearchService researchService,
                                    WorldBankIndiaClient worldBankIndiaClient) {
        this.researchService = researchService;
        this.worldBankIndiaClient = worldBankIndiaClient;
    }

    @PostMapping("/search")
    public ResponseEntity<MarketResearchSearchResponse> search(
            @RequestBody(required = false) MarketResearchSearchRequest request) {
        return ResponseEntity.ok(researchService.search(request));
    }

    @GetMapping("/providers/{provider}")
    public ResponseEntity<ProviderSearchResult> testProvider(
            @PathVariable String provider,
            @RequestParam String query,
            @RequestParam(defaultValue = "IN") String country,
            @RequestParam(defaultValue = "5") Integer limit,
            @RequestParam(required = false) String searchDepth,
            @RequestParam(required = false) String feed,
            @RequestParam(required = false) String site) {
        String normalized = provider.trim().toUpperCase(Locale.ROOT).replace('-', '_');
        ProviderType type;
        try {
            type = ProviderType.valueOf(normalized);
        } catch (IllegalArgumentException ex) {
            throw new IllegalArgumentException("Unsupported research provider: " + provider);
        }
        return ResponseEntity.ok(researchService.testSingleProvider(
                type, query, country, searchDepth, limit, feed, site));
    }

    @GetMapping("/macro/india")
    public ResponseEntity<Map<String, Object>> getIndiaMacroIndicators() {
        return ResponseEntity.ok(worldBankIndiaClient.getIndiaMacroIndicators());
    }

    @GetMapping("/history")
    public ResponseEntity<List<MarketResearchQuery>> getHistory() {
        return ResponseEntity.ok(researchService.getSearchHistory());
    }
}
