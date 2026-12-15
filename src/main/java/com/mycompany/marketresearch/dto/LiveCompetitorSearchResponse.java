package com.mycompany.marketresearch.dto;

import java.time.LocalDateTime;
import java.util.List;

public class LiveCompetitorSearchResponse {

    private String ideaName;
    private String ideaCategory;
    private String mappedOsmCategory;
    private int radiusKm;
    private long responseTimeMs;
    private LocationResponse location;
    private int offlineCount;
    private int onlineCount;
    private int totalCompetitors;
    private boolean broadenedToAllCategories;
    private List<String> dataSourcesUsed;
    private List<ProviderExecutionStatusDto> sourceStatuses;
    private List<BusinessSummaryDto> offlineCompetitors;
    private List<UnifiedResearchResultDto> onlineCompetitors;
    private List<UnifiedResearchResultDto> marketNews;
    private String coverageNote;
    private LocalDateTime retrievedAt;

    public String getIdeaName() { return ideaName; }
    public void setIdeaName(String ideaName) { this.ideaName = ideaName; }
    public String getIdeaCategory() { return ideaCategory; }
    public void setIdeaCategory(String ideaCategory) { this.ideaCategory = ideaCategory; }
    public String getMappedOsmCategory() { return mappedOsmCategory; }
    public void setMappedOsmCategory(String mappedOsmCategory) { this.mappedOsmCategory = mappedOsmCategory; }
    public int getRadiusKm() { return radiusKm; }
    public void setRadiusKm(int radiusKm) { this.radiusKm = radiusKm; }
    public long getResponseTimeMs() { return responseTimeMs; }
    public void setResponseTimeMs(long responseTimeMs) { this.responseTimeMs = responseTimeMs; }
    public LocationResponse getLocation() { return location; }
    public void setLocation(LocationResponse location) { this.location = location; }
    public int getOfflineCount() { return offlineCount; }
    public void setOfflineCount(int offlineCount) { this.offlineCount = offlineCount; }
    public int getOnlineCount() { return onlineCount; }
    public void setOnlineCount(int onlineCount) { this.onlineCount = onlineCount; }
    public int getTotalCompetitors() { return totalCompetitors; }
    public void setTotalCompetitors(int totalCompetitors) { this.totalCompetitors = totalCompetitors; }
    public boolean isBroadenedToAllCategories() { return broadenedToAllCategories; }
    public void setBroadenedToAllCategories(boolean broadenedToAllCategories) { this.broadenedToAllCategories = broadenedToAllCategories; }
    public List<String> getDataSourcesUsed() { return dataSourcesUsed; }
    public void setDataSourcesUsed(List<String> dataSourcesUsed) { this.dataSourcesUsed = dataSourcesUsed; }
    public List<ProviderExecutionStatusDto> getSourceStatuses() { return sourceStatuses; }
    public void setSourceStatuses(List<ProviderExecutionStatusDto> sourceStatuses) { this.sourceStatuses = sourceStatuses; }
    public List<BusinessSummaryDto> getOfflineCompetitors() { return offlineCompetitors; }
    public void setOfflineCompetitors(List<BusinessSummaryDto> offlineCompetitors) { this.offlineCompetitors = offlineCompetitors; }
    public List<UnifiedResearchResultDto> getOnlineCompetitors() { return onlineCompetitors; }
    public void setOnlineCompetitors(List<UnifiedResearchResultDto> onlineCompetitors) { this.onlineCompetitors = onlineCompetitors; }
    public List<UnifiedResearchResultDto> getMarketNews() { return marketNews; }
    public void setMarketNews(List<UnifiedResearchResultDto> marketNews) { this.marketNews = marketNews; }
    public String getCoverageNote() { return coverageNote; }
    public void setCoverageNote(String coverageNote) { this.coverageNote = coverageNote; }
    public LocalDateTime getRetrievedAt() { return retrievedAt; }
    public void setRetrievedAt(LocalDateTime retrievedAt) { this.retrievedAt = retrievedAt; }
}
