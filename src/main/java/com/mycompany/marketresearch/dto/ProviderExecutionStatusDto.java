package com.mycompany.marketresearch.dto;

public class ProviderExecutionStatusDto {

    private String provider;
    private String status;
    private int resultCount;
    private String message;

    public ProviderExecutionStatusDto() {}

    public ProviderExecutionStatusDto(String provider, String status, int resultCount, String message) {
        this.provider = provider;
        this.status = status;
        this.resultCount = resultCount;
        this.message = message;
    }

    public String getProvider() { return provider; }
    public void setProvider(String provider) { this.provider = provider; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public int getResultCount() { return resultCount; }
    public void setResultCount(int resultCount) { this.resultCount = resultCount; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
}
