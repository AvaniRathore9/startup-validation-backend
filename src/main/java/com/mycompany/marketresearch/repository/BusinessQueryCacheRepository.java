package com.mycompany.marketresearch.repository;

import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.marketresearch.entity.BusinessQueryCache;

public interface BusinessQueryCacheRepository extends JpaRepository<BusinessQueryCache, Long> {
    Optional<BusinessQueryCache> findByQueryKey(String queryKey);
}
