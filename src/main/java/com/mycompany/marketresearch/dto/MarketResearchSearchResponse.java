package com.mycompany.marketresearch.dto;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

public class MarketResearchSearchResponse {

    private Long queryId;
    private String idea;
    private List<String> keywords;
    private String country;
    private boolean cached;
    private int totalResults;
    private List<String> successfulProviders;
    private List<ProviderExecutionStatusDto> failedProviders;
    private Map<String, List<UnifiedResearchResultDto>> providerResults;
    private String dataAccuracyNote;
    private LocalDateTime retrievedAt;

    public Long getQueryId() { return queryId; }
    public void setQueryId(Long queryId) { this.queryId = queryId; }
    public String getIdea() { return idea; }
    public void setIdea(String idea) { this.idea = idea; }
    public List<String> getKeywords() { return keywords; }
    public void setKeywords(List<String> keywords) { this.keywords = keywords; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public boolean isCached() { return cached; }
    public void setCached(boolean cached) { this.cached = cached; }
    public int getTotalResults() { return totalResults; }
    public void setTotalResults(int totalResults) { this.totalResults = totalResults; }
    public List<String> getSuccessfulProviders() { return successfulProviders; }
    public void setSuccessfulProviders(List<String> successfulProviders) { this.successfulProviders = successfulProviders; }
    public List<ProviderExecutionStatusDto> getFailedProviders() { return failedProviders; }
    public void setFailedProviders(List<ProviderExecutionStatusDto> failedProviders) { this.failedProviders = failedProviders; }
    public Map<String, List<UnifiedResearchResultDto>> getProviderResults() { return providerResults; }
    public void setProviderResults(Map<String, List<UnifiedResearchResultDto>> providerResults) { this.providerResults = providerResults; }
    public String getDataAccuracyNote() { return dataAccuracyNote; }
    public void setDataAccuracyNote(String dataAccuracyNote) { this.dataAccuracyNote = dataAccuracyNote; }
    public LocalDateTime getRetrievedAt() { return retrievedAt; }
    public void setRetrievedAt(LocalDateTime retrievedAt) { this.retrievedAt = retrievedAt; }
}
