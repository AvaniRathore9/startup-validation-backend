package com.mycompany.entity;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "validation_reports")
public class ValidationReport {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    private Long ideaId;

    @Column(nullable = false, length = 250)
    private String title;

    @Column(nullable = false, length = 80)
    private String reportType = "Idea Validation";

    @Column(length = 2000)
    private String summary;

    @Column(columnDefinition = "LONGTEXT")
    private String contentJson;

    private Integer researchResultCount = 0;

    private Integer competitorCount = 0;

    @Column(length = 120)
    private String targetCity;

    private Integer opportunityScore;

    @Column(length = 200)
    private String topCompetitor1;

    @Column(length = 200)
    private String topCompetitor2;

    @Column(nullable = false, length = 40)
    private String status = "Completed";

    @Column(name = "share_token", unique = true, length = 64)
    private String shareToken;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public Long getIdeaId() { return ideaId; }
    public void setIdeaId(Long ideaId) { this.ideaId = ideaId; }
    public String getTitle() { return title; }
    public void setTitle(String title) { this.title = title; }
    public String getReportType() { return reportType; }
    public void setReportType(String reportType) { this.reportType = reportType; }
    public String getSummary() { return summary; }
    public void setSummary(String summary) { this.summary = summary; }
    public String getContentJson() { return contentJson; }
    public void setContentJson(String contentJson) { this.contentJson = contentJson; }
    public Integer getResearchResultCount() { return researchResultCount; }
    public void setResearchResultCount(Integer researchResultCount) { this.researchResultCount = researchResultCount; }
    public Integer getCompetitorCount() { return competitorCount; }
    public void setCompetitorCount(Integer competitorCount) { this.competitorCount = competitorCount; }
    public String getTargetCity() { return targetCity; }
    public void setTargetCity(String targetCity) { this.targetCity = targetCity; }
    public Integer getOpportunityScore() { return opportunityScore; }
    public void setOpportunityScore(Integer opportunityScore) { this.opportunityScore = opportunityScore; }
    public String getTopCompetitor1() { return topCompetitor1; }
    public void setTopCompetitor1(String topCompetitor1) { this.topCompetitor1 = topCompetitor1; }
    public String getTopCompetitor2() { return topCompetitor2; }
    public void setTopCompetitor2(String topCompetitor2) { this.topCompetitor2 = topCompetitor2; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getShareToken() { return shareToken; }
    public void setShareToken(String shareToken) { this.shareToken = shareToken; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
}
