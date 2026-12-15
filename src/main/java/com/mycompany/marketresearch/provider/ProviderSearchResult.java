package com.mycompany.marketresearch.provider;

import java.util.List;

import com.mycompany.marketresearch.dto.ProviderExecutionStatusDto;
import com.mycompany.marketresearch.dto.UnifiedResearchResultDto;

public record ProviderSearchResult(
        ProviderExecutionStatusDto status,
        List<UnifiedResearchResultDto> items) {

    public boolean isSuccess() {
        return "SUCCESS".equals(status.getStatus());
    }
}
