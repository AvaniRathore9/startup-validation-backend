package com.mycompany.marketresearch.dto;

import java.util.List;

public class MarketResearchSearchRequest {

    private String idea;
    private List<String> keywords;
    private String country = "IN";
    private List<String> sources;
    private String searchDepth = "basic";
    private Integer maxResultsPerProvider = 5;

    public String getIdea() { return idea; }
    public void setIdea(String idea) { this.idea = idea; }
    public List<String> getKeywords() { return keywords; }
    public void setKeywords(List<String> keywords) { this.keywords = keywords; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public List<String> getSources() { return sources; }
    public void setSources(List<String> sources) { this.sources = sources; }
    public String getSearchDepth() { return searchDepth; }
    public void setSearchDepth(String searchDepth) { this.searchDepth = searchDepth; }
    public Integer getMaxResultsPerProvider() { return maxResultsPerProvider; }
    public void setMaxResultsPerProvider(Integer maxResultsPerProvider) { this.maxResultsPerProvider = maxResultsPerProvider; }
}
