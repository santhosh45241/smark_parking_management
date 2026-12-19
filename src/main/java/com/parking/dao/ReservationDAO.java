package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.ReservationStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.Reservation;
import com.parking.model.VehicleType;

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
 * JDBC Data Access Object for advance parking reservations.
 */
public class ReservationDAO {

    private static final String BASE_SELECT =
            "SELECT r.reservation_id, r.vehicle_id, r.slot_id, r.reservation_start, r.reservation_end, "
            + "r.reservation_status, r.created_at, "
            + "v.vehicle_number, v.vehicle_type, v.owner_name, v.contact_number, "
            + "s.slot_number, s.slot_type "
            + "FROM reservations r "
            + "JOIN vehicles v ON r.vehicle_id = v.vehicle_id "
            + "JOIN parking_slots s ON r.slot_id = s.slot_id ";

    public boolean hasOverlappingReservation(Connection conn, long slotId, LocalDateTime start,
                                             LocalDateTime end, Long excludeReservationId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM reservations "
                + "WHERE slot_id = ? "
                + "AND reservation_status IN ('CONFIRMED', 'ACTIVE') "
                + "AND reservation_start < ? AND reservation_end > ? "
                + (excludeReservationId != null ? "AND reservation_id <> ?" : "");
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, slotId);
            ps.setTimestamp(2, Timestamp.valueOf(end));
            ps.setTimestamp(3, Timestamp.valueOf(start));
            if (excludeReservationId != null) {
                ps.setLong(4, excludeReservationId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    public Reservation insert(Connection conn, Reservation reservation) throws SQLException {
        String sql = "INSERT INTO reservations (vehicle_id, slot_id, reservation_start, reservation_end, reservation_status) "
                + "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setLong(1, reservation.getVehicleId());
            ps.setLong(2, reservation.getSlotId());
            ps.setTimestamp(3, Timestamp.valueOf(reservation.getReservationStart()));
            ps.setTimestamp(4, Timestamp.valueOf(reservation.getReservationEnd()));
            ps.setString(5, reservation.getReservationStatus().name());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    reservation.setReservationId(keys.getLong(1));
                }
            }
        }
        return reservation;
    }

    public Optional<Reservation> findById(Connection conn, long reservationId) throws SQLException {
        String sql = BASE_SELECT + "WHERE r.reservation_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, reservationId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() ? Optional.of(mapRow(rs)) : Optional.empty();
            }
        }
    }

    public Optional<Reservation> findById(long reservationId) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            return findById(conn, reservationId);
        }
    }

    public List<Reservation> listAll() throws SQLException {
        String sql = BASE_SELECT + "ORDER BY r.reservation_start DESC LIMIT 200";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            List<Reservation> list = new ArrayList<>();
            while (rs.next()) {
                list.add(mapRow(rs));
            }
            return list;
        }
    }

    public List<Reservation> findConfirmedExpiringSoon(LocalDateTime now, LocalDateTime threshold) throws SQLException {
        String sql = BASE_SELECT
                + "WHERE r.reservation_status = 'CONFIRMED' AND r.reservation_start BETWEEN ? AND ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(now.minusMinutes(60)));
            ps.setTimestamp(2, Timestamp.valueOf(threshold));
            try (ResultSet rs = ps.executeQuery()) {
                List<Reservation> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
                return list;
            }
        }
    }

    public List<Reservation> findOverdueConfirmed(Connection conn, LocalDateTime cutoffTime) throws SQLException {
        String sql = BASE_SELECT
                + "WHERE r.reservation_status = 'CONFIRMED' AND r.reservation_start < ? FOR UPDATE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(cutoffTime));
            try (ResultSet rs = ps.executeQuery()) {
                List<Reservation> list = new ArrayList<>();
                while (rs.next()) {
                    list.add(mapRow(rs));
                }
                return list;
            }
        }
    }

    public void updateScheduleAndSlot(Connection conn, long reservationId, long slotId,
                                      LocalDateTime start, LocalDateTime end) throws SQLException {
        String sql = "UPDATE reservations SET slot_id = ?, reservation_start = ?, reservation_end = ? WHERE reservation_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, slotId);
            ps.setTimestamp(2, Timestamp.valueOf(start));
            ps.setTimestamp(3, Timestamp.valueOf(end));
            ps.setLong(4, reservationId);
            ps.executeUpdate();
        }
    }

    public void updateStatus(Connection conn, long reservationId, ReservationStatus status) throws SQLException {
        String sql = "UPDATE reservations SET reservation_status = ? WHERE reservation_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status.name());
            ps.setLong(2, reservationId);
            ps.executeUpdate();
        }
    }

    public boolean hasOtherActiveReservationOnSlot(Connection conn, long slotId, long excludeReservationId) throws SQLException {
        String sql = "SELECT COUNT(*) FROM reservations WHERE slot_id = ? AND reservation_id <> ? "
                + "AND reservation_status IN ('CONFIRMED', 'ACTIVE')";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, slotId);
            ps.setLong(2, excludeReservationId);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private Reservation mapRow(ResultSet rs) throws SQLException {
        Reservation r = new Reservation();
        r.setReservationId(rs.getLong("reservation_id"));
        r.setVehicleId(rs.getLong("vehicle_id"));
        r.setSlotId(rs.getLong("slot_id"));
        r.setReservationStart(rs.getTimestamp("reservation_start").toLocalDateTime());
        r.setReservationEnd(rs.getTimestamp("reservation_end").toLocalDateTime());
        r.setReservationStatus(ReservationStatus.valueOf(rs.getString("reservation_status")));
        Timestamp created = rs.getTimestamp("created_at");
        if (created != null) {
            r.setCreatedAt(created.toLocalDateTime());
        }
        r.setVehicleNumber(rs.getString("vehicle_number"));
        r.setVehicleType(VehicleType.fromString(rs.getString("vehicle_type")));
        r.setOwnerName(rs.getString("owner_name"));
        r.setContactNumber(rs.getString("contact_number"));
        r.setSlotNumber(rs.getString("slot_number"));
        r.setSlotType(SlotType.valueOf(rs.getString("slot_type")));
        return r;
    }
}
