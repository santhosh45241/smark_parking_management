package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.DashboardStats;
import com.parking.model.DomainEnums.PaymentMethod;
import com.parking.model.DomainEnums.PaymentStatus;
import com.parking.model.DomainEnums.RecordStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.ParkingRate;
import com.parking.model.ParkingRecord;
import com.parking.model.VehicleType;
import com.parking.util.ValidationUtil;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * JDBC Data Access Object for parking records, tariff rates, dashboard metrics, and analytics queries.
 */
public class TransactionDAO {

    private static final String BASE_RECORD_SELECT =
            "SELECT pr.record_id, pr.vehicle_id, pr.slot_id, pr.ticket_id, pr.entry_time, pr.exit_time, "
            + "pr.parking_duration, pr.rate_block_minutes, pr.applied_first_rate, pr.applied_additional_rate, "
            + "pr.parking_fee, pr.record_status, pr.lost_ticket, pr.lost_ticket_fee, pr.replacement_ticket_id, "
            + "v.vehicle_number, v.vehicle_type, v.owner_name, v.contact_number, "
            + "s.slot_number, s.slot_type, "
            + "p.receipt_number, p.payment_method, p.payment_status "
            + "FROM parking_records pr "
            + "JOIN vehicles v ON pr.vehicle_id = v.vehicle_id "
            + "JOIN parking_slots s ON pr.slot_id = s.slot_id "
            + "LEFT JOIN payments p ON p.record_id = pr.record_id AND p.payment_status = 'SUCCESS' ";

    public ParkingRecord createActiveRecord(Connection conn, long vehicleId, long slotId,
                                            String ticketId, LocalDateTime entryTime) throws SQLException {
        return createActiveRecord(conn, vehicleId, slotId, ticketId, entryTime, 60, null, null);
    }

    public ParkingRecord createActiveRecord(Connection conn, long vehicleId, long slotId,
                                            String ticketId, LocalDateTime entryTime,
                                            int rateBlockMinutes, BigDecimal appliedFirstRate,
                                            BigDecimal appliedAdditionalRate) throws SQLException {
        String sql = "INSERT INTO parking_records (vehicle_id, slot_id, ticket_id, entry_time, "
                + "rate_block_minutes, applied_first_rate, applied_additional_rate, record_status) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 'ACTIVE')";
        ParkingRecord record = new ParkingRecord();
        record.setVehicleId(vehicleId);
        record.setSlotId(slotId);
        record.setTicketId(ticketId);
        record.setEntryTime(entryTime);
        record.setRateBlockMinutes(rateBlockMinutes > 0 ? rateBlockMinutes : 60);
        record.setAppliedFirstRate(appliedFirstRate);
        record.setAppliedAdditionalRate(appliedAdditionalRate);
        record.setRecordStatus(RecordStatus.ACTIVE);

        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, vehicleId);
            ps.setLong(2, slotId);
            ps.setString(3, ticketId);
            ps.setTimestamp(4, Timestamp.valueOf(entryTime));
            ps.setInt(5, record.getRateBlockMinutes());
            ps.setBigDecimal(6, appliedFirstRate);
            ps.setBigDecimal(7, appliedAdditionalRate);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    record.setRecordId(keys.getLong(1));
                }
            }
        }
        return record;
    }

    public boolean hasActiveRecordForVehicle(Connection conn, long vehicleId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM parking_records WHERE vehicle_id = ? AND record_status = 'ACTIVE'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, vehicleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public Optional<ParkingRecord> findActiveByVehicleNumber(String vehicleNumber) throws SQLException {
        String sql = BASE_RECORD_SELECT + "WHERE v.vehicle_number = ? AND pr.record_status = 'ACTIVE'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ValidationUtil.normalizeVehicleNumber(vehicleNumber));
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRecord(rs)) : Optional.empty();
            }
        }
    }

    public Optional<ParkingRecord> findByTicketId(String ticketId) throws SQLException {
        String sql = BASE_RECORD_SELECT + "WHERE pr.ticket_id = ? OR pr.replacement_ticket_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            String normalized = ticketId == null ? "" : ticketId.trim();
            ps.setString(1, normalized);
            ps.setString(2, normalized);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRecord(rs)) : Optional.empty();
            }
        }
    }

    public Optional<ParkingRecord> findById(Connection conn, long recordId) throws SQLException {
        String sql = BASE_RECORD_SELECT + "WHERE pr.record_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, recordId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRecord(rs)) : Optional.empty();
            }
        }
    }

    public Optional<ParkingRecord> findById(long recordId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return findById(conn, recordId);
        }
    }

    public void markRecordCompleted(Connection conn, long recordId, LocalDateTime exitTime,
                                    long durationMinutes, BigDecimal totalFee) throws SQLException {
        String sql = "UPDATE parking_records SET exit_time = ?, parking_duration = ?, parking_fee = ?, "
                + "record_status = 'COMPLETED' WHERE record_id = ? AND record_status = 'ACTIVE'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(exitTime));
            ps.setLong(2, durationMinutes);
            ps.setBigDecimal(3, totalFee);
            ps.setLong(4, recordId);
            int updated = ps.executeUpdate();
            if (updated == 0) {
                throw new SQLException("Parking record is no longer active or already completed.");
            }
        }
    }

    public void recordLostTicketReplacement(Connection conn, long recordId, String replacementTicketId,
                                            BigDecimal lostTicketFee) throws SQLException {
        String sql = "UPDATE parking_records SET lost_ticket = 1, lost_ticket_fee = ?, replacement_ticket_id = ? "
                + "WHERE record_id = ? AND record_status = 'ACTIVE'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, lostTicketFee);
            ps.setString(2, replacementTicketId);
            ps.setLong(3, recordId);
            ps.executeUpdate();
        }
    }

    public List<ParkingRecord> listActiveRecords() throws SQLException {
        String sql = BASE_RECORD_SELECT + "WHERE pr.record_status = 'ACTIVE' ORDER BY pr.entry_time DESC";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            List<ParkingRecord> list = new ArrayList<>();
            while (rs.next()) {
                list.add(mapRecord(rs));
            }
            return list;
        }
    }

    public List<ParkingRecord> listRecentEntries(int limit) throws SQLException {
        String sql = BASE_RECORD_SELECT + "ORDER BY pr.entry_time DESC LIMIT ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                List<ParkingRecord> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRecord(rs));
                }
                return list;
            }
        }
    }

    public List<ParkingRecord> listRecentExits(int limit) throws SQLException {
        String sql = BASE_RECORD_SELECT + "WHERE pr.exit_time IS NOT NULL ORDER BY pr.exit_time DESC LIMIT ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                List<ParkingRecord> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRecord(rs));
                }
                return list;
            }
        }
    }

    public List<ParkingRecord> searchHistory(String searchText, LocalDate fromDate, LocalDate toDate,
                                             VehicleType vehicleType, PaymentStatus paymentStatus) throws SQLException {
        StringBuilder sql = new StringBuilder(
                "SELECT pr.record_id, pr.vehicle_id, pr.slot_id, pr.ticket_id, pr.entry_time, pr.exit_time, "
                + "pr.parking_duration, pr.rate_block_minutes, pr.applied_first_rate, pr.applied_additional_rate, "
                + "pr.parking_fee, pr.record_status, pr.lost_ticket, pr.lost_ticket_fee, pr.replacement_ticket_id, "
                + "v.vehicle_number, v.vehicle_type, v.owner_name, v.contact_number, "
                + "s.slot_number, s.slot_type, "
                + "p.receipt_number, p.payment_method, p.payment_status "
                + "FROM parking_records pr "
                + "JOIN vehicles v ON pr.vehicle_id = v.vehicle_id "
                + "JOIN parking_slots s ON pr.slot_id = s.slot_id "
                + "LEFT JOIN payments p ON p.payment_id = ("
                + "   SELECT p2.payment_id FROM payments p2 WHERE p2.record_id = pr.record_id "
                + "   ORDER BY (p2.payment_status = 'SUCCESS') DESC, p2.payment_time DESC LIMIT 1"
                + ") WHERE 1=1 ");

        List<Object> params = new ArrayList<>();
        if (searchText != null && !searchText.isBlank()) {
            String like = "%" + searchText.trim() + "%";
            sql.append("AND (v.vehicle_number LIKE ? OR p.receipt_number LIKE ? OR pr.ticket_id LIKE ?) ");
            params.add(like);
            params.add(like);
            params.add(like);
        }
        if (fromDate != null) {
            sql.append("AND DATE(pr.entry_time) >= ? ");
            params.add(java.sql.Date.valueOf(fromDate));
        }
        if (toDate != null) {
            sql.append("AND DATE(pr.entry_time) <= ? ");
            params.add(java.sql.Date.valueOf(toDate));
        }
        if (vehicleType != null) {
            sql.append("AND v.vehicle_type = ? ");
            params.add(vehicleType.getDbValue());
        }
        if (paymentStatus != null) {
            sql.append("AND p.payment_status = ? ");
            params.add(paymentStatus.name());
        }
        sql.append("ORDER BY pr.entry_time DESC LIMIT 500");

        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            for (int i = 0; i < params.size(); i++) {
                ps.setObject(i + 1, params.get(i));
            }
            try (ResultSet rs = ps.executeQuery()) {
                List<ParkingRecord> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRecord(rs));
                }
                return list;
            }
        }
    }

    public List<ParkingRate> getAllRates() throws SQLException {
        String sql = "SELECT rate_id, vehicle_type, block_minutes, first_hour_rate, additional_hour_rate FROM parking_rates ORDER BY rate_id";
        List<ParkingRate> rates = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ParkingRate r = new ParkingRate();
                r.setRateId(rs.getLong("rate_id"));
                r.setVehicleType(VehicleType.fromString(rs.getString("vehicle_type")));
                r.setBlockMinutes(rs.getInt("block_minutes"));
                r.setFirstHourRate(rs.getBigDecimal("first_hour_rate"));
                r.setAdditionalHourRate(rs.getBigDecimal("additional_hour_rate"));
                rates.add(r);
            }
        }
        return rates;
    }

    public Optional<ParkingRate> getRateForType(VehicleType type) throws SQLException {
        String sql = "SELECT rate_id, vehicle_type, block_minutes, first_hour_rate, additional_hour_rate FROM parking_rates WHERE vehicle_type = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, type.getDbValue());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ParkingRate r = new ParkingRate();
                    r.setRateId(rs.getLong("rate_id"));
                    r.setVehicleType(VehicleType.fromString(rs.getString("vehicle_type")));
                    r.setBlockMinutes(rs.getInt("block_minutes"));
                    r.setFirstHourRate(rs.getBigDecimal("first_hour_rate"));
                    r.setAdditionalHourRate(rs.getBigDecimal("additional_hour_rate"));
                    return Optional.of(r);
                }
                return Optional.empty();
            }
        }
    }

    public void updateRate(VehicleType type, BigDecimal firstHourRate, BigDecimal additionalHourRate) throws SQLException {
        updateRate(type, 60, firstHourRate, additionalHourRate);
    }

    public void updateRate(VehicleType type, int blockMinutes, BigDecimal firstHourRate, BigDecimal additionalHourRate) throws SQLException {
        String sql = "UPDATE parking_rates SET block_minutes = ?, first_hour_rate = ?, additional_hour_rate = ? WHERE vehicle_type = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, blockMinutes > 0 ? blockMinutes : 60);
            ps.setBigDecimal(2, firstHourRate);
            ps.setBigDecimal(3, additionalHourRate);
            ps.setString(4, type.getDbValue());
            ps.executeUpdate();
        }
    }

    public DashboardStats getDashboardStats() throws SQLException {
        DashboardStats stats = new DashboardStats();
        try (Connection conn = DatabaseConnection.getConnection()) {
            String slotSql = "SELECT COUNT(*) AS total, "
                    + "SUM(slot_status = 'AVAILABLE') AS available_cnt, "
                    + "SUM(slot_status = 'OCCUPIED') AS occupied_cnt, "
                    + "SUM(slot_status = 'RESERVED') AS reserved_cnt, "
                    + "SUM(slot_status = 'DISABLED') AS disabled_cnt "
                    + "FROM parking_slots";
            try (PreparedStatement ps = conn.prepareStatement(slotSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    stats.setTotalSlots(rs.getInt("total"));
                    stats.setAvailableSlots(rs.getInt("available_cnt"));
                    stats.setOccupiedSlots(rs.getInt("occupied_cnt"));
                    stats.setReservedSlots(rs.getInt("reserved_cnt"));
                    stats.setDisabledSlots(rs.getInt("disabled_cnt"));
                }
            }

            String recSql = "SELECT "
                    + "(SELECT COUNT(*) FROM parking_records WHERE record_status = 'ACTIVE') AS active_cnt, "
                    + "(SELECT COUNT(*) FROM parking_records WHERE DATE(entry_time) = CURDATE()) AS today_entries, "
                    + "(SELECT COUNT(*) FROM parking_records WHERE exit_time IS NOT NULL AND DATE(exit_time) = CURDATE()) AS today_exits";
            try (PreparedStatement ps = conn.prepareStatement(recSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    stats.setTotalVehiclesParked(rs.getInt("active_cnt"));
                    stats.setTodayEntries(rs.getInt("today_entries"));
                    stats.setTodayExits(rs.getInt("today_exits"));
                }
            }

            String revSql = "SELECT "
                    + "COALESCE(SUM(CASE WHEN DATE(payment_time) = CURDATE() THEN amount ELSE 0 END), 0) AS today_rev, "
                    + "COALESCE(SUM(CASE WHEN YEAR(payment_time) = YEAR(CURDATE()) AND MONTH(payment_time) = MONTH(CURDATE()) THEN amount ELSE 0 END), 0) AS month_rev "
                    + "FROM payments WHERE payment_status = 'SUCCESS'";
            try (PreparedStatement ps = conn.prepareStatement(revSql);
                 ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    stats.setTodayRevenue(rs.getBigDecimal("today_rev"));
                    stats.setMonthlyRevenue(rs.getBigDecimal("month_rev"));
                }
            }

            int activeCapacity = stats.getTotalSlots() - stats.getDisabledSlots();
            if (activeCapacity > 0) {
                stats.setOccupancyPercentage((stats.getOccupiedSlots() * 100.0) / activeCapacity);
            }
        }
        return stats;
    }

    public Map<String, BigDecimal> getDailyRevenueLastNDays(int days) throws SQLException {
        String sql = "SELECT DATE(payment_time) AS pay_date, COALESCE(SUM(amount), 0) AS total "
                + "FROM payments WHERE payment_status = 'SUCCESS' AND payment_time >= DATE_SUB(CURDATE(), INTERVAL ? DAY) "
                + "GROUP BY DATE(payment_time) ORDER BY pay_date ASC";
        Map<String, BigDecimal> map = new LinkedHashMap<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, days);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getDate("pay_date").toLocalDate().toString(), rs.getBigDecimal("total"));
                }
            }
        }
        return map;
    }

    public Map<String, BigDecimal> getRevenuePeriodSummary() throws SQLException {
        String sql = "SELECT "
                + "COALESCE(SUM(CASE WHEN DATE(payment_time) = CURDATE() THEN amount ELSE 0 END), 0) AS daily_rev, "
                + "COALESCE(SUM(CASE WHEN YEARWEEK(payment_time, 1) = YEARWEEK(CURDATE(), 1) THEN amount ELSE 0 END), 0) AS weekly_rev, "
                + "COALESCE(SUM(CASE WHEN YEAR(payment_time) = YEAR(CURDATE()) AND MONTH(payment_time) = MONTH(CURDATE()) THEN amount ELSE 0 END), 0) AS monthly_rev, "
                + "COALESCE(SUM(CASE WHEN YEAR(payment_time) = YEAR(CURDATE()) THEN amount ELSE 0 END), 0) AS yearly_rev "
                + "FROM payments WHERE payment_status = 'SUCCESS'";
        Map<String, BigDecimal> summary = new LinkedHashMap<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                summary.put("Daily", rs.getBigDecimal("daily_rev"));
                summary.put("Weekly", rs.getBigDecimal("weekly_rev"));
                summary.put("Monthly", rs.getBigDecimal("monthly_rev"));
                summary.put("Yearly", rs.getBigDecimal("yearly_rev"));
            }
        }
        return summary;
    }

    public Map<VehicleType, Integer> getVehicleCategoryCounts() throws SQLException {
        String sql = "SELECT v.vehicle_type, COUNT(*) AS cnt "
                + "FROM parking_records pr JOIN vehicles v ON pr.vehicle_id = v.vehicle_id "
                + "GROUP BY v.vehicle_type";
        Map<VehicleType, Integer> counts = new LinkedHashMap<>();
        for (VehicleType t : VehicleType.values()) {
            counts.put(t, 0);
        }
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                counts.put(VehicleType.fromString(rs.getString("vehicle_type")), rs.getInt("cnt"));
            }
        }
        return counts;
    }

    public Map<String, Integer> getPeakHoursDistribution() throws SQLException {
        String sql = "SELECT HOUR(entry_time) AS hr, COUNT(*) AS cnt FROM parking_records GROUP BY HOUR(entry_time) ORDER BY hr";
        Map<String, Integer> map = new LinkedHashMap<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                int hr = rs.getInt("hr");
                map.put(String.format("%02d:00", hr), rs.getInt("cnt"));
            }
        }
        return map;
    }

    public Map<String, Integer> getMostUsedSlots(int limit) throws SQLException {
        String sql = "SELECT s.slot_number, COUNT(*) AS cnt "
                + "FROM parking_records pr JOIN parking_slots s ON pr.slot_id = s.slot_id "
                + "GROUP BY s.slot_id, s.slot_number ORDER BY cnt DESC LIMIT ?";
        Map<String, Integer> map = new LinkedHashMap<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    map.put(rs.getString("slot_number"), rs.getInt("cnt"));
                }
            }
        }
        return map;
    }

    public double getAverageParkingDurationMinutes() throws SQLException {
        String sql = "SELECT COALESCE(AVG(parking_duration), 0) AS avg_dur FROM parking_records WHERE record_status = 'COMPLETED'";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            return rs.next() ? rs.getDouble("avg_dur") : 0.0;
        }
    }

    private ParkingRecord mapRecord(ResultSet rs) throws SQLException {
        ParkingRecord r = new ParkingRecord();
        r.setRecordId(rs.getLong("record_id"));
        r.setVehicleId(rs.getLong("vehicle_id"));
        r.setSlotId(rs.getLong("slot_id"));
        r.setTicketId(rs.getString("ticket_id"));
        Timestamp entry = rs.getTimestamp("entry_time");
        if (entry != null) {
            r.setEntryTime(entry.toLocalDateTime());
        }
        Timestamp exit = rs.getTimestamp("exit_time");
        if (exit != null) {
            r.setExitTime(exit.toLocalDateTime());
        }
        r.setParkingDurationMinutes(rs.getLong("parking_duration"));
        r.setRateBlockMinutes(rs.getInt("rate_block_minutes"));
        r.setAppliedFirstRate(rs.getBigDecimal("applied_first_rate"));
        r.setAppliedAdditionalRate(rs.getBigDecimal("applied_additional_rate"));
        r.setParkingFee(rs.getBigDecimal("parking_fee"));
        r.setRecordStatus(RecordStatus.valueOf(rs.getString("record_status")));
        r.setLostTicket(rs.getBoolean("lost_ticket"));
        r.setLostTicketFee(rs.getBigDecimal("lost_ticket_fee"));
        r.setReplacementTicketId(rs.getString("replacement_ticket_id"));
        r.setVehicleNumber(rs.getString("vehicle_number"));
        r.setVehicleType(VehicleType.fromString(rs.getString("vehicle_type")));
        r.setOwnerName(rs.getString("owner_name"));
        r.setContactNumber(rs.getString("contact_number"));
        r.setSlotNumber(rs.getString("slot_number"));
        r.setSlotType(SlotType.valueOf(rs.getString("slot_type")));
        r.setReceiptNumber(rs.getString("receipt_number"));
        String method = rs.getString("payment_method");
        if (method != null) {
            r.setPaymentMethod(PaymentMethod.valueOf(method));
        }
        String pStatus = rs.getString("payment_status");
        if (pStatus != null) {
            r.setPaymentStatus(PaymentStatus.valueOf(pStatus));
        }
        return r;
    }
}
