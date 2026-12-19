package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.PaymentMethod;
import com.parking.model.DomainEnums.PaymentStatus;
import com.parking.model.Payment;
import com.parking.model.VehicleType;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC Data Access Object for parking payments and receipts.
 */
public class PaymentDAO {

    private static final String BASE_SELECT =
            "SELECT p.payment_id, p.record_id, p.receipt_number, p.amount, p.payment_method, p.payment_status, "
            + "p.payment_time, p.transaction_ref, "
            + "v.vehicle_number, v.vehicle_type, s.slot_number, pr.entry_time, pr.exit_time, pr.parking_duration "
            + "FROM payments p "
            + "JOIN parking_records pr ON p.record_id = pr.record_id "
            + "JOIN vehicles v ON pr.vehicle_id = v.vehicle_id "
            + "JOIN parking_slots s ON pr.slot_id = s.slot_id ";

    public Payment insertPayment(Connection conn, Payment payment) throws SQLException {
        String sql = "INSERT INTO payments (record_id, receipt_number, amount, payment_method, payment_status, payment_time, transaction_ref) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, payment.getRecordId());
            ps.setString(2, payment.getReceiptNumber());
            ps.setBigDecimal(3, payment.getAmount());
            ps.setString(4, payment.getPaymentMethod().name());
            ps.setString(5, payment.getPaymentStatus().name());
            ps.setTimestamp(6, Timestamp.valueOf(payment.getPaymentTime()));
            ps.setString(7, payment.getTransactionRef());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    payment.setPaymentId(keys.getLong(1));
                }
            }
        }
        return payment;
    }

    public boolean hasSuccessfulPayment(Connection conn, long recordId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM payments WHERE record_id = ? AND payment_status = 'SUCCESS'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, recordId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public Optional<Payment> findByReceiptNumber(String receiptNumber) throws SQLException {
        String sql = BASE_SELECT + "WHERE p.receipt_number = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, receiptNumber.trim());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public List<Payment> listRecentPayments(int limit) throws SQLException {
        String sql = BASE_SELECT + "ORDER BY p.payment_time DESC LIMIT ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                List<Payment> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
                return list;
            }
        }
    }

    private Payment mapRow(ResultSet rs) throws SQLException {
        Payment p = new Payment();
        p.setPaymentId(rs.getLong("payment_id"));
        p.setRecordId(rs.getLong("record_id"));
        p.setReceiptNumber(rs.getString("receipt_number"));
        p.setAmount(rs.getBigDecimal("amount"));
        p.setPaymentMethod(PaymentMethod.valueOf(rs.getString("payment_method")));
        p.setPaymentStatus(PaymentStatus.valueOf(rs.getString("payment_status")));
        Timestamp pt = rs.getTimestamp("payment_time");
        if (pt != null) {
            p.setPaymentTime(pt.toLocalDateTime());
        }
        p.setTransactionRef(rs.getString("transaction_ref"));
        p.setVehicleNumber(rs.getString("vehicle_number"));
        p.setVehicleType(VehicleType.fromString(rs.getString("vehicle_type")));
        p.setSlotNumber(rs.getString("slot_number"));
        Timestamp entry = rs.getTimestamp("entry_time");
        if (entry != null) {
            p.setEntryTime(entry.toLocalDateTime());
        }
        Timestamp exit = rs.getTimestamp("exit_time");
        if (exit != null) {
            p.setExitTime(exit.toLocalDateTime());
        }
        p.setParkingDurationMinutes(rs.getLong("parking_duration"));
        return p;
    }
}
