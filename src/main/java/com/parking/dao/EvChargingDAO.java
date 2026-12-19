package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.ChargingStatus;
import com.parking.model.EvChargingSession;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC Data Access Object for Electric Vehicle charging sessions (software-simulated status).
 */
public class EvChargingDAO {

    private static final String BASE_SELECT =
            "SELECT e.session_id, e.vehicle_id, e.slot_id, e.charging_start, e.charging_end, e.charging_status, "
            + "e.energy_kwh, e.charging_fee, v.vehicle_number, v.owner_name, s.slot_number "
            + "FROM ev_charging_sessions e "
            + "JOIN vehicles v ON e.vehicle_id = v.vehicle_id "
            + "JOIN parking_slots s ON e.slot_id = s.slot_id ";

    public EvChargingSession startSession(Connection conn, long vehicleId, long slotId, LocalDateTime startTime)
            throws SQLException {
        String sql = "INSERT INTO ev_charging_sessions (vehicle_id, slot_id, charging_start, charging_status, energy_kwh, charging_fee) "
                + "VALUES (?, ?, ?, 'CHARGING', 0.00, 0.00)";
        EvChargingSession session = new EvChargingSession();
        session.setVehicleId(vehicleId);
        session.setSlotId(slotId);
        session.setChargingStart(startTime);
        session.setChargingStatus(ChargingStatus.CHARGING);

        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, vehicleId);
            ps.setLong(2, slotId);
            ps.setTimestamp(3, Timestamp.valueOf(startTime));
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    session.setSessionId(keys.getLong(1));
                }
            }
        }
        return session;
    }

    public void finishActiveSessionsForVehicle(Connection conn, long vehicleId, LocalDateTime endTime,
                                               BigDecimal energyKwh, BigDecimal chargingFee, ChargingStatus finalStatus)
            throws SQLException {
        String sql = "UPDATE ev_charging_sessions SET charging_end = ?, charging_status = ?, energy_kwh = ?, charging_fee = ? "
                + "WHERE vehicle_id = ? AND charging_status = 'CHARGING'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(endTime));
            ps.setString(2, finalStatus.name());
            ps.setBigDecimal(3, energyKwh);
            ps.setBigDecimal(4, chargingFee);
            ps.setLong(5, vehicleId);
            ps.executeUpdate();
        }
    }

    public void finishSessionById(long sessionId, LocalDateTime endTime, BigDecimal energyKwh,
                                    BigDecimal chargingFee, ChargingStatus status) throws SQLException {
        String sql = "UPDATE ev_charging_sessions SET charging_end = ?, charging_status = ?, energy_kwh = ?, charging_fee = ? "
                + "WHERE session_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(endTime));
            ps.setString(2, status.name());
            ps.setBigDecimal(3, energyKwh);
            ps.setBigDecimal(4, chargingFee);
            ps.setLong(5, sessionId);
            ps.executeUpdate();
        }
    }

    public Optional<EvChargingSession> findActiveByVehicleId(Connection conn, long vehicleId) throws SQLException {
        String sql = BASE_SELECT + "WHERE e.vehicle_id = ? AND e.charging_status = 'CHARGING' LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, vehicleId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public List<EvChargingSession> listAllSessions() throws SQLException {
        String sql = BASE_SELECT + "ORDER BY e.charging_start DESC LIMIT 200";
        List<EvChargingSession> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapRow(rs));
            }
        }
        return list;
    }

    private EvChargingSession mapRow(ResultSet rs) throws SQLException {
        EvChargingSession s = new EvChargingSession();
        s.setSessionId(rs.getLong("session_id"));
        s.setVehicleId(rs.getLong("vehicle_id"));
        s.setSlotId(rs.getLong("slot_id"));
        s.setChargingStart(rs.getTimestamp("charging_start").toLocalDateTime());
        Timestamp end = rs.getTimestamp("charging_end");
        if (end != null) {
            s.setChargingEnd(end.toLocalDateTime());
        }
        s.setChargingStatus(ChargingStatus.valueOf(rs.getString("charging_status")));
        s.setEnergyKwh(rs.getBigDecimal("energy_kwh"));
        s.setChargingFee(rs.getBigDecimal("charging_fee"));
        s.setVehicleNumber(rs.getString("vehicle_number"));
        s.setOwnerName(rs.getString("owner_name"));
        s.setSlotNumber(rs.getString("slot_number"));
        return s;
    }
}
