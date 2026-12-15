package com.mycompany.Repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.entity.AnalysisJob;

public interface AnalysisJobRepository extends JpaRepository<AnalysisJob, Long> {

    List<AnalysisJob> findTop20ByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<AnalysisJob> findByIdAndUserId(Long id, Long userId);
}
