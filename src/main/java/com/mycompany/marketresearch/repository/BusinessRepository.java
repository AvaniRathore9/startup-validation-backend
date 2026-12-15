package com.mycompany.marketresearch.repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import com.mycompany.marketresearch.entity.Business;

public interface BusinessRepository extends JpaRepository<Business, Long> {

    @Query("""
        SELECT b FROM Business b
        WHERE b.latitude BETWEEN :minLat AND :maxLat
          AND b.longitude BETWEEN :minLon AND :maxLon
          AND (:categoryCode IS NULL OR b.category.code = :categoryCode)
        """)
    List<Business> findInBoundingBox(
            @Param("minLat") double minLat,
            @Param("maxLat") double maxLat,
            @Param("minLon") double minLon,
            @Param("maxLon") double maxLon,
            @Param("categoryCode") String categoryCode);
}
