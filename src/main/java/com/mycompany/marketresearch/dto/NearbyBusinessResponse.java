package com.mycompany.marketresearch.dto;

import java.util.List;

public class NearbyBusinessResponse {

    private LocationResponse location;
    private String categoryFilter;
    private int page;
    private int size;
    private int totalResults;
    private int totalPages;
    private boolean cached;
    private String attribution;
    private String dataCoverageNote;
    private List<BusinessSummaryDto> businesses;

    public LocationResponse getLocation() { return location; }
    public void setLocation(LocationResponse location) { this.location = location; }
    public String getCategoryFilter() { return categoryFilter; }
    public void setCategoryFilter(String categoryFilter) { this.categoryFilter = categoryFilter; }
    public int getPage() { return page; }
    public void setPage(int page) { this.page = page; }
    public int getSize() { return size; }
    public void setSize(int size) { this.size = size; }
    public int getTotalResults() { return totalResults; }
    public void setTotalResults(int totalResults) { this.totalResults = totalResults; }
    public int getTotalPages() { return totalPages; }
    public void setTotalPages(int totalPages) { this.totalPages = totalPages; }
    public boolean isCached() { return cached; }
    public void setCached(boolean cached) { this.cached = cached; }
    public String getAttribution() { return attribution; }
    public void setAttribution(String attribution) { this.attribution = attribution; }
    public String getDataCoverageNote() { return dataCoverageNote; }
    public void setDataCoverageNote(String dataCoverageNote) { this.dataCoverageNote = dataCoverageNote; }
    public List<BusinessSummaryDto> getBusinesses() { return businesses; }
    public void setBusinesses(List<BusinessSummaryDto> businesses) { this.businesses = businesses; }
}
