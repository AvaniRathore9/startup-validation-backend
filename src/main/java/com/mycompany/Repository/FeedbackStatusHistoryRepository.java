package com.mycompany.Repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.entity.FeedbackStatusHistory;

public interface FeedbackStatusHistoryRepository extends JpaRepository<FeedbackStatusHistory, Long> {
    List<FeedbackStatusHistory> findByTicketIdOrderByCreatedAtAsc(Long ticketPk);
}
