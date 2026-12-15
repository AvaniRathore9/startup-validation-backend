package com.mycompany.marketresearch.dto;

public class LocationResponse {

    private boolean locationResolved;
    private boolean activeMarketCoverage;
    private String businessListingsStatus;
    private String coverageNote;
    private Double latitude;
    private Double longitude;
    private Integer radiusKm;
    private String displayName;
    private String locality;
    private String city;
    private String district;
    private String state;
    private String pinCode;
    private String country;
    private String countryCode;
    private String resolutionMethod;
    private String sourceName;
    private String attribution;
    private boolean cached;

    public boolean isLocationResolved() { return locationResolved; }
    public void setLocationResolved(boolean locationResolved) { this.locationResolved = locationResolved; }

    public boolean isActiveMarketCoverage() { return activeMarketCoverage; }
    public void setActiveMarketCoverage(boolean activeMarketCoverage) { this.activeMarketCoverage = activeMarketCoverage; }

    public String getBusinessListingsStatus() { return businessListingsStatus; }
    public void setBusinessListingsStatus(String businessListingsStatus) { this.businessListingsStatus = businessListingsStatus; }

    public String getCoverageNote() { return coverageNote; }
    public void setCoverageNote(String coverageNote) { this.coverageNote = coverageNote; }

    public Double getLatitude() { return latitude; }
    public void setLatitude(Double latitude) { this.latitude = latitude; }

    public Double getLongitude() { return longitude; }
    public void setLongitude(Double longitude) { this.longitude = longitude; }

    public Integer getRadiusKm() { return radiusKm; }
    public void setRadiusKm(Integer radiusKm) { this.radiusKm = radiusKm; }

    public String getDisplayName() { return displayName; }
    public void setDisplayName(String displayName) { this.displayName = displayName; }

    public String getLocality() { return locality; }
    public void setLocality(String locality) { this.locality = locality; }

    public String getCity() { return city; }
    public void setCity(String city) { this.city = city; }

    public String getDistrict() { return district; }
    public void setDistrict(String district) { this.district = district; }

    public String getState() { return state; }
    public void setState(String state) { this.state = state; }

    public String getPinCode() { return pinCode; }
    public void setPinCode(String pinCode) { this.pinCode = pinCode; }

    public String getCountry() { return country; }
    public void setCountry(String country) { this.country = country; }

    public String getCountryCode() { return countryCode; }
    public void setCountryCode(String countryCode) { this.countryCode = countryCode; }

    public String getResolutionMethod() { return resolutionMethod; }
    public void setResolutionMethod(String resolutionMethod) { this.resolutionMethod = resolutionMethod; }

    public String getSourceName() { return sourceName; }
    public void setSourceName(String sourceName) { this.sourceName = sourceName; }

    public String getAttribution() { return attribution; }
    public void setAttribution(String attribution) { this.attribution = attribution; }

    public boolean isCached() { return cached; }
    public void setCached(boolean cached) { this.cached = cached; }
}
