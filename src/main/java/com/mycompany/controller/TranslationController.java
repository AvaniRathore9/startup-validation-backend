package com.mycompany.controller;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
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

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriUtils;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

@RestController
@RequestMapping("/api/translate")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" })
public class TranslationController {

    private static final String CLIENTS5_URL = "https://clients5.google.com/translate_a/t";
    private static final String GTX_URL = "https://translate.googleapis.com/translate_a/single";
    private static final String BROWSER_UA =
            "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36";
    private static final List<Map<String, String>> SUPPORTED_LANGUAGES = List.of(
            Map.of("code", "en", "name", "English", "nativeName", "English", "dir", "ltr"),
            Map.of("code", "hi", "name", "Hindi", "nativeName", "हिन्दी", "dir", "ltr"),
            Map.of("code", "mr", "name", "Marathi", "nativeName", "मराठी", "dir", "ltr"),
            Map.of("code", "gu", "name", "Gujarati", "nativeName", "ગુજરાતી", "dir", "ltr"),
            Map.of("code", "ta", "name", "Tamil", "nativeName", "தமிழ்", "dir", "ltr"),
            Map.of("code", "te", "name", "Telugu", "nativeName", "తెలుగు", "dir", "ltr"),
            Map.of("code", "bn", "name", "Bengali", "nativeName", "বাংলা", "dir", "ltr"),
            Map.of("code", "kn", "name", "Kannada", "nativeName", "ಕನ್ನಡ", "dir", "ltr"),
            Map.of("code", "ml", "name", "Malayalam", "nativeName", "മലയാളം", "dir", "ltr"),
            Map.of("code", "pa", "name", "Punjabi", "nativeName", "ਪੰਜਾਬੀ", "dir", "ltr"),
            Map.of("code", "es", "name", "Spanish", "nativeName", "Español", "dir", "ltr"),
            Map.of("code", "fr", "name", "French", "nativeName", "Français", "dir", "ltr"),
            Map.of("code", "de", "name", "German", "nativeName", "Deutsch", "dir", "ltr"),
            Map.of("code", "ar", "name", "Arabic", "nativeName", "العربية", "dir", "rtl")
    );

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

    @GetMapping("/languages")
    public ResponseEntity<List<Map<String, String>>> listSupportedLanguages() {
        return ResponseEntity.ok(SUPPORTED_LANGUAGES);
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
                if (s.length() >= 2 && s.length() <= 1500 && !s.matches("^[0-9\\s\\W]+$")) {
                    uniqueTexts.add(s);
                    if (uniqueTexts.size() >= 100) break;
                }
            }
        }

        ConcurrentHashMap<String, String> translatedMap = new ConcurrentHashMap<>();
        List<String> toFetch = new ArrayList<>();
        for (String text : uniqueTexts) {
            String hit = langCache.get(text);
            if (hit != null) {
                translatedMap.put(text, hit);
            } else {
                toFetch.add(text);
            }
        }

        List<List<String>> batches = new ArrayList<>();
        List<String> currentBatch = new ArrayList<>();
        int currentLen = 0;

        for (String text : toFetch) {
            if (!currentBatch.isEmpty() && (currentBatch.size() >= 15 || currentLen + text.length() > 1600)) {
                batches.add(currentBatch);
                currentBatch = new ArrayList<>();
                currentLen = 0;
            }
            currentBatch.add(text);
            currentLen += text.length() + 4;
        }
        if (!currentBatch.isEmpty()) {
            batches.add(currentBatch);
        }

        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (List<String> batch : batches) {
            futures.add(CompletableFuture.runAsync(
                    () -> translateBatchChunk(batch, targetCode, langCache, translatedMap),
                    executor).orTimeout(10, TimeUnit.SECONDS).exceptionally(ex -> null));
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        Map<String, String> orderedResult = new LinkedHashMap<>();
        for (String text : uniqueTexts) {
            String val = translatedMap.get(text);
            if (val != null) {
                orderedResult.put(text, val);
            }
        }

        return ResponseEntity.ok(Map.of(
                "targetLang", rawLang,
                "translations", orderedResult
        ));
    }

    private void translateBatchChunk(List<String> batch,
                                     String targetCode,
                                     ConcurrentHashMap<String, String> langCache,
                                     ConcurrentHashMap<String, String> translatedMap) {
        List<String> normalizedQueries = batch.stream().map(this::normalizeQueryText).toList();
        List<String> clients5Results = fetchClients5Batch(normalizedQueries, targetCode);
        if (clients5Results != null && clients5Results.size() == batch.size()) {
            for (int i = 0; i < batch.size(); i++) {
                String src = batch.get(i);
                String tr = clients5Results.get(i);
                if (tr != null && !tr.isBlank()) {
                    langCache.put(src, tr);
                    translatedMap.put(src, tr);
                }
            }
            return;
        }

        for (String item : batch) {
            translateSingle(item, targetCode, langCache, translatedMap);
        }
    }

    private void translateSingle(String text,
                                 String targetCode,
                                 ConcurrentHashMap<String, String> langCache,
                                 ConcurrentHashMap<String, String> translatedMap) {
        String queryText = normalizeQueryText(text);
        List<String> singleList = fetchClients5Batch(List.of(queryText), targetCode);
        String translated = (singleList != null && !singleList.isEmpty()) ? singleList.get(0) : null;
        if (translated == null || translated.isBlank()) {
            translated = fetchGoogleGtx(queryText, targetCode);
        }
        if (translated != null && !translated.isBlank()) {
            langCache.put(text, translated);
            translatedMap.put(text, translated);
        }
    }

    private List<String> fetchClients5Batch(List<String> queries, String targetCode) {
        if (queries == null || queries.isEmpty()) {
            return List.of();
        }
        try {
            StringBuilder form = new StringBuilder();
            for (String q : queries) {
                if (form.length() > 0) {
                    form.append("&");
                }
                form.append("q=").append(URLEncoder.encode(q, StandardCharsets.UTF_8));
            }
            URI uri = URI.create(CLIENTS5_URL
                    + "?client=dict-chrome-ex&sl=en&tl="
                    + UriUtils.encodeQueryParam(targetCode, StandardCharsets.UTF_8));

            String raw = restClient.post()
                    .uri(uri)
                    .header(HttpHeaders.USER_AGENT, BROWSER_UA)
                    .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                    .body(form.toString())
                    .retrieve()
                    .body(String.class);

            if (raw == null || !raw.trim().startsWith("[")) {
                return null;
            }
            List<Object> arr = objectMapper.readValue(raw, new TypeReference<>() {});
            if (arr.size() != queries.size()) {
                return null;
            }
            List<String> out = new ArrayList<>(arr.size());
            for (Object item : arr) {
                String extracted = null;
                if (item instanceof String s) {
                    extracted = s.trim();
                } else if (item instanceof List<?> pair && !pair.isEmpty() && pair.get(0) != null) {
                    extracted = String.valueOf(pair.get(0)).trim();
                }
                if (extracted == null || extracted.isEmpty()) {
                    return null;
                }
                out.add(extracted);
            }
            return out;
        } catch (Exception ignored) {
            return null;
        }
    }

    private String normalizeQueryText(String text) {
        if (text == null) return "";
        String trimmed = text.trim();
        // Uppercase UI eyebrows like "WORKSPACE" or "PREFERENCES" confuse MT into acronyms.
        if (trimmed.length() >= 5 && trimmed.equals(trimmed.toUpperCase(Locale.ROOT))) {
            boolean hasLetters = trimmed.chars().anyMatch(Character::isLetter);
            if (hasLetters) {
                String lower = trimmed.toLowerCase(Locale.ROOT);
                return Character.toUpperCase(lower.charAt(0)) + lower.substring(1);
            }
        }
        return trimmed;
    }

    private String fetchGoogleGtx(String text, String targetCode) {
        try {
            String encodedQ = UriUtils.encodeQueryParam(text, StandardCharsets.UTF_8);
            String encodedTarget = UriUtils.encodeQueryParam(targetCode, StandardCharsets.UTF_8);
            URI uri = URI.create(GTX_URL + "?client=gtx&sl=en&tl=" + encodedTarget + "&dt=t&q=" + encodedQ);

            String raw = restClient.get()
                    .uri(uri)
                    .header(HttpHeaders.USER_AGENT, BROWSER_UA)
                    .retrieve()
                    .body(String.class);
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

    @PreDestroy
    public void shutdown() {
        executor.shutdownNow();
    }
}
