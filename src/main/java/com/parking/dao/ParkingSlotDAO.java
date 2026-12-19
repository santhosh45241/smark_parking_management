package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.ParkingSlot;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * JDBC Data Access Object for parking slots and slot availability locking.
 */
public class ParkingSlotDAO {

    public List<ParkingSlot> findAllWithDetails() throws SQLException {
        String sql = "SELECT s.slot_id, s.slot_number, s.slot_type, s.slot_status, s.is_ev_slot, s.is_vip_slot, "
                + "v.vehicle_number AS active_vehicle_number, v.owner_name AS active_owner_name, pr.ticket_id AS active_ticket_id, "
                + "(SELECT CONCAT(rv.vehicle_number, ' (', DATE_FORMAT(r.reservation_start, '%d-%b %H:%i'), ')') "
                + " FROM reservations r JOIN vehicles rv ON r.vehicle_id = rv.vehicle_id "
                + " WHERE r.slot_id = s.slot_id AND r.reservation_status IN ('CONFIRMED','ACTIVE') "
                + " ORDER BY r.reservation_start ASC LIMIT 1) AS reservation_summary "
                + "FROM parking_slots s "
                + "LEFT JOIN parking_records pr ON pr.slot_id = s.slot_id AND pr.record_status = 'ACTIVE' "
                + "LEFT JOIN vehicles v ON v.vehicle_id = pr.vehicle_id "
                + "ORDER BY s.slot_type, s.slot_number";
        List<ParkingSlot> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                ParkingSlot slot = mapBase(rs);
                slot.setActiveVehicleNumber(rs.getString("active_vehicle_number"));
                slot.setActiveOwnerName(rs.getString("active_owner_name"));
                slot.setActiveTicketId(rs.getString("active_ticket_id"));
                slot.setReservationSummary(rs.getString("reservation_summary"));
                list.add(slot);
            }
        }
        return list;
    }

    public Optional<ParkingSlot> findById(Connection conn, long slotId) throws SQLException {
        String sql = "SELECT slot_id, slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot "
                + "FROM parking_slots WHERE slot_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, slotId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapBase(rs));
                }
                return Optional.empty();
            }
        }
    }

    public Optional<ParkingSlot> findById(long slotId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return findById(conn, slotId);
        }
    }

    /**
     * Finds and locks the first available compatible slot inside a transaction to prevent double allocation.
     */
    public Optional<ParkingSlot> lockFirstAvailableCompatibleSlot(Connection conn, List<SlotType> compatibleTypes)
            throws SQLException {
        if (compatibleTypes == null || compatibleTypes.isEmpty()) {
            return Optional.empty();
        }
        String placeholders = compatibleTypes.stream().map(t -> "?").collect(Collectors.joining(","));
        String fieldOrder = compatibleTypes.stream().map(t -> "?").collect(Collectors.joining(","));
        String sql = "SELECT slot_id, slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot "
                + "FROM parking_slots "
                + "WHERE slot_status = 'AVAILABLE' AND slot_type IN (" + placeholders + ") "
                + "ORDER BY FIELD(slot_type, " + fieldOrder + "), slot_number ASC "
                + "LIMIT 1 FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            for (SlotType t : compatibleTypes) {
                ps.setString(idx++, t.name());
            }
            for (SlotType t : compatibleTypes) {
                ps.setString(idx++, t.name());
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapBase(rs));
                }
                return Optional.empty();
            }
        }
    }

    public List<ParkingSlot> findAvailableByTypes(List<SlotType> types) throws SQLException {
        if (types == null || types.isEmpty()) {
            return List.of();
        }
        String placeholders = types.stream().map(t -> "?").collect(Collectors.joining(","));
        String sql = "SELECT slot_id, slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot "
                + "FROM parking_slots WHERE slot_status = 'AVAILABLE' AND slot_type IN (" + placeholders + ") "
                + "ORDER BY slot_number";
        List<ParkingSlot> slots = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            for (SlotType t : types) {
                ps.setString(idx++, t.name());
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    slots.add(mapBase(rs));
                }
            }
        }
        return slots;
    }

    public void updateSlotStatus(Connection conn, long slotId, SlotStatus status) throws SQLException {
        String sql = "UPDATE parking_slots SET slot_status = ? WHERE slot_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status.name());
            ps.setLong(2, slotId);
            ps.executeUpdate();
        }
    }

    public void updateSlotStatus(long slotId, SlotStatus status) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            updateSlotStatus(conn, slotId, status);
        }
    }

    public ParkingSlot createSlot(String slotNumber, SlotType slotType, boolean evSlot, boolean vipSlot) throws SQLException {
        String sql = "INSERT INTO parking_slots (slot_number, slot_type, slot_status, is_ev_slot, is_vip_slot) "
                + "VALUES (?, ?, 'AVAILABLE', ?, ?)";
        ParkingSlot slot = new ParkingSlot(slotNumber.trim().toUpperCase(), slotType, SlotStatus.AVAILABLE, evSlot, vipSlot);
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, slot.getSlotNumber());
            ps.setString(2, slotType.name());
            ps.setBoolean(3, evSlot);
            ps.setBoolean(4, vipSlot);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    slot.setSlotId(keys.getLong(1));
                }
            }
        }
        return slot;
    }

    public boolean deleteSlotIfUnused(long slotId) throws SQLException {
        String checkSql = "SELECT COUNT(*) FROM parking_records WHERE slot_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement check = conn.prepareStatement(checkSql)) {
            check.setLong(1, slotId);
            try (ResultSet rs = check.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return false;
                }
            }
            String checkRes = "SELECT COUNT(*) FROM reservations WHERE slot_id = ?";
            try (PreparedStatement cr = conn.prepareStatement(checkRes)) {
                cr.setLong(1, slotId);
                try (ResultSet rs = cr.executeQuery()) {
                    if (rs.next() && rs.getInt(1) > 0) {
                        return false;
                    }
                }
            }
            try (PreparedStatement del = conn.prepareStatement(
                    "DELETE FROM parking_slots WHERE slot_id = ? AND slot_status IN ('AVAILABLE', 'DISABLED')")) {
                del.setLong(1, slotId);
                return del.executeUpdate() > 0;
            }
        }
    }

    private ParkingSlot mapBase(ResultSet rs) throws SQLException {
        ParkingSlot slot = new ParkingSlot();
        slot.setSlotId(rs.getLong("slot_id"));
        slot.setSlotNumber(rs.getString("slot_number"));
        slot.setSlotType(SlotType.valueOf(rs.getString("slot_type")));
        slot.setSlotStatus(SlotStatus.valueOf(rs.getString("slot_status")));
        slot.setEvSlot(rs.getBoolean("is_ev_slot"));
        slot.setVipSlot(rs.getBoolean("is_vip_slot"));
        return slot;
    }
}
