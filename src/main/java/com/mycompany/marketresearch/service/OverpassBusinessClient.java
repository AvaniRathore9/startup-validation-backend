package com.mycompany.marketresearch.service;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.config.OverpassRateLimiter;
import com.mycompany.marketresearch.exception.ExternalApiException;

@Component
public class OverpassBusinessClient {

    private static final Logger log = LoggerFactory.getLogger(OverpassBusinessClient.class);
    private static final List<String> OVERPASS_MIRRORS = List.of(
            "https://overpass-api.de/api/interpreter",
            "https://overpass.kumi.systems/api/interpreter",
            "https://maps.mail.ru/osm/tools/overpass/api/interpreter"
    );
    private static final String OSM_MAP_URL = "https://api.openstreetmap.org/api/0.6/map.json";
    private static final int MAX_ELEMENTS_PER_QUERY = 100;
    private static final long MIRROR_COOLDOWN_SECONDS = 120;
    private static final int MAX_MIRROR_ATTEMPTS_PER_CALL = 2;

    private final RestClient overpassRestClient;
    private final OverpassRateLimiter rateLimiter;
    private final AtomicInteger mirrorCursor = new AtomicInteger(0);
    private final ConcurrentHashMap<String, Instant> mirrorCooldownUntil = new ConcurrentHashMap<>();

    public OverpassBusinessClient(RestClient overpassRestClient, OverpassRateLimiter rateLimiter) {
        this.overpassRestClient = overpassRestClient;
        this.rateLimiter = rateLimiter;
    }

    public FetchResult fetchNearbyBusinesses(double latitude, double longitude,
                                             int radiusMeters, List<String> tagFilters) {
        StringBuilder union = new StringBuilder();
        for (String rawFilter : tagFilters) {
            if (rawFilter == null || rawFilter.isBlank()) continue;
            for (String filter : rawFilter.split(";")) {
                String trimmed = filter.trim();
                if (!trimmed.isEmpty()) {
                    union.append(String.format(Locale.ROOT,
                            "  nwr[%s][\"name\"](around:%d,%.6f,%.6f);%n",
                            trimmed, radiusMeters, latitude, longitude));
                }
            }
        }

        String ql = "[out:json][timeout:5];\n(\n" + union + ");\nout center " + MAX_ELEMENTS_PER_QUERY + ";";
        MultiValueMap<String, String> formData = new LinkedMultiValueMap<>();
        formData.add("data", ql);

        int startIdx = Math.floorMod(mirrorCursor.getAndIncrement(), OVERPASS_MIRRORS.size());
        Instant now = Instant.now();
        List<String> healthyMirrors = new ArrayList<>(OVERPASS_MIRRORS.size());
        for (int i = 0; i < OVERPASS_MIRRORS.size(); i++) {
            String mirror = OVERPASS_MIRRORS.get((startIdx + i) % OVERPASS_MIRRORS.size());
            Instant cooldown = mirrorCooldownUntil.get(mirror);
            if (cooldown == null || !cooldown.isAfter(now)) {
                healthyMirrors.add(mirror);
            }
        }

        int attempts = 0;
        for (String mirrorUrl : healthyMirrors) {
            if (attempts >= MAX_MIRROR_ATTEMPTS_PER_CALL) {
                break;
            }
            attempts++;
            rateLimiter.acquire();
            try {
                Map<String, Object> body = overpassRestClient.post()
                        .uri(mirrorUrl)
                        .contentType(MediaType.APPLICATION_FORM_URLENCODED)
                        .body(formData)
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {});

                if (body != null && !body.containsKey("error")
                        && body.get("elements") instanceof List<?> rawList) {
                    mirrorCooldownUntil.remove(mirrorUrl);
                    @SuppressWarnings("unchecked")
                    List<Map<String, Object>> elements = (List<Map<String, Object>>) (List<?>) rawList;
                    return new FetchResult("OSM_OVERPASS", elements);
                }
                mirrorCooldownUntil.put(mirrorUrl, Instant.now().plusSeconds(MIRROR_COOLDOWN_SECONDS));
                log.warn("Overpass mirror {} returned error/empty payload ({})",
                        mirrorUrl, body != null ? body.get("error") : "null");
            } catch (RestClientException ex) {
                mirrorCooldownUntil.put(mirrorUrl, Instant.now().plusSeconds(MIRROR_COOLDOWN_SECONDS));
                log.warn("Overpass mirror {} failed ({})", mirrorUrl, ex.getMessage());
            }
        }

        return new FetchResult("OSM_API_V06", fetchFromOsmMapApi(latitude, longitude, radiusMeters));
    }

    public Map<String, String> getMirrorHealth() {
        Instant now = Instant.now();
        Map<String, String> health = new java.util.LinkedHashMap<>();
        for (String mirror : OVERPASS_MIRRORS) {
            Instant cooldown = mirrorCooldownUntil.get(mirror);
            health.put(mirror, (cooldown != null && cooldown.isAfter(now)) ? "COOLDOWN" : "HEALTHY");
        }
        return health;
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> fetchFromOsmMapApi(double latitude, double longitude, int radiusMeters) {
        double initialKm = Math.min(Math.max(radiusMeters / 1000.0, 0.35), 0.75);
        double[] candidateKm = { initialKm, 0.40, 0.22 };

        Map<String, Object> body = null;
        RestClientException lastException = null;

        for (double effectiveKm : candidateKm) {
            double latDelta = effectiveKm / 111.0;
            double cosLat = Math.max(0.2, Math.cos(Math.toRadians(latitude)));
            double lonDelta = effectiveKm / (111.0 * cosLat);

            String bbox = String.format(Locale.ROOT, "%.5f,%.5f,%.5f,%.5f",
                    longitude - lonDelta, latitude - latDelta, longitude + lonDelta, latitude + latDelta);

            String uri = UriComponentsBuilder.fromUriString(OSM_MAP_URL)
                    .queryParam("bbox", bbox)
                    .build()
                    .toUriString();

            rateLimiter.acquire();
            try {
                body = overpassRestClient.get()
                        .uri(uri)
                        .retrieve()
                        .body(new ParameterizedTypeReference<>() {});
                if (body != null) {
                    break;
                }
            } catch (RestClientException ex) {
                lastException = ex;
                log.warn("OSM v0.6 map API failed for bbox {} ({}); retrying smaller area", bbox, ex.getMessage());
            }
        }

        if (body == null) {
            throw new ExternalApiException(
                    "Local map discovery services are temporarily busy. Please try again shortly.", lastException);
        }

        if (body == null || !(body.get("elements") instanceof List<?> rawList)) {
            return List.of();
        }

        List<Map<String, Object>> elements = (List<Map<String, Object>>) (List<?>) rawList;
        Map<Long, double[]> nodeCoords = new HashMap<>();
        for (Map<String, Object> el : elements) {
            if ("node".equals(el.get("type"))
                    && el.get("id") instanceof Number idNum
                    && el.get("lat") instanceof Number latNum
                    && el.get("lon") instanceof Number lonNum) {
                nodeCoords.put(idNum.longValue(), new double[] { latNum.doubleValue(), lonNum.doubleValue() });
            }
        }

        List<Map<String, Object>> filtered = new ArrayList<>();
        for (Map<String, Object> el : elements) {
            if (!(el.get("tags") instanceof Map<?, ?> rawTags)) {
                continue;
            }
            if (!isBusinessElement(rawTags)) {
                continue;
            }

            if ("way".equals(el.get("type")) && el.get("nodes") instanceof List<?> nodeIds) {
                double[] center = computeWayCenter(nodeIds, nodeCoords);
                if (center == null) {
                    continue;
                }
                Map<String, Object> copy = new HashMap<>(el);
                copy.put("center", Map.of("lat", center[0], "lon", center[1]));
                filtered.add(copy);
            } else if ("node".equals(el.get("type"))) {
                filtered.add(el);
            }
        }
        return filtered;
    }

    private boolean isBusinessElement(Map<?, ?> tags) {
        if (!tags.containsKey("name") && !tags.containsKey("name:en")) {
            return false;
        }
        return tags.containsKey("shop")
                || tags.containsKey("office")
                || tags.containsKey("tourism")
                || tags.containsKey("amenity")
                || tags.containsKey("leisure")
                || tags.containsKey("healthcare")
                || tags.containsKey("craft");
    }

    private double[] computeWayCenter(List<?> nodeIds, Map<Long, double[]> nodeCoords) {
        double sumLat = 0;
        double sumLon = 0;
        int count = 0;
        for (Object idObj : nodeIds) {
            if (idObj instanceof Number n) {
                double[] pt = nodeCoords.get(n.longValue());
                if (pt != null) {
                    sumLat += pt[0];
                    sumLon += pt[1];
                    count++;
                }
            }
        }
        return count == 0 ? null : new double[] { sumLat / count, sumLon / count };
    }

    public record FetchResult(String sourceName, List<Map<String, Object>> elements) {}
}
