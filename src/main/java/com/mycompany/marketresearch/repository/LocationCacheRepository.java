package com.mycompany.marketresearch.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.marketresearch.entity.LocationCache;

public interface LocationCacheRepository extends JpaRepository<LocationCache, Long> {
    Optional<LocationCache> findByCacheKey(String cacheKey);
}
