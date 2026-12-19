package com.parking.model;

import com.parking.model.DomainEnums.NotificationStatus;
import com.parking.model.DomainEnums.NotificationType;

import java.time.LocalDateTime;

/**
 * Represents a system alert or notification stored in MySQL.
 */
public class NotificationItem {

    private long notificationId;
    private String message;
    private NotificationType type = NotificationType.INFO;
    private LocalDateTime createdAt;
    private NotificationStatus status = NotificationStatus.UNREAD;
    private String dedupKey;

    public long getNotificationId() {
        return notificationId;
    }

    public void setNotificationId(long notificationId) {
        this.notificationId = notificationId;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }

    public NotificationType getType() {
        return type;
    }

    public void setType(NotificationType type) {
        this.type = type;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public NotificationStatus getStatus() {
        return status;
    }

    public void setStatus(NotificationStatus status) {
        this.status = status;
    }

    public String getDedupKey() {
        return dedupKey;
    }

    public void setDedupKey(String dedupKey) {
        this.dedupKey = dedupKey;
    }
}
