package com.mycompany.marketresearch.dto;

import java.util.List;

public class LiveCompetitorSearchRequest {

    private Long ideaId;
    private String ideaName;
    private String category;
    private String description;
    private List<String> keywords;
    private Double latitude;
    private Double longitude;
    private String pinCode;
    private String locality;
    private String city;
    private String state;
    private String country;
    private Integer radiusKm;
    private Boolean includeAllNearbyIfEmpty;
    private Boolean forceRefresh;

    public Long getIdeaId() { return ideaId; }
    public void setIdeaId(Long ideaId) { this.ideaId = ideaId; }
    public String getIdeaName() { return ideaName; }
    public void setIdeaName(String ideaName) { this.ideaName = ideaName; }
    public String getCategory() { return category; }
    public void setCategory(String category) { this.category = category; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public List<String> getKeywords() { return keywords; }
    public void setKeywords(List<String> keywords) { this.keywords = keywords; }
    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }
    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }
    public String getPinCode() { return pinCode; }
    public void setPinCode(String pinCode) { this.pinCode = pinCode; }
    public String getLocality() { return locality; }
    public void setLocality(String locality) { this.locality = locality; }
    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }
    public String getState() { return state; }
    public void setState(String state) { this.state = state; }
    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }
    public Integer getRadiusKm() { return radiusKm; }
    public void setRadiusKm(Integer radiusKm) { this.radiusKm = radiusKm; }
    public Boolean getIncludeAllNearbyIfEmpty() { return includeAllNearbyIfEmpty; }
    public void setIncludeAllNearbyIfEmpty(Boolean includeAllNearbyIfEmpty) { this.includeAllNearbyIfEmpty = includeAllNearbyIfEmpty; }
    public Boolean getForceRefresh() { return forceRefresh; }
    public void setForceRefresh(Boolean forceRefresh) { this.forceRefresh = forceRefresh; }
}
