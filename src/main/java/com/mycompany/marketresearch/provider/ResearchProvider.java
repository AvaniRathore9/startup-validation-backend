package com.mycompany.marketresearch.provider;

import com.mycompany.marketresearch.dto.MarketResearchSearchRequest;

public interface ResearchProvider {

    ProviderType getType();

    ProviderSearchResult search(MarketResearchSearchRequest request);
}
