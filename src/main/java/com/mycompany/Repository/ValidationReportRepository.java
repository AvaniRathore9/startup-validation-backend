package com.mycompany.Repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.entity.ValidationReport;

public interface ValidationReportRepository extends JpaRepository<ValidationReport, Long> {

    List<ValidationReport> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<ValidationReport> findByIdAndUserId(Long id, Long userId);

    Optional<ValidationReport> findByShareToken(String shareToken);

    long countByUserId(Long userId);
}
