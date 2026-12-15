package com.mycompany.Repository;

import java.util.List;
import java.util.Optional;

import org.springframework.data.jpa.repository.JpaRepository;

import com.mycompany.entity.FeedbackTicket;

public interface FeedbackTicketRepository extends JpaRepository<FeedbackTicket, Long> {

    List<FeedbackTicket> findByUserIdOrderByUpdatedAtDesc(Long userId);

    Optional<FeedbackTicket> findByTicketId(String ticketId);

    Optional<FeedbackTicket> findByTicketIdAndUserId(String ticketId, Long userId);

    List<FeedbackTicket> findAllByOrderByUpdatedAtDesc();
}
