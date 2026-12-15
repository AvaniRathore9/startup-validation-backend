package com.mycompany.Repository;

import java.util.List;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.entity.FeedbackMessage;

public interface FeedbackMessageRepository extends JpaRepository<FeedbackMessage, Long> {
    List<FeedbackMessage> findByTicketIdOrderByCreatedAtAsc(Long ticketPk);
}
