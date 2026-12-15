package com.mycompany.marketresearch.controller;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.service.GeocodingService;
import com.mycompany.marketresearch.service.IndiaPostPinCodeClient;

@RestController
@RequestMapping("/api/market/location")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" })
public class LocationController {

    private final GeocodingService geocodingService;
    private final IndiaPostPinCodeClient indiaPostClient;

    public LocationController(GeocodingService geocodingService,
                              IndiaPostPinCodeClient indiaPostClient) {
        this.geocodingService = geocodingService;
        this.indiaPostClient = indiaPostClient;
    }

    @PostMapping("/resolve")
    public ResponseEntity<LocationResponse> resolveLocation(@RequestBody(required = false) LocationRequest request) {
        return ResponseEntity.ok(geocodingService.resolveLocation(request));
    }

    @GetMapping("/reverse")
    public ResponseEntity<LocationResponse> reverseGeocode(
            @RequestParam Double lat,
            @RequestParam Double lon,
            @RequestParam(required = false) Integer radiusKm) {
        return ResponseEntity.ok(geocodingService.reverseGeocode(lat, lon, radiusKm));
    }

    @GetMapping("/pincode/{pinCode}")
    public ResponseEntity<?> lookupIndianPinCode(@PathVariable String pinCode) {
        return ResponseEntity.ok(indiaPostClient.lookupPinCode(pinCode));
    }

    @GetMapping("/mp-cities")
    public ResponseEntity<?> getMadhyaPradeshCities() {
        return ResponseEntity.ok(java.util.Map.of(
                "priorityState", "Madhya Pradesh",
                "primaryCities", java.util.List.of("Bhopal", "Indore", "Ujjain", "Ratlam"),
                "additionalCities", java.util.List.of(
                        "Jabalpur", "Gwalior", "Sagar", "Dewas", "Satna", "Rewa",
                        "Burhanpur", "Khandwa", "Chhindwara", "Sehore", "Vidisha",
                        "Mandsaur", "Neemuch", "Narmadapuram", "Itarsi", "Pithampur",
                        "Dhar", "Khargone", "Betul", "Shajapur", "Nagda"
                ),
                "expansionNote", "Supports all Indian cities, towns, localities, PIN codes, and GPS coordinates dynamically."
        ));
    }
}
