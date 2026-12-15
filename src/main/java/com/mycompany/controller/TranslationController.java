package com.mycompany.controller;

import java.net.URI;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import jakarta.annotation.PreDestroy;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/translate")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" })
public class TranslationController {

    private static final String GTX_URL = "https://translate.googleapis.com/translate_a/single";
    private static final String MYMEMORY_URL = "https://api.mymemory.translated.net/get";

    private final RestClient restClient;
    private final ObjectMapper objectMapper;
    private final ConcurrentHashMap<String, ConcurrentHashMap<String, String>> cache = new ConcurrentHashMap<>();
    private final ExecutorService executor = Executors.newFixedThreadPool(8, r -> {
        Thread t = new Thread(r, "fc-translate-worker");
        t.setDaemon(true);
        return t;
    });

    public TranslationController(RestClient marketResearchRestClient, ObjectMapper objectMapper) {
        this.restClient = marketResearchRestClient;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ResponseEntity<Map<String, Object>> translateBatch(
            @RequestBody(required = false) Map<String, Object> body) {

        String rawLang = body != null && body.get("targetLang") != null
                ? String.valueOf(body.get("targetLang")).trim().toLowerCase(Locale.ROOT)
                : "en";

        if (rawLang.isBlank() || "en".equals(rawLang) || !rawLang.matches("[a-z]{2,5}(-[a-z]{2})?")) {
            return ResponseEntity.ok(Map.of("targetLang", "en", "translations", Map.of()));
        }

        String targetCode = "zh".equals(rawLang) ? "zh-CN" : rawLang;
        ConcurrentHashMap<String, String> langCache =
                cache.computeIfAbsent(rawLang, k -> new ConcurrentHashMap<>());

        Set<String> uniqueTexts = new LinkedHashSet<>();
        if (body != null && body.get("texts") instanceof List<?> rawTexts) {
            for (Object item : rawTexts) {
                if (item == null) continue;
                String s = String.valueOf(item).trim();
                if (s.length() >= 2 && s.length() <= 400 && !s.matches("^[0-9\\s\\W]+$")) {
                    uniqueTexts.add(s);
                    if (uniqueTexts.size() >= 80) break;
                }
            }
        }

        Map<String, String> result = new LinkedHashMap<>();
        List<String> toFetch = new ArrayList<>();
        for (String text : uniqueTexts) {
            String hit = langCache.get(text);
            if (hit != null) {
                result.put(text, hit);
            } else {
                toFetch.add(text);
            }
        }

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (String text : toFetch) {
            futures.add(CompletableFuture.runAsync(() -> {
                String translated = fetchGoogleGtx(text, targetCode);
                if (translated == null || translated.isBlank()) {
                    translated = fetchMyMemory(text, targetCode);
                }
                if (translated != null && !translated.isBlank()) {
                    langCache.put(text, translated);
                    result.put(text, translated);
                }
            }, executor).orTimeout(6, TimeUnit.SECONDS).exceptionally(ex -> null));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        return ResponseEntity.ok(Map.of(
                "targetLang", rawLang,
                "translations", result
        ));
    }

    private String fetchGoogleGtx(String text, String targetCode) {
        try {
            URI uri = UriComponentsBuilder.fromUriString(GTX_URL)
                    .queryParam("client", "gtx")
                    .queryParam("sl", "en")
                    .queryParam("tl", targetCode)
                    .queryParam("dt", "t")
                    .queryParam("q", text)
                    .build()
                    .encode()
                    .toUri();

            String raw = restClient.get().uri(uri).retrieve().body(String.class);
            if (raw == null || !raw.trim().startsWith("[")) {
                return null;
            }
            List<Object> outer = objectMapper.readValue(raw, new TypeReference<>() {});
            if (outer.isEmpty() || !(outer.get(0) instanceof List<?> segments)) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            for (Object seg : segments) {
                if (seg instanceof List<?> parts && !parts.isEmpty() && parts.get(0) != null) {
                    sb.append(parts.get(0));
                }
            }
            String translated = sb.toString().trim();
            return translated.isEmpty() ? null : translated;
        } catch (Exception ignored) {
            return null;
        }
    }

    @SuppressWarnings("unchecked")
    private String fetchMyMemory(String text, String targetPair) {
        try {
            URI uri = UriComponentsBuilder.fromUriString(MYMEMORY_URL)
                    .queryParam("q", text)
                    .queryParam("langpair", "en|" + targetPair)
                    .build()
                    .encode()
                    .toUri();

            Map<String, Object> resp = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (resp == null || !(resp.get("responseData") instanceof Map<?, ?> data)) {
                return null;
            }
            Object rawTranslated = data.get("translatedText");
            if (rawTranslated == null) {
                return null;
            }
            String translated = String.valueOf(rawTranslated).trim();
            if (translated.isEmpty() || translated.toUpperCase(Locale.ROOT).contains("MYMEMORY WARNING")) {
                return null;
            }
            return translated;
        } catch (Exception ignored) {
            return null;
        }
    }

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
