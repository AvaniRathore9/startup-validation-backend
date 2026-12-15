package com.mycompany.marketresearch;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.client.RestClient;

import com.mycompany.marketresearch.config.MarketResearchProperties;
import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.MarketResearchSearchResponse;
import com.mycompany.marketresearch.provider.BraveSearchProvider;
import com.mycompany.marketresearch.provider.HackerNewsProvider;
import com.mycompany.marketresearch.provider.ProviderExecutionSupport;
import com.mycompany.marketresearch.provider.ProviderSearchResult;
import com.mycompany.marketresearch.provider.StackExchangeProvider;
import com.mycompany.marketresearch.provider.TavilySearchProvider;
import com.mycompany.marketresearch.repository.MarketResearchItemRepository;
import com.mycompany.marketresearch.repository.MarketResearchQueryRepository;
import com.mycompany.marketresearch.service.MarketResearchService;

import tools.jackson.databind.ObjectMapper;

@SpringBootTest
@Transactional
class MarketResearchPhase1Tests {

    @Autowired
    private MarketResearchQueryRepository queryRepository;

    @Autowired
    private MarketResearchItemRepository itemRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private ProviderExecutionSupport support;
    private MarketResearchProperties props;

    @BeforeEach
    void setUp() {
        support = new ProviderExecutionSupport();
        props = new MarketResearchProperties();
    }

    // 1. Brave API connection
    @Test
    void testBraveApiConnection() {
        props.getBrave().setApiKey("test-brave-key");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BraveSearchProvider provider = new BraveSearchProvider(builder.build(), props, support);

        String braveJson = """
            {"web":{"results":[{"title":"Blinkit India","url":"https://blinkit.com","description":"Quick grocery","page_age":"2026-01-01","meta_url":{"hostname":"blinkit.com"}}]}}
            """;
        server.expect(requestTo("https://api.search.brave.com/res/v1/web/search?q=grocery%20delivery&country=IN&count=5"))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("X-Subscription-Token", "test-brave-key"))
                .andRespond(withSuccess(braveJson, MediaType.APPLICATION_JSON));

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("grocery delivery");
        ProviderSearchResult res = provider.search(req);

        assertTrue(res.isSuccess());
        assertEquals(1, res.items().size());
        assertEquals("BRAVE", res.items().get(0).getProvider());
        assertEquals("https://blinkit.com", res.items().get(0).getUrl());
        server.verify();
    }

    // 2. Tavily API connection
    @Test
    void testTavilyApiConnection() {
        props.getTavily().setApiKey("tvly-test-key");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TavilySearchProvider provider = new TavilySearchProvider(builder.build(), props, support);

        String tavilyJson = """
            {"results":[{"title":"India Quick Commerce Report","url":"https://example.in/qc","content":"Market growing fast","score":0.94}]}
            """;
        server.expect(requestTo("https://api.tavily.com/search"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer tvly-test-key"))
                .andRespond(withSuccess(tavilyJson, MediaType.APPLICATION_JSON));

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("quick commerce");
        req.setSearchDepth("advanced");
        ProviderSearchResult res = provider.search(req);

        assertTrue(res.isSuccess());
        assertEquals(1, res.items().size());
        assertEquals("AI_WEB_EXTRACTION", res.items().get(0).getResultType());
        assertEquals(0.94, res.items().get(0).getScore());
        server.verify();
    }

    // 3. Hacker News API connection
    @Test
    void testHackerNewsApiConnection() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        HackerNewsProvider provider = new HackerNewsProvider(builder.build(), props, support);

        server.expect(requestTo("https://hacker-news.firebaseio.com/v0/topstories.json"))
                .andRespond(withSuccess("[101]", MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://hacker-news.firebaseio.com/v0/item/101.json"))
                .andRespond(withSuccess("""
                    {"id":101,"type":"story","title":"Online grocery startup lessons","url":"https://news.ycombinator.com/item?id=101","score":88,"time":1700000000,"by":"founder","descendants":1,"kids":[202]}
                    """, MediaType.APPLICATION_JSON));
        server.expect(requestTo("https://hacker-news.firebaseio.com/v0/item/202.json"))
                .andRespond(withSuccess("""
                    {"id":202,"type":"comment","text":"Unit economics matter most."}
                    """, MediaType.APPLICATION_JSON));

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("grocery");
        ProviderSearchResult res = provider.search(req);

        assertTrue(res.isSuccess());
        assertEquals(1, res.items().size());
        assertEquals("HACKER_NEWS", res.items().get(0).getProvider());
        assertEquals(88.0, res.items().get(0).getScore());
        server.verify();
    }

    // 4. Stack Exchange API connection (GZIP + backoff)
    @Test
    void testStackExchangeApiConnectionWithGzip() throws Exception {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        StackExchangeProvider provider = new StackExchangeProvider(builder.build(), props, support, objectMapper);

        String seJson = """
            {"items":[{"question_id":555,"title":"Real-time inventory sync problem","link":"https://stackoverflow.com/q/555","score":12,"answer_count":0,"is_answered":false,"tags":["inventory","backend"],"creation_date":1700000000}],"quota_remaining":299,"backoff":1}
            """;
        ByteArrayOutputStream baos = new ByteArrayOutputStream();
        try (GZIPOutputStream gzip = new GZIPOutputStream(baos)) {
            gzip.write(seJson.getBytes(StandardCharsets.UTF_8));
        }

        HttpHeaders headers = new HttpHeaders();
        headers.set(HttpHeaders.CONTENT_ENCODING, "gzip");
        server.expect(requestTo("https://api.stackexchange.com/2.3/search/advanced?order=desc&sort=relevance&q=inventory&site=stackoverflow&pagesize=5"))
                .andRespond(withSuccess(baos.toByteArray(), MediaType.APPLICATION_JSON).headers(headers));

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("inventory");
        ProviderSearchResult res = provider.search(req);

        assertTrue(res.isSuccess());
        assertEquals(1, res.items().size());
        assertEquals("STACK_EXCHANGE", res.items().get(0).getProvider());
        assertEquals(299, res.items().get(0).getSourceMetadata().get("quotaRemaining"));
        server.verify();
    }

    // 5. Missing API key handling
    @Test
    void testMissingApiKeyHandling() {
        RestClient client = RestClient.create();
        BraveSearchProvider brave = new BraveSearchProvider(client, props, support);
        TavilySearchProvider tavily = new TavilySearchProvider(client, props, support);

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("online grocery");

        ProviderSearchResult braveRes = brave.search(req);
        ProviderSearchResult tavilyRes = tavily.search(req);

        assertFalse(braveRes.isSuccess());
        assertEquals("MISSING_API_KEY", braveRes.status().getStatus());
        assertFalse(tavilyRes.isSuccess());
        assertEquals("MISSING_API_KEY", tavilyRes.status().getStatus());
    }

    // 6. Invalid API key handling
    @Test
    void testInvalidApiKeyHandling() {
        props.getBrave().setApiKey("bad-key");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BraveSearchProvider brave = new BraveSearchProvider(builder.build(), props, support);

        server.expect(requestTo("https://api.search.brave.com/res/v1/web/search?q=grocery&country=IN&count=5"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("grocery");
        ProviderSearchResult res = brave.search(req);

        assertFalse(res.isSuccess());
        assertEquals("INVALID_API_KEY", res.status().getStatus());
        server.verify();
    }

    // 7. Rate limit handling (429 retry + failure status)
    @Test
    void testRateLimitHandling() {
        props.getTavily().setApiKey("tvly-key");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        TavilySearchProvider tavily = new TavilySearchProvider(builder.build(), props, support);

        server.expect(requestTo("https://api.tavily.com/search"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        server.expect(requestTo("https://api.tavily.com/search"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("grocery");
        ProviderSearchResult res = tavily.search(req);

        assertFalse(res.isSuccess());
        assertEquals("RATE_LIMITED", res.status().getStatus());
        server.verify();
    }

    // 8. Timeout handling
    @Test
    void testTimeoutHandling() {
        props.getBrave().setApiKey("test-key");
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        BraveSearchProvider brave = new BraveSearchProvider(builder.build(), props, support);

        server.expect(requestTo("https://api.search.brave.com/res/v1/web/search?q=grocery&country=IN&count=5"))
                .andRespond(req -> { throw new ResourceAccessException("Read timed out"); });

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("grocery");
        ProviderSearchResult res = brave.search(req);

        assertFalse(res.isSuccess());
        assertEquals("TIMEOUT_OR_UNREACHABLE", res.status().getStatus());
        server.verify();
    }

    // 9, 10, 11, 12. Partial failure, combined search, DB persistence, and cache behaviour
    @Test
    void testCombinedSearchPartialFailurePersistenceAndCache() {
        // Brave missing key, Tavily 401 invalid key, HN succeeds -> partial failure succeeds overall
        props.getTavily().setApiKey("bad-tvly");
        RestClient.Builder tavilyBuilder = RestClient.builder();
        MockRestServiceServer tavilyServer = MockRestServiceServer.bindTo(tavilyBuilder).build();
        tavilyServer.expect(requestTo("https://api.tavily.com/search"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        RestClient.Builder hnBuilder = RestClient.builder();
        MockRestServiceServer hnServer = MockRestServiceServer.bindTo(hnBuilder).build();
        hnServer.expect(requestTo("https://hacker-news.firebaseio.com/v0/topstories.json"))
                .andRespond(withSuccess("[901]", MediaType.APPLICATION_JSON));
        hnServer.expect(requestTo("https://hacker-news.firebaseio.com/v0/item/901.json"))
                .andRespond(withSuccess("""
                    {"id":901,"type":"story","title":"Quick commerce India test","url":"https://example.com/hn-901","score":42,"time":1700000000}
                    """, MediaType.APPLICATION_JSON));

        BraveSearchProvider brave = new BraveSearchProvider(RestClient.create(), props, support);
        TavilySearchProvider tavily = new TavilySearchProvider(tavilyBuilder.build(), props, support);
        HackerNewsProvider hn = new HackerNewsProvider(hnBuilder.build(), props, support);
        StackExchangeProvider se = new StackExchangeProvider(RestClient.create(), props, support, objectMapper);

        MarketResearchService service = new MarketResearchService(
                List.of(brave, tavily, hn, se), hn, se, props,
                queryRepository, itemRepository, objectMapper);

        MarketResearchSearchRequest req = new MarketResearchSearchRequest();
        req.setIdea("Quick commerce India unique test");
        req.setKeywords(List.of("quick commerce"));
        req.setSources(List.of("BRAVE", "TAVILY", "HACKER_NEWS"));

        // First call -> hits providers, persists to DB
        MarketResearchSearchResponse first = service.search(req);
        assertFalse(first.isCached());
        assertEquals(List.of("HACKER_NEWS"), first.getSuccessfulProviders());
        assertEquals(2, first.getFailedProviders().size());
        assertEquals(1, first.getTotalResults());
        assertNotNull(first.getQueryId());
        assertTrue(queryRepository.findById(first.getQueryId()).isPresent());
        assertEquals(1, itemRepository.findByQueryIdOrderByIdAsc(first.getQueryId()).size());

        // Second identical call -> served from MySQL cache without hitting HN/Tavily again
        MarketResearchSearchResponse second = service.search(req);
        assertTrue(second.isCached());
        assertEquals(first.getQueryId(), second.getQueryId());
        assertEquals(1, second.getTotalResults());

        hnServer.verify();
        tavilyServer.verify();
    }
}
