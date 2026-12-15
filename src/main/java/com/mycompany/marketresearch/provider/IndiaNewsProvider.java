package com.mycompany.marketresearch.provider;

import java.io.ByteArrayInputStream;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

/**
 * Free, keyless India-localized market & startup news feed via Google News India RSS.
 */
@Component
public class IndiaNewsProvider implements ResearchProvider {

    private static final String NEWS_RSS_URL = "https://news.google.com/rss/search";

    private final RestClient restClient;
    private final ProviderExecutionSupport support;

    public IndiaNewsProvider(RestClient marketResearchRestClient,
                             ProviderExecutionSupport support) {
        this.restClient = marketResearchRestClient;
        this.support = support;
    }

    @Override
    public ProviderType getType() {
        return ProviderType.INDIA_NEWS;
    }

    @Override
    public ProviderSearchResult search(MarketResearchSearchRequest request) {
        String query = support.buildQueryString(request);
        if (query.isBlank()) {
            return support.failed(ProviderType.INDIA_NEWS, "INVALID_QUERY", "Search query is empty");
        }

        int maxResults = support.safeLimit(request.getMaxResultsPerProvider(), 5, 15);
        String indiaQuery = query + " India";

        return support.executeWithRetry(ProviderType.INDIA_NEWS, () -> {
            URI uri = UriComponentsBuilder.fromUriString(NEWS_RSS_URL)
                    .queryParam("q", indiaQuery)
                    .queryParam("hl", "en-IN")
                    .queryParam("gl", "IN")
                    .queryParam("ceid", "IN:en")
                    .build()
                    .encode()
                    .toUri();

            String xml = restClient.get()
                    .uri(uri)
                    .retrieve()
                    .body(String.class);

            if (xml == null || xml.isBlank()) {
                return List.of();
            }
            try {
                return parseRss(xml, maxResults);
            } catch (Exception ex) {
                throw new IllegalStateException("Failed to parse India News RSS feed: " + ex.getMessage(), ex);
            }
        });
    }

    private List<UnifiedResearchResultDto> parseRss(String xml, int maxResults) throws Exception {
        DocumentBuilderFactory dbf = DocumentBuilderFactory.newInstance();
        dbf.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
        Document doc = dbf.newDocumentBuilder()
                .parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));

        NodeList itemNodes = doc.getElementsByTagName("item");
        List<UnifiedResearchResultDto> results = new ArrayList<>();
        LocalDateTime now = LocalDateTime.now();

        int count = Math.min(itemNodes.getLength(), maxResults);
        for (int i = 0; i < count; i++) {
            Element el = (Element) itemNodes.item(i);
            String title = tagText(el, "title");
            String link = tagText(el, "link");
            String pubDate = tagText(el, "pubDate");
            String sourceName = tagText(el, "source");
            if (title == null || link == null) continue;

            UnifiedResearchResultDto dto = new UnifiedResearchResultDto();
            dto.setId((long) (i + 1));
            dto.setProvider(ProviderType.INDIA_NEWS.name());
            dto.setResultType("INDIA_NEWS_ARTICLE");
            dto.setTitle(title);
            dto.setDescription("India market news" + (sourceName != null ? " via " + sourceName : ""));
            dto.setUrl(link);
            dto.setPublishedAt(pubDate);
            dto.setRetrievedAt(now);
            dto.setCategory("India Market News");

            Map<String, Object> meta = new LinkedHashMap<>();
            if (sourceName != null) meta.put("publisher", sourceName);
            meta.put("region", "India (en-IN)");
            dto.setSourceMetadata(meta);
            results.add(dto);
        }
        return results;
    }

    private String tagText(Element parent, String tag) {
        NodeList nodes = parent.getElementsByTagName(tag);
        if (nodes.getLength() == 0) return null;
        String text = nodes.item(0).getTextContent();
        return text != null && !text.isBlank() ? text.trim() : null;
    }
}
