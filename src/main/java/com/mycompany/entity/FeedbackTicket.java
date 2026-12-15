package com.mycompany.entity;

import java.time.LocalDateTime;

import com.fasterxml.jackson.annotation.JsonIgnore;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(
    name = "feedback_tickets",
    indexes = {
        @Index(name = "uk_feedback_ticket_id", columnList = "ticket_id", unique = true),
        @Index(name = "idx_feedback_user", columnList = "user_id"),
        @Index(name = "idx_feedback_status", columnList = "status")
    }
)
public class FeedbackTicket {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "ticket_id", nullable = false, length = 30, unique = true)
    private String ticketId;

    @JsonIgnore
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(nullable = false, length = 160)
    private String userEmail;

    @Column(length = 160)
    private String userName;

    @Column(nullable = false, length = 80)
    private String feedbackType;

    @Column(nullable = false, length = 250)
    private String subject;

    @Column(nullable = false, length = 4000)
    private String description;

    @Column(length = 120)
    private String relatedModule;

    @Column(length = 40)
    private String priority = "Medium";

    @Column(nullable = false, length = 40)
    private String status = "Submitted";

    @Column(length = 1000)
    private String latestAdminUpdate;

    @Column(length = 160)
    private String assignedAdmin;

    @Column(length = 2000)
    private String internalNotes;

    @Column(length = 255)
    private String attachmentName;

    @Column(columnDefinition = "LONGTEXT")
    private String attachmentData;

    private boolean supportEmailSent = false;

    @Column(length = 500)
    private String supportEmailError;

    private boolean userAckEmailSent = false;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    private LocalDateTime resolvedAt;

    public Long getId() { return id; }
    public String getTicketId() { return ticketId; }
    public void setTicketId(String ticketId) { this.ticketId = ticketId; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getUserEmail() { return userEmail; }
    public void setUserEmail(String userEmail) { this.userEmail = userEmail; }
    public String getUserName() { return userName; }
    public void setUserName(String userName) { this.userName = userName; }
    public String getFeedbackType() { return feedbackType; }
    public void setFeedbackType(String feedbackType) { this.feedbackType = feedbackType; }
    public String getSubject() { return subject; }
    public void setSubject(String subject) { this.subject = subject; }
    public String getDescription() { return description; }
    public void setDescription(String description) { this.description = description; }
    public String getRelatedModule() { return relatedModule; }
    public void setRelatedModule(String relatedModule) { this.relatedModule = relatedModule; }
    public String getPriority() { return priority; }
    public void setPriority(String priority) { this.priority = priority; }
    public String getStatus() { return status; }
    public void setStatus(String status) { this.status = status; }
    public String getLatestAdminUpdate() { return latestAdminUpdate; }
    public void setLatestAdminUpdate(String latestAdminUpdate) { this.latestAdminUpdate = latestAdminUpdate; }
    public String getAssignedAdmin() { return assignedAdmin; }
    public void setAssignedAdmin(String assignedAdmin) { this.assignedAdmin = assignedAdmin; }
    public String getInternalNotes() { return internalNotes; }
    public void setInternalNotes(String internalNotes) { this.internalNotes = internalNotes; }
    public String getAttachmentName() { return attachmentName; }
    public void setAttachmentName(String attachmentName) { this.attachmentName = attachmentName; }
    public String getAttachmentData() { return attachmentData; }
    public void setAttachmentData(String attachmentData) { this.attachmentData = attachmentData; }
    public boolean isSupportEmailSent() { return supportEmailSent; }
    public void setSupportEmailSent(boolean supportEmailSent) { this.supportEmailSent = supportEmailSent; }
    public String getSupportEmailError() { return supportEmailError; }
    public void setSupportEmailError(String supportEmailError) { this.supportEmailError = supportEmailError; }
    public boolean isUserAckEmailSent() { return userAckEmailSent; }
    public void setUserAckEmailSent(boolean userAckEmailSent) { this.userAckEmailSent = userAckEmailSent; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public void setUpdatedAt(LocalDateTime updatedAt) { this.updatedAt = updatedAt; }
    public LocalDateTime getResolvedAt() { return resolvedAt; }
    public void setResolvedAt(LocalDateTime resolvedAt) { this.resolvedAt = resolvedAt; }
}
