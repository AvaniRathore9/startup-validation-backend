package com.mycompany.marketresearch.controller;

import java.util.List;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.CrossOrigin;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.mycompany.marketresearch.dto.BusinessCategoryDto;
import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.NearbyBusinessResponse;
import com.mycompany.marketresearch.service.BusinessDiscoveryService;

@RestController
@RequestMapping("/api/market/businesses")
@CrossOrigin(origins = { "http://localhost:5173", "http://127.0.0.1:5173" })
public class BusinessDiscoveryController {

    private final BusinessDiscoveryService discoveryService;

    public BusinessDiscoveryController(BusinessDiscoveryService discoveryService) {
        this.discoveryService = discoveryService;
    }

    @GetMapping("/nearby")
    public ResponseEntity<NearbyBusinessResponse> findNearbyBusinesses(
            @RequestParam(required = false) Double lat,
            @RequestParam(required = false) Double lon,
            @RequestParam(required = false) String country,
            @RequestParam(required = false) String countryCode,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String city,
            @RequestParam(required = false) String district,
            @RequestParam(required = false) String locality,
            @RequestParam(required = false) String pinCode,
            @RequestParam(required = false) Integer radiusKm,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size,
            @RequestParam(defaultValue = "false") boolean forceRefresh) {

        LocationRequest loc = new LocationRequest();
        loc.setLatitude(lat);
        loc.setLongitude(lon);
        loc.setCountry(country);
        loc.setCountryCode(countryCode);
        loc.setState(state);
        loc.setCity(city);
        loc.setDistrict(district);
        loc.setLocality(locality);
        loc.setPinCode(pinCode);
        loc.setRadiusKm(radiusKm);

        return ResponseEntity.ok(discoveryService.discoverNearbyBusinesses(loc, category, page, size, forceRefresh));
    }

    @GetMapping("/categories")
    public ResponseEntity<List<BusinessCategoryDto>> getCategories() {
        return ResponseEntity.ok(discoveryService.listCategories());
    }

    @GetMapping("/saved")
    public ResponseEntity<List<BusinessSummaryDto>> getSavedBusinesses(
            @RequestParam(required = false) String query,
            @RequestParam(required = false) String category) {
        return ResponseEntity.ok(discoveryService.listSavedBusinesses(query, category));
    }

    @GetMapping("/compare")
    public ResponseEntity<?> compareCities(
            @RequestParam(required = false) List<String> cities,
            @RequestParam(required = false) String category,
            @RequestParam(defaultValue = "5") int radiusKm) {
        return ResponseEntity.ok(discoveryService.compareCities(cities, category, radiusKm));
    }

    @GetMapping("/{id}")
    public ResponseEntity<BusinessSummaryDto> getBusinessById(@PathVariable Long id) {
        return ResponseEntity.ok(discoveryService.getBusinessById(id));
    }
}
