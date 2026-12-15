package com.mycompany.marketresearch.entity;

import java.time.LocalDateTime;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.Table;

@Entity
@Table(
    name = "market_research_queries",
    indexes = {
        @Index(name = "uk_mr_query_hash", columnList = "query_hash", unique = true)
    }
)
public class MarketResearchQuery {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "query_hash", nullable = false, unique = true, length = 128)
    private String queryHash;

    @Column(nullable = false, length = 300)
    private String idea;

    @Column(length = 500)
    private String keywords;

    @Column(length = 10)
    private String country;

    @Column(length = 200)
    private String requestedSources;

    @Column(length = 200)
    private String successfulProviders;

    @Column(length = 1000)
    private String failedProvidersJson;

    private int totalResults;

    @Column(nullable = false)
    private LocalDateTime retrievedAt = LocalDateTime.now();

    public Long getId() { return id; }
    public String getQueryHash() { return queryHash; }
    public void setQueryHash(String queryHash) { this.queryHash = queryHash; }
    public String getIdea() { return idea; }
    public void setIdea(String idea) { this.idea = idea; }
    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public String getRequestedSources() { return requestedSources; }
    public void setRequestedSources(String requestedSources) { this.requestedSources = requestedSources; }
    public String getSuccessfulProviders() { return successfulProviders; }
    public void setSuccessfulProviders(String successfulProviders) { this.successfulProviders = successfulProviders; }
    public String getFailedProvidersJson() { return failedProvidersJson; }
    public void setFailedProvidersJson(String failedProvidersJson) { this.failedProvidersJson = failedProvidersJson; }
    public int getTotalResults() { return totalResults; }
    public void setTotalResults(int totalResults) { this.totalResults = totalResults; }
    public LocalDateTime getRetrievedAt() { return retrievedAt; }
    public void setRetrievedAt(LocalDateTime retrievedAt) { this.retrievedAt = retrievedAt; }
}
