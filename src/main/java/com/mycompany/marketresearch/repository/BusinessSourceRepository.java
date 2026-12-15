package com.mycompany.marketresearch.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.marketresearch.entity.BusinessSource;

public interface BusinessSourceRepository extends JpaRepository<BusinessSource, Long> {
    Optional<BusinessSource> findBySourceNameAndSourceRecordId(String sourceName, String sourceRecordId);
    List<BusinessSource> findBySourceNameAndSourceRecordIdIn(String sourceName, Collection<String> sourceRecordIds);
    List<BusinessSource> findByBusinessId(Long businessId);
    List<BusinessSource> findByBusinessIdIn(Collection<Long> businessIds);
}
