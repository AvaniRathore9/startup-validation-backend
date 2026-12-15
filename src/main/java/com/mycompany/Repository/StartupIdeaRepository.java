package com.mycompany.Repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.entity.StartupIdea;

public interface StartupIdeaRepository extends JpaRepository<StartupIdea, Long> {

    List<StartupIdea> findByUserIdOrderByUpdatedAtDesc(Long userId);

    Optional<StartupIdea> findByIdAndUserId(Long id, Long userId);

    long countByUserId(Long userId);
}
