package com.mycompany.marketresearch.repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.marketresearch.entity.MarketResearchItem;

public interface MarketResearchItemRepository extends JpaRepository<MarketResearchItem, Long> {
    List<MarketResearchItem> findByQueryIdOrderByIdAsc(Long queryId);
    Optional<MarketResearchItem> findByQueryIdAndProviderAndUrlHash(Long queryId, String provider, String urlHash);
}
