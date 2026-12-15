package com.mycompany.service.report;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;

import com.mycompany.Repository.StartupIdeaRepository;
import com.mycompany.Repository.UserRepository;
import com.mycompany.Repository.ValidationReportRepository;
import com.mycompany.controller.ReportController;
import com.mycompany.dto.report.MarketReportRequest;
import com.mycompany.dto.report.MarketReportResponse;
import com.mycompany.entity.User;
import com.mycompany.marketresearch.dto.BusinessSummaryDto;
import com.mycompany.marketresearch.dto.LocationRequest;
import com.mycompany.marketresearch.dto.LocationResponse;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.MarketResearchSearchResponse;
import com.mycompany.marketresearch.dto.NearbyBusinessResponse;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;
import com.mycompany.marketresearch.service.BusinessDiscoveryService;
import com.mycompany.marketresearch.service.GeocodingService;
import com.mycompany.marketresearch.service.MarketResearchService;
import com.mycompany.service.NotificationService;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Transactional
class MarketReportTests {

    @Autowired
    private ValidationReportRepository reportRepository;

    @Autowired
    private StartupIdeaRepository ideaRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ReportController reportController;

    @Test
    void generatesFinanceGroceryAndFitnessReportsWithTop2RelevanceAndPdf() {
        GeocodingService geoMock = mock(GeocodingService.class);
        BusinessDiscoveryService bizMock = mock(BusinessDiscoveryService.class);
        MarketResearchService mrMock = mock(MarketResearchService.class);

        LocationResponse jaipurLoc = new LocationResponse();
        jaipurLoc.setLocationResolved(true);
        jaipurLoc.setActiveMarketCoverage(true);
        jaipurLoc.setDisplayName("Jaipur, Rajasthan, India");
        jaipurLoc.setCity("Jaipur");
        jaipurLoc.setState("Rajasthan");
        jaipurLoc.setCountry("India");
        jaipurLoc.setPinCode("302001");
        jaipurLoc.setLatitude(26.9124);
        jaipurLoc.setLongitude(75.7873);
        jaipurLoc.setRadiusKm(5);
        jaipurLoc.setSourceName("NOMINATIM_OSM");
        when(geoMock.resolveLocation(any(LocationRequest.class))).thenReturn(jaipurLoc);

        CompetitorRankingService rankingService = new CompetitorRankingService(geoMock);
        CustomerReviewAnalysisService reviewService = new CustomerReviewAnalysisService();
        MarketOpportunityService oppService = new MarketOpportunityService();
        SwotAnalysisService swotService = new SwotAnalysisService();
        MarketReportPdfService pdfService = new MarketReportPdfService();

        NotificationService notifMock = mock(NotificationService.class);

        MarketReportService reportService = new MarketReportService(
                reportRepository, ideaRepository, mrMock, bizMock, geoMock,
                rankingService, reviewService, oppService, swotService, pdfService, notifMock, new ObjectMapper());

        User user = new User();
        user.setFullName("Test Founder");
        user.setEmail("report-test-" + System.nanoTime() + "@example.com");
        user.setPassword("$2a$10$dummyhashedpasswordvalue12345678901234567890");
        user.setRole("USER");
        user = userRepository.save(user);

        // 1. AI Personal Finance Assistant
        mockProvidersForScenario(mrMock, bizMock, jaipurLoc,
                "ET Money Finance App", "Personal finance and mutual funds in India", "Free", 4.6, 12000,
                "Jupiter Money Banking", "Digital banking and expense budgeting app", "Free", 4.4, 8500,
                "Jaipur FinCorp Office", 26.915, 75.790);

        MarketReportRequest req1 = new MarketReportRequest();
        req1.setIdeaName("AI Personal Finance Assistant");
        req1.setCategory("FinTech");
        req1.setDescription("AI budgeting and UPI expense tracking for young Indians");
        req1.setTargetCity("Jaipur");

        MarketReportResponse financeReport = reportService.generateReport(user, req1);
        assertNotNull(financeReport.getReportId());
        assertEquals(2, financeReport.getTopCompetitors().size());
        assertTrue(financeReport.getTopCompetitors().get(0).name().contains("ET Money")
                || financeReport.getTopCompetitors().get(0).name().contains("Jupiter"));
        assertNotNull(financeReport.getCompetitorLocationAnalysis());
        assertFalse(financeReport.getCompetitorLocationAnalysis().mapMarkers().isEmpty());
        assertTrue(financeReport.getSwotAnalysis().label().contains("AI-Assisted"));
        assertTrue(financeReport.getFinalAssessment().opportunityScore() > 0);

        // Verify PDF export output
        var entity = reportRepository.findByIdAndUserId(financeReport.getReportId(), user.getId()).orElseThrow();
        byte[] pdfBytes = reportService.exportPdf(entity);
        String pdfStr = new String(pdfBytes, StandardCharsets.ISO_8859_1);
        assertTrue(pdfStr.startsWith("%PDF-1.4"), "Expected valid PDF 1.4 header");
        assertTrue(pdfStr.contains("%%EOF"), "Expected PDF EOF marker");
        assertTrue(pdfStr.contains("AI Personal Finance Assistant"));

        // Verify ownership protection (another user cannot read or download)
        var unauthResp = reportController.getReport(financeReport.getReportId(), null);
        assertEquals(401, unauthResp.getStatusCode().value());

        // 2. Grocery Delivery Startup (including missing ratings on local shop)
        mockProvidersForScenario(mrMock, bizMock, jaipurLoc,
                "Blinkit Grocery Delivery", "10 minute online grocery delivery in India", "Free", 4.5, 50000,
                "BigBasket Smart Kirana", "Online supermarket and groceries", "Free", 4.3, 40000,
                "Sharma Kirana & Grocery Store", 26.920, 75.795);

        MarketReportRequest req2 = new MarketReportRequest();
        req2.setIdeaName("Hyperlocal Grocery Delivery");
        req2.setCategory("E-commerce");
        req2.setDescription("Fast neighborhood kirana grocery delivery");
        req2.setTargetCity("Jaipur");

        MarketReportResponse groceryReport = reportService.generateReport(user, req2);
        assertEquals(2, groceryReport.getTopCompetitors().size());
        assertTrue(groceryReport.getSourcesAndReferences().size() >= 2);

        // 3. Fitness Application (handles missing ratings & missing coordinates gracefully)
        mockMissingMetadataScenario(mrMock, bizMock, jaipurLoc, "Cult.fit Wellness", "Fitness and home workout tracker");
        MarketReportRequest req3 = new MarketReportRequest();
        req3.setIdeaName("Home Fitness Coach App");
        req3.setCategory("Fitness & Wellness");
        req3.setDescription("Personalized guided workout app");
        req3.setTargetCity("Jaipur");

        MarketReportResponse fitnessReport = reportService.generateReport(user, req3);
        assertFalse(fitnessReport.getTopCompetitors().isEmpty());
        assertEquals("Rating unavailable", fitnessReport.getTopCompetitors().get(0).ratings().ratingDisplay());
        assertFalse(fitnessReport.getPricingAnalysis().sufficientChartData());
    }

    private void mockProvidersForScenario(MarketResearchService mrMock,
                                          BusinessDiscoveryService bizMock,
                                          LocationResponse loc,
                                          String app1, String desc1, String price1, double r1, int rc1,
                                          String app2, String desc2, String price2, double r2, int rc2,
                                          String localName, double lat, double lon) {
        UnifiedResearchResultDto d1 = new UnifiedResearchResultDto();
        d1.setProvider("ITUNES_APPS");
        d1.setResultType("MOBILE_APP_COMPETITOR");
        d1.setTitle(app1);
        d1.setDescription(desc1);
        d1.setUrl("https://apps.apple.com/in/app/test1");
        d1.setScore(r1);
        d1.setCategory("Finance");
        d1.setRetrievedAt(LocalDateTime.now());
        d1.setSourceMetadata(Map.of("appName", app1, "price", price1, "ratingCount", rc1, "priceAmount", 0.0, "currency", "INR"));

        UnifiedResearchResultDto d2 = new UnifiedResearchResultDto();
        d2.setProvider("ITUNES_APPS");
        d2.setResultType("MOBILE_APP_COMPETITOR");
        d2.setTitle(app2);
        d2.setDescription(desc2);
        d2.setUrl("https://apps.apple.com/in/app/test2");
        d2.setScore(r2);
        d2.setCategory("Finance");
        d2.setRetrievedAt(LocalDateTime.now());
        d2.setSourceMetadata(Map.of("appName", app2, "price", price2, "ratingCount", rc2, "priceAmount", 0.0, "currency", "INR"));

        UnifiedResearchResultDto hn = new UnifiedResearchResultDto();
        hn.setProvider("HACKER_NEWS");
        hn.setResultType("STARTUP_DISCUSSION");
        hn.setTitle("Users complain about hidden fee and slow support in finance/grocery apps");
        hn.setDescription("Need fast instant tracking and transparent INR fees.");
        hn.setUrl("https://news.ycombinator.com/item?id=1");
        hn.setRetrievedAt(LocalDateTime.now());

        MarketResearchSearchResponse mrResp = new MarketResearchSearchResponse();
        mrResp.setProviderResults(Map.of("ITUNES_APPS", List.of(d1, d2), "HACKER_NEWS", List.of(hn)));
        when(mrMock.search(any(MarketResearchSearchRequest.class))).thenReturn(mrResp);

        BusinessSummaryDto biz = new BusinessSummaryDto();
        biz.setId(99L);
        biz.setName(localName);
        biz.setCategoryName("Local Competitor");
        biz.setAddress("MI Road, Jaipur");
        biz.setCity("Jaipur");
        biz.setState("Rajasthan");
        biz.setPinCode("302001");
        biz.setLatitude(lat);
        biz.setLongitude(lon);
        biz.setDistanceKm(0.6);
        biz.setSourceName("OSM_OVERPASS");
        biz.setSourceUrl("https://www.openstreetmap.org/node/99");
        biz.setRetrievedAt(LocalDateTime.now());

        NearbyBusinessResponse nbResp = new NearbyBusinessResponse();
        nbResp.setLocation(loc);
        nbResp.setBusinesses(List.of(biz));
        when(bizMock.discoverNearbyBusinesses(any(), any(), anyInt(), anyInt())).thenReturn(nbResp);
    }

    private void mockMissingMetadataScenario(MarketResearchService mrMock,
                                             BusinessDiscoveryService bizMock,
                                             LocationResponse loc,
                                             String title, String desc) {
        UnifiedResearchResultDto web = new UnifiedResearchResultDto();
        web.setProvider("BRAVE");
        web.setResultType("WEB_RESULT");
        web.setTitle(title);
        web.setDescription(desc);
        web.setUrl("https://example.in/fitness");
        web.setRetrievedAt(LocalDateTime.now());

        MarketResearchSearchResponse mrResp = new MarketResearchSearchResponse();
        mrResp.setProviderResults(Map.of("BRAVE", List.of(web)));
        when(mrMock.search(any(MarketResearchSearchRequest.class))).thenReturn(mrResp);

        NearbyBusinessResponse emptyNb = new NearbyBusinessResponse();
        emptyNb.setLocation(loc);
        emptyNb.setBusinesses(List.of());
        when(bizMock.discoverNearbyBusinesses(any(), any(), anyInt(), anyInt())).thenReturn(emptyNb);
    }
}
