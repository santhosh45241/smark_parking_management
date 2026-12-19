package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.MessageLog;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;

/**
 * JDBC Data Access Object for mobile QR & greeting message dispatch logs.
 */
public class MessageLogDAO {

    public MessageLog insert(MessageLog log) throws SQLException {
        String sql = "INSERT INTO message_logs (vehicle_number, mobile_number, ticket_id, greeting_message, "
                + "qr_link, delivery_channel, delivery_status) VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, log.getVehicleNumber());
            ps.setString(2, log.getMobileNumber());
            ps.setString(3, log.getTicketId());
            ps.setString(4, log.getGreetingMessage());
            ps.setString(5, log.getQrLink());
            ps.setString(6, log.getDeliveryChannel());
            ps.setString(7, log.getDeliveryStatus());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    log.setLogId(keys.getLong(1));
                }
            }
        }
        return log;
    }

    public List<MessageLog> listRecent(int limit) throws SQLException {
        String sql = "SELECT log_id, vehicle_number, mobile_number, ticket_id, greeting_message, "
                + "qr_link, delivery_channel, delivery_status, sent_at "
                + "FROM message_logs ORDER BY sent_at DESC LIMIT ?";
        List<MessageLog> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    MessageLog log = new MessageLog();
                    log.setLogId(rs.getLong("log_id"));
                    log.setVehicleNumber(rs.getString("vehicle_number"));
                    log.setMobileNumber(rs.getString("mobile_number"));
                    log.setTicketId(rs.getString("ticket_id"));
                    log.setGreetingMessage(rs.getString("greeting_message"));
                    log.setQrLink(rs.getString("qr_link"));
                    log.setDeliveryChannel(rs.getString("delivery_channel"));
                    log.setDeliveryStatus(rs.getString("delivery_status"));
                    Timestamp ts = rs.getTimestamp("sent_at");
                    if (ts != null) {
                        log.setSentAt(ts.toLocalDateTime());
                    }
                    list.add(log);
                }
            }
        }
        return list;
    }
}
