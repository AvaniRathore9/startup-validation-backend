package com.mycompany.marketresearch;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.RestClient;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.controller.StartupIdeaController;
import com.mycompany.entity.StartupIdea;
import com.mycompany.entity.User;
import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LiveCompetitorSearchRequest;
import com.mycompany.marketresearch.dto.LiveCompetitorSearchResponse;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.NearbyBusinessResponse;
import com.mycompany.marketresearch.dto.ProviderExecutionStatusDto;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;
import com.mycompany.marketresearch.provider.IndiaNewsProvider;
import com.mycompany.marketresearch.provider.ItunesAppSearchProvider;
import com.mycompany.marketresearch.provider.ProviderSearchResult;
import com.mycompany.marketresearch.provider.WikipediaSearchProvider;
import com.mycompany.marketresearch.service.BusinessDiscoveryService;
import com.mycompany.marketresearch.service.GeocodingService;
import com.mycompany.marketresearch.service.LiveCompetitorSearchService;

@SpringBootTest
@Transactional
class LiveCompetitorSearchTests {

    @Autowired
    private GeocodingService geocodingService;

    @Autowired
    private BusinessDiscoveryService businessDiscoveryService;

    @Autowired
    private StartupIdeaController ideaController;

    @Autowired
    private StartupIdeaRepository ideaRepository;

    @Autowired
    private UserRepository userRepository;

    @Test
    void acceptsTwoKilometerRadiusInCategoriesAndGeocoding() {
        var categories = businessDiscoveryService.listCategories();
        assertTrue(categories.size() >= 18, "Expected expanded business categories");
        assertTrue(categories.stream().anyMatch(c -> "FITNESS_SPORTS".equals(c.getCode())));
        assertTrue(categories.stream().anyMatch(c -> "PHARMACY_LAB".equals(c.getCode())));
        assertTrue(categories.stream().anyMatch(c -> "COWORKING_TECH".equals(c.getCode())));

        LocationRequest gpsReq = new LocationRequest();
        gpsReq.setLatitude(23.2332);
        gpsReq.setLongitude(77.4343);
        gpsReq.setRadiusKm(2);

        // If Nominatim rate-limits or succeeds, 2 km must never fail validation
        try {
            LocationResponse res = geocodingService.resolveLocation(gpsReq);
            assertEquals(2, res.getRadiusKm());
        } catch (com.mycompany.marketresearch.exception.InvalidLocationException ex) {
            fail("2 km radius should be accepted by GeocodingService: " + ex.getMessage());
        } catch (RuntimeException ignored) {
            // Network unavailability in offline environments is acceptable; validation passed
        }
    }

    @Test
    void merges2KmOfflineAndOnlineCompetitorsInParallel() {
        GeocodingService geoMock = mock(GeocodingService.class);
        BusinessDiscoveryService bizMock = mock(BusinessDiscoveryService.class);
        ItunesAppSearchProvider itunesMock = mock(ItunesAppSearchProvider.class);
        IndiaNewsProvider newsMock = mock(IndiaNewsProvider.class);
        WikipediaSearchProvider wikiMock = mock(WikipediaSearchProvider.class);

        LocationResponse bhopalLoc = new LocationResponse();
        bhopalLoc.setLocationResolved(true);
        bhopalLoc.setActiveMarketCoverage(true);
        bhopalLoc.setLatitude(23.2332);
        bhopalLoc.setLongitude(77.4343);
        bhopalLoc.setRadiusKm(2);
        bhopalLoc.setCity("Bhopal");
        bhopalLoc.setLocality("MP Nagar");
        bhopalLoc.setPinCode("462011");
        bhopalLoc.setDisplayName("MP Nagar, Bhopal, 462011, India");
        when(geoMock.resolveLocation(any(LocationRequest.class))).thenReturn(bhopalLoc);

        BusinessSummaryDto nearbyGym = new BusinessSummaryDto();
        nearbyGym.setName("Iron Core Fitness");
        nearbyGym.setCategoryCode("FITNESS_SPORTS");
        nearbyGym.setCategoryName("Gyms, Fitness & Sports Centers");
        nearbyGym.setLatitude(23.2350);
        nearbyGym.setLongitude(77.4350);
        nearbyGym.setDistanceKm(0.21);
        nearbyGym.setSourceName("OSM_OVERPASS");

        NearbyBusinessResponse nearbyResp = new NearbyBusinessResponse();
        nearbyResp.setLocation(bhopalLoc);
        nearbyResp.setBusinesses(List.of(nearbyGym));
        when(bizMock.discoverNearbyBusinesses(any(LocationResponse.class), eq("FITNESS_SPORTS"), anyInt(), anyInt(), anyBoolean()))
                .thenReturn(nearbyResp);

        RestClient.Builder photonBuilder = RestClient.builder();
        MockRestServiceServer photonServer = MockRestServiceServer.bindTo(photonBuilder).build();
        photonServer.expect(req -> assertTrue(req.getURI().toString().contains("photon.komoot.io")))
                .andRespond(withSuccess("""
                        {
                          "type": "FeatureCollection",
                          "features": [
                            {
                              "type": "Feature",
                              "properties": {
                                "osm_type": "N",
                                "osm_id": 123456,
                                "osm_key": "leisure",
                                "osm_value": "fitness_centre",
                                "name": "MP Nagar CrossFit",
                                "locality": "MP Nagar",
                                "city": "Bhopal",
                                "postcode": "462011"
                              },
                              "geometry": { "coordinates": [77.4380, 23.2360] }
                            },
                            {
                              "type": "Feature",
                              "properties": {
                                "osm_type": "N",
                                "osm_id": 999999,
                                "osm_key": "leisure",
                                "osm_value": "fitness_centre",
                                "name": "Far Away Gym",
                                "city": "Bhopal"
                              },
                              "geometry": { "coordinates": [77.5200, 23.3200] }
                            }
                          ]
                        }
                        """, MediaType.APPLICATION_JSON));

        UnifiedResearchResultDto app = new UnifiedResearchResultDto();
        app.setProvider("ITUNES_APPS");
        app.setTitle("Cult.fit — Fitness & Gym");
        app.setScore(4.7);
        app.setRetrievedAt(LocalDateTime.now());
        app.setSourceMetadata(Map.of("price", "Free", "ratingCount", 12500));
        when(itunesMock.search(any(MarketResearchSearchRequest.class)))
                .thenReturn(new ProviderSearchResult(
                        new ProviderExecutionStatusDto("ITUNES_APPS", "SUCCESS", 1, "OK"),
                        List.of(app)));

        UnifiedResearchResultDto news = new UnifiedResearchResultDto();
        news.setProvider("INDIA_NEWS");
        news.setTitle("Fitness studios expand in Bhopal");
        news.setUrl("https://news.google.com/example");
        when(newsMock.search(any(MarketResearchSearchRequest.class)))
                .thenReturn(new ProviderSearchResult(
                        new ProviderExecutionStatusDto("INDIA_NEWS", "SUCCESS", 1, "OK"),
                        List.of(news)));

        when(wikiMock.search(any(MarketResearchSearchRequest.class)))
                .thenReturn(new ProviderSearchResult(
                        new ProviderExecutionStatusDto("WIKIPEDIA", "SUCCESS", 0, "OK"),
                        List.of()));

        LiveCompetitorSearchService liveService = new LiveCompetitorSearchService(
                geoMock, bizMock, itunesMock, newsMock, wikiMock, photonBuilder.build());

        LiveCompetitorSearchRequest req = new LiveCompetitorSearchRequest();
        req.setIdeaName("Smart Gym & Fitness Studio");
        req.setCategory("Gyms, Fitness & Sports");
        req.setPinCode("462011");
        req.setRadiusKm(2);

        LiveCompetitorSearchResponse response = liveService.searchLive(req);

        assertEquals(2, response.getRadiusKm());
        assertEquals("FITNESS_SPORTS", response.getMappedOsmCategory());
        assertEquals(2, response.getOfflineCount(), "Should include Overpass + within-2km Photon, excluding >2km Far Away Gym");
        assertEquals(1, response.getOnlineCount());
        assertEquals(1, response.getMarketNews().size());
        assertTrue(response.getOfflineCompetitors().stream().noneMatch(b -> "Far Away Gym".equals(b.getName())));
        photonServer.verify();
    }

    @Test
    void freeUserCanStillListExistingIdeasAtLimit() {
        User freeUser = new User();
        freeUser.setFullName("Free Founder");
        freeUser.setEmail("free-list-test-" + System.nanoTime() + "@example.com");
        freeUser.setPassword("$2a$10$dummyhashedpasswordvalue12345678901234567890");
        freeUser.setRole("USER");
        freeUser.setSubscriptionPlan("FREE");
        freeUser.setSubscriptionStatus("ACTIVE");
        freeUser = userRepository.save(freeUser);

        for (int i = 1; i <= 3; i++) {
            StartupIdea idea = new StartupIdea();
            idea.setUser(freeUser);
            idea.setName("Idea " + i);
            idea.setCategory("FinTech");
            idea.setDescription("Desc " + i);
            ideaRepository.save(idea);
        }

        var auth = new UsernamePasswordAuthenticationToken(freeUser.getEmail(), "n/a", List.of());
        var listResp = ideaController.listIdeas(null, null, auth);
        assertEquals(200, listResp.getStatusCode().value());
        assertInstanceOf(List.class, listResp.getBody());
        assertEquals(3, ((List<?>) listResp.getBody()).size());
    }
}
