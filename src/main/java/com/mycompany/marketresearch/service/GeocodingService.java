package com.mycompany.marketresearch.service;

import java.net.URI;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.springframework.core.ParameterizedTypeReference;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.mycompany.marketresearch.config.NominatimRateLimiter;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.entity.LocationCache;
import com.mycompany.marketresearch.exception.ExternalApiException;
import com.mycompany.marketresearch.exception.InvalidLocationException;
import com.mycompany.marketresearch.repository.LocationCacheRepository;

@Service
public class GeocodingService {

    private static final Set<Integer> ALLOWED_RADII_KM = Set.of(1, 2, 3, 5, 10, 25, 50);
    private static final int DEFAULT_RADIUS_KM = 5;
    private static final String OSM_ATTRIBUTION = "Data © OpenStreetMap contributors (ODbL)";

    private final RestClient restClient;
    private final NominatimRateLimiter rateLimiter;
    private final LocationCacheRepository cacheRepository;

    public GeocodingService(RestClient marketResearchRestClient,
                            NominatimRateLimiter rateLimiter,
                            LocationCacheRepository cacheRepository) {
        this.restClient = marketResearchRestClient;
        this.rateLimiter = rateLimiter;
        this.cacheRepository = cacheRepository;
    }

    public LocationResponse resolveLocation(LocationRequest request) {
        if (request == null) {
            throw new InvalidLocationException("Location request is required");
        }
        int radiusKm = validateRadius(request.getRadiusKm());

        if (request.getLatitude() != null || request.getLongitude() != null) {
            return reverseGeocode(request.getLatitude(), request.getLongitude(), radiusKm);
        }
        return geocodeManualLocation(request, radiusKm);
    }

    public LocationResponse reverseGeocode(Double latitude, Double longitude, Integer radiusInput) {
        int radiusKm = validateRadius(radiusInput);
        validateCoordinates(latitude, longitude);

        String cacheKey = String.format(Locale.ROOT, "rev2:%.4f,%.4f", latitude, longitude);
        LocationCache existing = cacheRepository.findByCacheKey(cacheKey).orElse(null);
        if (isFresh(existing)) {
            return toResponse(existing, radiusKm, "AUTOMATIC_GPS", true);
        }

        rateLimiter.acquire();
        URI uri = UriComponentsBuilder.fromUriString("https://nominatim.openstreetmap.org/reverse")
                .queryParam("format", "jsonv2")
                .queryParam("lat", latitude)
                .queryParam("lon", longitude)
                .queryParam("addressdetails", 1)
                .queryParam("accept-language", "en")
                .build()
                .toUri();

        Map<String, Object> body = null;
        try {
            body = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
        } catch (RestClientException ex) {
            LocationCache fallback = buildApproximateIndiaGpsFallback(cacheKey, latitude, longitude);
            if (fallback != null) {
                return toResponse(fallback, radiusKm, "AUTOMATIC_GPS", false);
            }
            throw new ExternalApiException("Unable to reverse-geocode coordinates via Nominatim", ex);
        }

        if (body == null || body.containsKey("error")) {
            throw new InvalidLocationException("Could not resolve the provided coordinates to a valid place");
        }

        Map<String, Object> address = asMap(body.get("address"));
        String countryCode = upper(str(address.get("country_code")));
        String country = firstNonBlank(str(address.get("country")), displayCountryName(countryCode));

        LocationCache entry = existing != null ? existing : new LocationCache();
        entry.setCacheKey(cacheKey);
        entry.setLatitude(latitude);
        entry.setLongitude(longitude);
        entry.setDisplayName(str(body.get("display_name")));
        entry.setLocality(extractLocality(address));
        entry.setCity(extractCity(address));
        entry.setDistrict(extractDistrict(address));
        entry.setState(firstNonBlank(str(address.get("state")), str(address.get("region"))));
        entry.setPinCode(str(address.get("postcode")));
        entry.setCountry(country);
        entry.setCountryCode(countryCode);
        entry.setSourceName("NOMINATIM_OSM");
        entry.setAttribution(OSM_ATTRIBUTION);
        entry.setCachedAt(LocalDateTime.now());

        saveCacheSafely(entry);
        return toResponse(entry, radiusKm, "AUTOMATIC_GPS", false);
    }

    private LocationResponse geocodeManualLocation(LocationRequest request, int radiusKm) {
        String rawCountry = clean(request.getCountry());
        String rawCountryCode = clean(request.getCountryCode());
        String targetCountryCode = resolveTargetCountryCode(rawCountry, rawCountryCode);
        String targetCountryName = resolveCountryDisplayName(rawCountry, targetCountryCode);

        String pinCode = clean(request.getPinCode());
        if ("in".equals(targetCountryCode) && pinCode != null && !pinCode.matches("\\d{6}")) {
            throw new InvalidLocationException("Indian PIN code must be a valid 6-digit number");
        }

        String state = clean(request.getState());
        String city = clean(request.getCity());
        String district = clean(request.getDistrict());
        String locality = clean(request.getLocality());

        if (pinCode == null && city == null && district == null && locality == null && state == null) {
            throw new InvalidLocationException(
                    "Provide either coordinates (latitude/longitude) or manual location details");
        }

        String cacheKey = String.format("man2:%s|%s|%s|%s|%s|%s",
                safeKey(targetCountryCode != null ? targetCountryCode : rawCountry),
                safeKey(pinCode), safeKey(locality), safeKey(city), safeKey(district), safeKey(state));

        LocationCache existing = cacheRepository.findByCacheKey(cacheKey).orElse(null);
        if (isFresh(existing)) {
            return toResponse(existing, radiusKm, "MANUAL_SEARCH", true);
        }

        PinInfo pinInfo = ("in".equals(targetCountryCode) && pinCode != null)
                ? fetchPostalPinInfo(pinCode)
                : null;

        String resolvedDistrict = firstNonBlank(district, pinInfo != null ? pinInfo.district() : null);
        String resolvedState = firstNonBlank(state, pinInfo != null ? pinInfo.state() : null);
        String resolvedLocality = firstNonBlank(locality, pinInfo != null ? pinInfo.locality() : null);

        List<String> candidateQueries = buildCandidateQueries(
                resolvedLocality, city, resolvedDistrict, resolvedState, pinCode, targetCountryName);

        Map<String, Object> match = null;
        ExternalApiException lastNominatimEx = null;
        for (String query : candidateQueries) {
            try {
                match = searchNominatim(query, targetCountryCode);
                if (match != null) {
                    break;
                }
            } catch (ExternalApiException ex) {
                lastNominatimEx = ex;
            }
        }

        String resolvedSource = pinInfo != null ? "POSTAL_PINCODE_IN + NOMINATIM_OSM" : "NOMINATIM_OSM";
        if (match == null) {
            for (String query : candidateQueries) {
                match = searchPhotonFallback(query, targetCountryCode);
                if (match != null) {
                    resolvedSource = pinInfo != null ? "POSTAL_PINCODE_IN + PHOTON_OSM" : "PHOTON_OSM";
                    break;
                }
            }
        }

        if (match == null) {
            if (lastNominatimEx != null) {
                throw lastNominatimEx;
            }
            throw new InvalidLocationException("Location could not be resolved: " + candidateQueries.get(0));
        }

        double lat = Double.parseDouble(String.valueOf(match.get("lat")));
        double lon = Double.parseDouble(String.valueOf(match.get("lon")));
        validateCoordinates(lat, lon);

        Map<String, Object> address = asMap(match.get("address"));
        String resolvedCountryCode = firstNonBlank(upper(str(address.get("country_code"))), upper(targetCountryCode));
        String resolvedCountry = firstNonBlank(
                str(address.get("country")),
                displayCountryName(resolvedCountryCode),
                targetCountryName);

        LocationCache entry = existing != null ? existing : new LocationCache();
        entry.setCacheKey(cacheKey);
        entry.setLatitude(lat);
        entry.setLongitude(lon);
        entry.setDisplayName(str(match.get("display_name")));
        entry.setLocality(firstNonBlank(extractLocality(address), resolvedLocality));
        entry.setCity(firstNonBlank(extractCity(address), city, resolvedDistrict));
        entry.setDistrict(firstNonBlank(extractDistrict(address), resolvedDistrict));
        entry.setState(firstNonBlank(str(address.get("state")), str(address.get("region")), resolvedState));
        entry.setPinCode(firstNonBlank(pinCode, str(address.get("postcode"))));
        entry.setCountry(resolvedCountry);
        entry.setCountryCode(resolvedCountryCode);
        entry.setSourceName(resolvedSource);
        entry.setAttribution(OSM_ATTRIBUTION);
        entry.setCachedAt(LocalDateTime.now());

        saveCacheSafely(entry);
        return toResponse(entry, radiusKm, "MANUAL_SEARCH", false);
    }

    private synchronized void saveCacheSafely(LocationCache entry) {
        try {
            LocationCache latest = cacheRepository.findByCacheKey(entry.getCacheKey()).orElse(null);
            if (latest != null && entry.getId() == null) {
                latest.setLatitude(entry.getLatitude());
                latest.setLongitude(entry.getLongitude());
                latest.setDisplayName(entry.getDisplayName());
                latest.setLocality(entry.getLocality());
                latest.setCity(entry.getCity());
                latest.setDistrict(entry.getDistrict());
                latest.setState(entry.getState());
                latest.setPinCode(entry.getPinCode());
                latest.setCountry(entry.getCountry());
                latest.setCountryCode(entry.getCountryCode());
                latest.setSourceName(entry.getSourceName());
                latest.setAttribution(entry.getAttribution());
                latest.setCachedAt(entry.getCachedAt());
                cacheRepository.save(latest);
            } else {
                cacheRepository.save(entry);
            }
        } catch (DataAccessException ignored) {
            // Concurrent request already populated cache entry.
        }
    }

    private Map<String, Object> searchNominatim(String query, String countryCode) {
        rateLimiter.acquire();
        UriComponentsBuilder builder = UriComponentsBuilder.fromUriString("https://nominatim.openstreetmap.org/search")
                .queryParam("q", query)
                .queryParam("format", "jsonv2")
                .queryParam("addressdetails", 1)
                .queryParam("accept-language", "en")
                .queryParam("limit", 1);

        if (countryCode != null) {
            builder.queryParam("countrycodes", countryCode);
        }

        URI uri = builder.build().encode().toUri();
        try {
            List<Map<String, Object>> results = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            return (results != null && !results.isEmpty()) ? results.get(0) : null;
        } catch (RestClientException ex) {
            throw new ExternalApiException("Unable to geocode location via Nominatim", ex);
        }
    }

    private List<String> buildCandidateQueries(String locality, String city, String district,
                                               String state, String pinCode, String countryName) {
        Set<String> queries = new LinkedHashSet<>();

        List<String> full = new ArrayList<>();
        if (locality != null) full.add(locality);
        if (city != null) full.add(city);
        if (district != null && !district.equalsIgnoreCase(city)) full.add(district);
        if (state != null) full.add(state);
        if (pinCode != null) full.add(pinCode);
        if (countryName != null) full.add(countryName);
        queries.add(String.join(", ", full));

        if (city != null) {
            List<String> cityLevel = new ArrayList<>();
            cityLevel.add(city);
            if (state != null) cityLevel.add(state);
            if (countryName != null) cityLevel.add(countryName);
            queries.add(String.join(", ", cityLevel));
        }

        if (pinCode != null) {
            queries.add(countryName != null ? pinCode + ", " + countryName : pinCode);
        }

        return new ArrayList<>(queries);
    }

    private String resolveTargetCountryCode(String country, String countryCode) {
        if ("worldwide".equalsIgnoreCase(country) || "all".equalsIgnoreCase(country)) {
            return null;
        }
        if (countryCode != null) {
            String normalized = countryCode.toLowerCase(Locale.ROOT);
            for (String iso : Locale.getISOCountries()) {
                if (iso.equalsIgnoreCase(normalized)) {
                    return normalized;
                }
            }
            throw new InvalidLocationException("Unsupported ISO country code: " + countryCode);
        }
        if (country == null) {
            return "in";
        }
        for (String iso : Locale.getISOCountries()) {
            String display = Locale.of("", iso).getDisplayCountry(Locale.ENGLISH);
            if (iso.equalsIgnoreCase(country) || display.equalsIgnoreCase(country)) {
                return iso.toLowerCase(Locale.ROOT);
            }
        }
        return null;
    }

    private String resolveCountryDisplayName(String rawCountry, String isoCode) {
        if ("worldwide".equalsIgnoreCase(rawCountry) || "all".equalsIgnoreCase(rawCountry)) {
            return null;
        }
        if (isoCode != null) {
            return displayCountryName(isoCode);
        }
        return rawCountry;
    }

    private String displayCountryName(String isoCode) {
        if (isoCode == null || isoCode.isBlank()) {
            return null;
        }
        return Locale.of("", isoCode.toUpperCase(Locale.ROOT)).getDisplayCountry(Locale.ENGLISH);
    }

    private PinInfo fetchPostalPinInfo(String pinCode) {
        try {
            List<Map<String, Object>> response = restClient.get()
                    .uri("https://api.postalpincode.in/pincode/{pin}", pinCode)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});

            if (response == null || response.isEmpty()) {
                return null;
            }
            Map<String, Object> first = response.get(0);
            if (!"Success".equalsIgnoreCase(str(first.get("Status")))) {
                throw new InvalidLocationException("Invalid or unknown Indian PIN code: " + pinCode);
            }
            @SuppressWarnings("unchecked")
            List<Map<String, Object>> postOffices = (List<Map<String, Object>>) first.get("PostOffice");
            if (postOffices == null || postOffices.isEmpty()) {
                return null;
            }
            Map<String, Object> po = postOffices.get(0);
            return new PinInfo(str(po.get("Name")), str(po.get("District")), str(po.get("State")));
        } catch (InvalidLocationException ex) {
            throw ex;
        } catch (RestClientException ignored) {
            return null;
        }
    }

    private String extractLocality(Map<String, Object> address) {
        return firstNonBlank(
                str(address.get("suburb")),
                str(address.get("neighbourhood")),
                str(address.get("quarter")),
                str(address.get("hamlet")),
                str(address.get("village")));
    }

    private String extractCity(Map<String, Object> address) {
        return firstNonBlank(
                str(address.get("city")),
                str(address.get("town")),
                str(address.get("municipality")),
                str(address.get("village")),
                str(address.get("county")));
    }

    private String extractDistrict(Map<String, Object> address) {
        return firstNonBlank(
                str(address.get("state_district")),
                str(address.get("county")),
                str(address.get("city_district")));
    }

    private boolean isFresh(LocationCache entry) {
        return entry != null && entry.getCachedAt().isAfter(LocalDateTime.now().minusDays(30));
    }

    private int validateRadius(Integer radiusKm) {
        int value = (radiusKm == null) ? DEFAULT_RADIUS_KM : radiusKm;
        if (!ALLOWED_RADII_KM.contains(value)) {
            throw new InvalidLocationException("Radius must be one of: 1, 2, 3, 5, 10, 25, or 50 km");
        }
        return value;
    }

    private void validateCoordinates(Double lat, Double lon) {
        if (lat == null || lon == null) {
            throw new InvalidLocationException("Both latitude and longitude are required");
        }
        if (lat < -90.0 || lat > 90.0 || lon < -180.0 || lon > 180.0) {
            throw new InvalidLocationException("Coordinates must be valid WGS-84 values (lat: -90..90, lon: -180..180)");
        }
    }

    private LocationResponse toResponse(LocationCache entity, int radiusKm, String method, boolean cached) {
        boolean isIndia = "IN".equalsIgnoreCase(entity.getCountryCode());

        LocationResponse res = new LocationResponse();
        res.setLocationResolved(true);
        res.setActiveMarketCoverage(isIndia);
        res.setBusinessListingsStatus(isIndia ? "READY_FOR_DISCOVERY" : "OUTSIDE_ACTIVE_INDIA_SCOPE");
        res.setCoverageNote(isIndia
                ? "Location resolved in India. Ready for business discovery; actual listings depend on OpenStreetMap/provider coverage."
                : "International location resolved successfully. Active FirstCheck market research currently covers India only.");
        res.setLatitude(entity.getLatitude());
        res.setLongitude(entity.getLongitude());
        res.setRadiusKm(radiusKm);
        res.setDisplayName(entity.getDisplayName());
        res.setLocality(entity.getLocality());
        res.setCity(entity.getCity());
        res.setDistrict(entity.getDistrict());
        res.setState(entity.getState());
        res.setPinCode(entity.getPinCode());
        res.setCountry(entity.getCountry());
        res.setCountryCode(entity.getCountryCode());
        res.setResolutionMethod(method);
        res.setSourceName(entity.getSourceName());
        res.setAttribution(entity.getAttribution());
        res.setCached(cached);
        return res;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        return (obj instanceof Map<?, ?> map) ? (Map<String, Object>) map : Map.of();
    }

    private String str(Object value) {
        return value == null ? null : clean(String.valueOf(value));
    }

    private String clean(String value) {
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private String upper(String value) {
        return value == null ? null : value.toUpperCase(Locale.ROOT);
    }

    private String safeKey(String value) {
        return value == null ? "" : value.toLowerCase(Locale.ROOT);
    }

    private String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) return v;
        }
        return null;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> searchPhotonFallback(String query, String countryCode) {
        try {
            URI uri = UriComponentsBuilder.fromUriString("https://photon.komoot.io/api/")
                    .queryParam("q", query)
                    .queryParam("limit", 1)
                    .build()
                    .encode()
                    .toUri();
            Map<String, Object> body = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(new ParameterizedTypeReference<>() {});
            if (body == null || !(body.get("features") instanceof List<?> features) || features.isEmpty()) {
                return null;
            }
            Object firstObj = features.get(0);
            if (!(firstObj instanceof Map<?, ?> feature)) {
                return null;
            }
            Map<String, Object> props = asMap(feature.get("properties"));
            Map<String, Object> geom = asMap(feature.get("geometry"));
            if (!(geom.get("coordinates") instanceof List<?> coords) || coords.size() < 2) {
                return null;
            }
            String featCountryCode = str(props.get("countrycode"));
            if (countryCode != null && featCountryCode != null && !countryCode.equalsIgnoreCase(featCountryCode)) {
                return null;
            }
            double lon = ((Number) coords.get(0)).doubleValue();
            double lat = ((Number) coords.get(1)).doubleValue();

            Map<String, Object> address = new java.util.LinkedHashMap<>();
            if (props.get("locality") != null) address.put("suburb", props.get("locality"));
            if (props.get("city") != null) address.put("city", props.get("city"));
            if (props.get("district") != null) address.put("state_district", props.get("district"));
            if (props.get("state") != null) address.put("state", props.get("state"));
            if (props.get("postcode") != null) address.put("postcode", props.get("postcode"));
            if (props.get("country") != null) address.put("country", props.get("country"));
            if (featCountryCode != null) address.put("country_code", featCountryCode.toLowerCase(Locale.ROOT));

            List<String> dispParts = new ArrayList<>();
            for (String k : List.of("name", "locality", "city", "district", "state", "postcode", "country")) {
                String v = str(props.get(k));
                if (v != null && !dispParts.contains(v)) dispParts.add(v);
            }

            Map<String, Object> normalized = new java.util.LinkedHashMap<>();
            normalized.put("lat", String.valueOf(lat));
            normalized.put("lon", String.valueOf(lon));
            normalized.put("display_name", dispParts.isEmpty() ? query : String.join(", ", dispParts));
            normalized.put("address", address);
            return normalized;
        } catch (Exception ex) {
            return null;
        }
    }

    private LocationCache buildApproximateIndiaGpsFallback(String cacheKey, double latitude, double longitude) {
        if (latitude < 6.5 || latitude > 37.5 || longitude < 68.0 || longitude > 97.5) {
            return null;
        }
        LocationCache entry = new LocationCache();
        entry.setCacheKey(cacheKey);
        entry.setLatitude(latitude);
        entry.setLongitude(longitude);
        entry.setDisplayName(String.format(Locale.ROOT, "GPS Coordinates (%.4f, %.4f), India", latitude, longitude));
        entry.setCity("Current GPS Area");
        entry.setCountry("India");
        entry.setCountryCode("IN");
        entry.setSourceName("BROWSER_GPS");
        entry.setAttribution("Browser Geolocation");
        entry.setCachedAt(LocalDateTime.now());
        return entry;
    }

    private record PinInfo(String locality, String district, String state) {}
}
