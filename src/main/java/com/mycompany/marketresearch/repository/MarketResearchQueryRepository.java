package com.mycompany.marketresearch.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.marketresearch.entity.MarketResearchQuery;

public interface MarketResearchQueryRepository extends JpaRepository<MarketResearchQuery, Long> {
    Optional<MarketResearchQuery> findByQueryHash(String queryHash);
}
