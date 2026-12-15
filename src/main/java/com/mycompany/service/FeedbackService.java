package com.mycompany.service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.mycompany.Repository.FeedbackMessageRepository;
import com.mycompany.Repository.FeedbackStatusHistoryRepository;
import com.mycompany.Repository.FeedbackTicketRepository;
import com.mycompany.entity.FeedbackMessage;
import com.mycompany.entity.FeedbackStatusHistory;
import com.mycompany.entity.FeedbackTicket;
import com.mycompany.entity.User;

@Service
public class FeedbackService {

    private static final Logger log = LoggerFactory.getLogger(FeedbackService.class);
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_ATTACHMENT_CHARS = 2_800_000; // ~2MB binary in Base64 data URL

    public static final Set<String> ALLOWED_STATUSES = Set.of(
            "Submitted",
            "Under Review",
            "In Progress",
            "Waiting for User",
            "Resolved",
            "Closed",
            "Reopened"
    );

    private final FeedbackTicketRepository ticketRepository;
    private final FeedbackMessageRepository messageRepository;
    private final FeedbackStatusHistoryRepository historyRepository;
    private final EmailService emailService;
    private final NotificationService notificationService;
    private final String supportEmail;

    public FeedbackService(FeedbackTicketRepository ticketRepository,
                           FeedbackMessageRepository messageRepository,
                           FeedbackStatusHistoryRepository historyRepository,
                           EmailService emailService,
                           NotificationService notificationService,
                           @Value("${firstcheck.support.email:}") String supportEmail) {
        this.ticketRepository = ticketRepository;
        this.messageRepository = messageRepository;
        this.historyRepository = historyRepository;
        this.emailService = emailService;
        this.notificationService = notificationService;
        this.supportEmail = supportEmail;
    }

    @Transactional
    public FeedbackTicket submitTicket(User user, Map<String, Object> request) {
        if (request == null) {
            throw new IllegalArgumentException("Feedback details are required");
        }
        String feedbackType = str(request.get("feedbackType"));
        String subject = str(request.get("subject"));
        String description = str(request.get("description"));
        String relatedModule = str(request.get("relatedModule"));
        String priority = str(request.get("priority"));
        String attachmentName = str(request.get("attachmentName"));
        String attachmentData = str(request.get("attachmentData"));

        if (feedbackType.isBlank() || subject.isBlank() || description.isBlank()) {
            throw new IllegalArgumentException("Feedback type, subject, and description are required");
        }

        validateAttachment(attachmentName, attachmentData);

        String ticketId = generateUniqueTicketId();
        LocalDateTime now = LocalDateTime.now();

        FeedbackTicket ticket = new FeedbackTicket();
        ticket.setTicketId(ticketId);
        ticket.setUser(user);
        ticket.setUserEmail(user.getEmail());
        ticket.setUserName(user.getFullName() != null && !user.getFullName().isBlank() ? user.getFullName() : user.getEmail());
        ticket.setFeedbackType(feedbackType);
        ticket.setSubject(subject);
        ticket.setDescription(description);
        ticket.setRelatedModule(relatedModule.isBlank() ? "General" : relatedModule);
        ticket.setPriority(priority.isBlank() ? "Medium" : priority);
        ticket.setStatus("Submitted");
        ticket.setAttachmentName(attachmentName.isBlank() ? null : attachmentName);
        ticket.setAttachmentData(attachmentData.isBlank() ? null : attachmentData);
        ticket.setCreatedAt(now);
        ticket.setUpdatedAt(now);

        FeedbackTicket saved = ticketRepository.save(ticket);

        FeedbackStatusHistory history = new FeedbackStatusHistory();
        history.setTicket(saved);
        history.setPreviousStatus(null);
        history.setNewStatus("Submitted");
        history.setNote("Ticket submitted by user");
        history.setChangedByEmail(user.getEmail());
        history.setCreatedAt(now);
        historyRepository.save(history);

        notificationService.notifyUser(
                user,
                "FEEDBACK_ACK",
                "Feedback Received (" + ticketId + ")",
                "We received your " + feedbackType + " ticket: " + subject,
                "FEEDBACK",
                ticketId
        );

        sendSubmissionEmails(saved);
        return ticketRepository.save(saved);
    }

    public List<FeedbackTicket> getMyTickets(Long userId) {
        return ticketRepository.findByUserIdOrderByUpdatedAtDesc(userId);
    }

    public Map<String, Object> getTicketDetailsForUser(String ticketId, Long userId) {
        FeedbackTicket ticket = ticketRepository.findByTicketIdAndUserId(ticketId, userId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));
        return buildTicketDetailMap(ticket, false);
    }

    public Map<String, Object> getTicketDetailsForAdmin(String ticketId) {
        FeedbackTicket ticket = ticketRepository.findByTicketId(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));
        return buildTicketDetailMap(ticket, true);
    }

    @Transactional
    public FeedbackMessage addUserReply(String ticketId, User user, String messageText) {
        if (messageText == null || messageText.isBlank()) {
            throw new IllegalArgumentException("Reply message is required");
        }
        FeedbackTicket ticket = ticketRepository.findByTicketIdAndUserId(ticketId, user.getId())
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));

        FeedbackMessage msg = new FeedbackMessage();
        msg.setTicket(ticket);
        msg.setSenderRole("USER");
        msg.setSenderEmail(user.getEmail());
        msg.setSenderName(user.getFullName() != null ? user.getFullName() : user.getEmail());
        msg.setMessage(messageText.trim());
        msg.setCreatedAt(LocalDateTime.now());
        FeedbackMessage savedMsg = messageRepository.save(msg);

        if ("Waiting for User".equalsIgnoreCase(ticket.getStatus())) {
            recordStatusChange(ticket, "Under Review", "User replied with additional information", user.getEmail());
        } else {
            ticket.setUpdatedAt(LocalDateTime.now());
            ticketRepository.save(ticket);
        }
        return savedMsg;
    }

    @Transactional
    public FeedbackTicket updateTicketByAdmin(String ticketId, User admin, String newStatus,
                                              String customMessage, String internalNotes, String assignedAdmin) {
        FeedbackTicket ticket = ticketRepository.findByTicketId(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));

        if (newStatus != null && !newStatus.isBlank()) {
            String matched = ALLOWED_STATUSES.stream()
                    .filter(s -> s.equalsIgnoreCase(newStatus.trim()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Invalid status: " + newStatus));
            recordStatusChange(ticket, matched, customMessage, admin.getEmail());
        }

        if (customMessage != null && !customMessage.isBlank()) {
            ticket.setLatestAdminUpdate(customMessage.trim());
        }
        if (internalNotes != null) {
            ticket.setInternalNotes(internalNotes.trim());
        }
        if (assignedAdmin != null) {
            ticket.setAssignedAdmin(assignedAdmin.trim());
        }
        ticket.setUpdatedAt(LocalDateTime.now());
        FeedbackTicket saved = ticketRepository.save(ticket);

        String msgBody = (customMessage != null && !customMessage.isBlank())
                ? customMessage.trim()
                : "Your ticket status is now: " + saved.getStatus();

        notificationService.notifyUser(
                saved.getUser(),
                "TICKET_STATUS_UPDATE",
                "Ticket " + saved.getTicketId() + " Updated (" + saved.getStatus() + ")",
                msgBody,
                "FEEDBACK",
                saved.getTicketId()
        );

        sendUserUpdateEmail(saved, "Ticket Status Updated: " + saved.getStatus(), msgBody);
        return saved;
    }

    @Transactional
    public FeedbackMessage addAdminReply(String ticketId, User admin, String replyMessage) {
        if (replyMessage == null || replyMessage.isBlank()) {
            throw new IllegalArgumentException("Reply message is required");
        }
        FeedbackTicket ticket = ticketRepository.findByTicketId(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));

        FeedbackMessage msg = new FeedbackMessage();
        msg.setTicket(ticket);
        msg.setSenderRole("ADMIN");
        msg.setSenderEmail(admin.getEmail());
        msg.setSenderName(admin.getFullName() != null ? admin.getFullName() : "FirstCheck Support");
        msg.setMessage(replyMessage.trim());
        msg.setCreatedAt(LocalDateTime.now());
        FeedbackMessage savedMsg = messageRepository.save(msg);

        ticket.setLatestAdminUpdate(replyMessage.trim());
        ticket.setUpdatedAt(LocalDateTime.now());
        ticketRepository.save(ticket);

        notificationService.notifyUser(
                ticket.getUser(),
                "ADMIN_REPLY",
                "Support Reply on " + ticket.getTicketId(),
                replyMessage.trim(),
                "FEEDBACK",
                ticket.getTicketId()
        );

        sendUserUpdateEmail(ticket, "New Support Reply on Ticket " + ticket.getTicketId(), replyMessage.trim());
        return savedMsg;
    }

    public FeedbackTicket retrySupportEmail(String ticketId) {
        FeedbackTicket ticket = ticketRepository.findByTicketId(ticketId)
                .orElseThrow(() -> new IllegalArgumentException("Ticket not found"));
        sendSubmissionEmails(ticket);
        return ticketRepository.save(ticket);
    }

    private void recordStatusChange(FeedbackTicket ticket, String newStatus, String note, String actorEmail) {
        String prev = ticket.getStatus();
        ticket.setStatus(newStatus);
        if ("Resolved".equalsIgnoreCase(newStatus) || "Closed".equalsIgnoreCase(newStatus)) {
            ticket.setResolvedAt(LocalDateTime.now());
        } else if ("Reopened".equalsIgnoreCase(newStatus)) {
            ticket.setResolvedAt(null);
        }
        ticket.setUpdatedAt(LocalDateTime.now());

        FeedbackStatusHistory history = new FeedbackStatusHistory();
        history.setTicket(ticket);
        history.setPreviousStatus(prev);
        history.setNewStatus(newStatus);
        history.setNote(note != null && !note.isBlank() ? note.trim() : "Status changed to " + newStatus);
        history.setChangedByEmail(actorEmail);
        history.setCreatedAt(LocalDateTime.now());
        historyRepository.save(history);
    }

    private void sendSubmissionEmails(FeedbackTicket ticket) {
        if (supportEmail != null && !supportEmail.isBlank()) {
            try {
                String body = String.format(
                        "New FirstCheck Support Ticket\n\nTicket ID: %s\nUser: %s (%s)\nCategory: %s\nPriority: %s\nModule: %s\nSubject: %s\n\nDescription:\n%s\n\nSubmitted At: %s\n",
                        ticket.getTicketId(), ticket.getUserName(), ticket.getUserEmail(),
                        ticket.getFeedbackType(), ticket.getPriority(), ticket.getRelatedModule(),
                        ticket.getSubject(), ticket.getDescription(), ticket.getCreatedAt());
                emailService.sendCustomEmail(supportEmail.trim(),
                        "[FirstCheck Support] " + ticket.getTicketId() + ": " + ticket.getSubject(), body);
                ticket.setSupportEmailSent(true);
                ticket.setSupportEmailError(null);
            } catch (Exception ex) {
                log.error("Failed to send support notification email for ticket {}: {}", ticket.getTicketId(), ex.getMessage());
                ticket.setSupportEmailSent(false);
                ticket.setSupportEmailError(ex.getMessage() != null && ex.getMessage().length() > 450
                        ? ex.getMessage().substring(0, 450) : ex.getMessage());
            }
        } else {
            ticket.setSupportEmailSent(false);
            ticket.setSupportEmailError("FIRSTCHECK_SUPPORT_EMAIL is not configured");
        }

        try {
            String ackBody = String.format(
                    "Hello %s,\n\nWe have received your FirstCheck feedback/complaint.\n\nTicket ID: %s\nSubject: %s\nStatus: %s\n\nYou can track updates inside your FirstCheck Feedback & Support dashboard.\n\nRegards,\nFirstCheck Support Team",
                    ticket.getUserName(), ticket.getTicketId(), ticket.getSubject(), ticket.getStatus());
            emailService.sendCustomEmail(ticket.getUserEmail(),
                    "FirstCheck Support Acknowledgement - " + ticket.getTicketId(), ackBody);
            ticket.setUserAckEmailSent(true);
        } catch (Exception ex) {
            log.warn("Failed to send acknowledgement email to {} for ticket {}: {}",
                    ticket.getUserEmail(), ticket.getTicketId(), ex.getMessage());
            ticket.setUserAckEmailSent(false);
        }
    }

    private void sendUserUpdateEmail(FeedbackTicket ticket, String subjectSuffix, String messageBody) {
        try {
            String body = String.format(
                    "Hello %s,\n\nThere is an update on your FirstCheck ticket %s (%s).\n\nCurrent Status: %s\nMessage:\n%s\n\nView full ticket history inside your FirstCheck dashboard.\n",
                    ticket.getUserName(), ticket.getTicketId(), ticket.getSubject(), ticket.getStatus(), messageBody);
            emailService.sendCustomEmail(ticket.getUserEmail(),
                    "FirstCheck Update - " + subjectSuffix, body);
        } catch (Exception ex) {
            log.warn("Failed to send ticket update email to {}: {}", ticket.getUserEmail(), ex.getMessage());
        }
    }

    private void validateAttachment(String name, String data) {
        if (data == null || data.isBlank()) return;
        if (data.length() > MAX_ATTACHMENT_CHARS) {
            throw new IllegalArgumentException("Attachment exceeds 2 MB size limit");
        }
        if (!(data.startsWith("data:image/png;base64,")
                || data.startsWith("data:image/jpeg;base64,")
                || data.startsWith("data:image/jpg;base64,")
                || data.startsWith("data:application/pdf;base64,"))) {
            throw new IllegalArgumentException("Only PNG, JPG, or PDF attachments are allowed");
        }
    }

    private Map<String, Object> buildTicketDetailMap(FeedbackTicket ticket, boolean includeInternal) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", ticket.getId());
        map.put("ticketId", ticket.getTicketId());
        map.put("userEmail", ticket.getUserEmail());
        map.put("userName", ticket.getUserName());
        map.put("feedbackType", ticket.getFeedbackType());
        map.put("subject", ticket.getSubject());
        map.put("description", ticket.getDescription());
        map.put("relatedModule", ticket.getRelatedModule());
        map.put("priority", ticket.getPriority());
        map.put("status", ticket.getStatus());
        map.put("latestAdminUpdate", ticket.getLatestAdminUpdate());
        map.put("attachmentName", ticket.getAttachmentName());
        map.put("attachmentData", ticket.getAttachmentData());
        map.put("supportEmailSent", ticket.isSupportEmailSent());
        map.put("userAckEmailSent", ticket.isUserAckEmailSent());
        map.put("createdAt", ticket.getCreatedAt());
        map.put("updatedAt", ticket.getUpdatedAt());
        map.put("resolvedAt", ticket.getResolvedAt());
        if (includeInternal) {
            map.put("assignedAdmin", ticket.getAssignedAdmin());
            map.put("internalNotes", ticket.getInternalNotes());
            map.put("supportEmailError", ticket.getSupportEmailError());
        }
        map.put("messages", messageRepository.findByTicketIdOrderByCreatedAtAsc(ticket.getId()));
        map.put("statusHistory", historyRepository.findByTicketIdOrderByCreatedAtAsc(ticket.getId()));
        return map;
    }

    private String generateUniqueTicketId() {
        for (int i = 0; i < 5; i++) {
            String candidate = "FC-" + (100000 + RANDOM.nextInt(900000));
            if (ticketRepository.findByTicketId(candidate).isEmpty()) {
                return candidate;
            }
        }
        return "FC-" + System.currentTimeMillis();
    }

    private String str(Object o) {
        return o != null ? o.toString().trim() : "";
    }
}
