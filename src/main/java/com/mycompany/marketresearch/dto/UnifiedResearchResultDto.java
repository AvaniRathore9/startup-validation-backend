package com.mycompany.marketresearch.dto;

import java.time.LocalDateTime;
import java.util.Map;

public class UnifiedResearchResultDto {

    private Long id;
    private String provider;
    private String resultType;
    private String title;
    private String description;
    private String url;
    private String publishedAt;
    private LocalDateTime retrievedAt;
    private Double score;
    private String category;
    private Map<String, Object> sourceMetadata;

    public Long getId() { return id; }
    public void setId(Long id) { this.id = id; }
    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getResultType() { return resultType; }
    public void setResultType(String resultType) { this.resultType = resultType; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getPublishedAt() { return publishedAt; }
    public void setPublishedAt(String publishedAt) { this.publishedAt = publishedAt; }
    public LocalDateTime getRetrievedAt() { return retrievedAt; }
    public void setRetrievedAt(LocalDateTime retrievedAt) { this.retrievedAt = retrievedAt; }
    public Double getScore() { return score; }
    public void setScore(Double score) { this.score = score; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public Map<String, Object> getSourceMetadata() { return sourceMetadata; }
    public void setSourceMetadata(Map<String, Object> sourceMetadata) { this.sourceMetadata = sourceMetadata; }
}
