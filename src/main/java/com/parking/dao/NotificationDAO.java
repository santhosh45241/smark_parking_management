package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.NotificationStatus;
import com.parking.model.DomainEnums.NotificationType;
import com.parking.model.NotificationItem;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC Data Access Object for system alerts and notifications with deduplication.
 */
public class NotificationDAO {

    public void createIfNotDuplicate(String message, NotificationType type, String dedupKey, int cooldownMinutes)
            throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            if (dedupKey != null && !dedupKey.isBlank()) {
                String checkSql = "SELECT COUNT(*) FROM notifications "
                        + "WHERE dedup_key = ? AND created_at >= DATE_SUB(NOW(), INTERVAL ? MINUTE)";
                try (PreparedStatement check = conn.prepareStatement(checkSql)) {
                    check.setString(1, dedupKey);
                    check.setInt(2, cooldownMinutes);
                    try (ResultSet rs = check.executeQuery()) {
                        if (rs.next() && rs.getInt(1) > 0) {
                            return;
                        }
                    }
                }
            }

            String insSql = "INSERT INTO notifications (notification_message, notification_type, notification_status, dedup_key) "
                    + "VALUES (?, ?, 'UNREAD', ?)";
            try (PreparedStatement ps = conn.prepareStatement(insSql)) {
                ps.setString(1, message);
                ps.setString(2, type.name());
                ps.setString(3, dedupKey);
                ps.executeUpdate();
            }
        }
    }

    public List<NotificationItem> listRecent(int limit) throws SQLException {
        String sql = "SELECT notification_id, notification_message, notification_type, created_at, notification_status, dedup_key "
                + "FROM notifications ORDER BY created_at DESC LIMIT ?";
        List<NotificationItem> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
            }
        }
        return list;
    }

    public void markAllRead() throws SQLException {
        String sql = "UPDATE notifications SET notification_status = 'READ' WHERE notification_status = 'UNREAD'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.executeUpdate();
        }
    }

    public void markRead(long notificationId) throws SQLException {
        String sql = "UPDATE notifications SET notification_status = 'READ' WHERE notification_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, notificationId);
            ps.executeUpdate();
        }
    }

    private NotificationItem mapRow(ResultSet rs) throws SQLException {
        NotificationItem item = new NotificationItem();
        item.setNotificationId(rs.getLong("notification_id"));
        item.setMessage(rs.getString("notification_message"));
        item.setType(NotificationType.valueOf(rs.getString("notification_type")));
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) {
            item.setCreatedAt(ts.toLocalDateTime());
        }
        item.setStatus(NotificationStatus.valueOf(rs.getString("notification_status")));
        item.setDedupKey(rs.getString("dedup_key"));
        return item;
    }
}
