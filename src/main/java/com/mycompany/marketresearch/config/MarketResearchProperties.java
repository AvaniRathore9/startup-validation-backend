package com.mycompany.marketresearch.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "firstcheck.research")
public class MarketResearchProperties {

    private int cacheTtlHours = 24;
    private final ProviderConfig brave = new ProviderConfig();
    private final ProviderConfig tavily = new ProviderConfig();
    private final SimpleProviderConfig hackerNews = new SimpleProviderConfig();
    private final ProviderConfig stackExchange = new ProviderConfig();

    public int getCacheTtlHours() { return cacheTtlHours; }
    public void setCacheTtlHours(int cacheTtlHours) { this.cacheTtlHours = cacheTtlHours; }
    public ProviderConfig getBrave() { return brave; }
    public ProviderConfig getTavily() { return tavily; }
    public SimpleProviderConfig getHackerNews() { return hackerNews; }
    public ProviderConfig getStackExchange() { return stackExchange; }

    public static class SimpleProviderConfig {
        private boolean enabled = true;
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class ProviderConfig extends SimpleProviderConfig {
        private String apiKey = "";
        public String getApiKey() { return apiKey; }
        public void setApiKey(String apiKey) { this.apiKey = apiKey; }
    }
}
