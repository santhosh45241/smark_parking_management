package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.Vehicle;
import com.parking.model.VehicleType;
import com.parking.util.ValidationUtil;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.util.Optional;

/**
 * JDBC Data Access Object for vehicles.
 */
public class VehicleDAO {

    public Optional<Vehicle> findByVehicleNumber(String vehicleNumber) throws SQLException {
        String normalized = ValidationUtil.normalizeVehicleNumber(vehicleNumber);
        try (Connection conn = DatabaseConnection.getConnection()) {
            return findByVehicleNumber(conn, normalized);
        }
    }

    public Optional<Vehicle> findByVehicleNumber(Connection conn, String vehicleNumber) throws SQLException {
        String sql = "SELECT vehicle_id, vehicle_number, vehicle_type, owner_name, contact_number, created_at "
                + "FROM vehicles WHERE vehicle_number = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, ValidationUtil.normalizeVehicleNumber(vehicleNumber));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        }
    }

    public Optional<Vehicle> findById(long vehicleId) throws SQLException {
        String sql = "SELECT vehicle_id, vehicle_number, vehicle_type, owner_name, contact_number, created_at "
                + "FROM vehicles WHERE vehicle_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, vehicleId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Optional.of(mapRow(rs));
                }
                return Optional.empty();
            }
        }
    }

    /**
     * Inserts a new vehicle or updates owner/contact/type if the vehicle number already exists.
     */
    public Vehicle upsert(Connection conn, Vehicle vehicle) throws SQLException {
        Optional<Vehicle> existing = findByVehicleNumber(conn, vehicle.getVehicleNumber());
        if (existing.isPresent()) {
            long id = existing.get().getVehicleId();
            String updateSql = "UPDATE vehicles SET vehicle_type = ?, owner_name = ?, contact_number = ? WHERE vehicle_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(updateSql)) {
                ps.setString(1, vehicle.getVehicleType().getDbValue());
                ps.setString(2, vehicle.getOwnerName());
                ps.setString(3, vehicle.getContactNumber());
                ps.setLong(4, id);
                ps.executeUpdate();
            }
            vehicle.setVehicleId(id);
            vehicle.setCreatedAt(existing.get().getCreatedAt());
            return vehicle;
        }

        String insertSql = "INSERT INTO vehicles (vehicle_number, vehicle_type, owner_name, contact_number) VALUES (?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(insertSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, vehicle.getVehicleNumber());
            ps.setString(2, vehicle.getVehicleType().getDbValue());
            ps.setString(3, vehicle.getOwnerName());
            ps.setString(4, vehicle.getContactNumber());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    vehicle.setVehicleId(keys.getLong(1));
                }
            }
        }
        return vehicle;
    }

    private Vehicle mapRow(ResultSet rs) throws SQLException {
        VehicleType type = VehicleType.fromString(rs.getString("vehicle_type"));
        Vehicle vehicle = Vehicle.create(
                type,
                rs.getString("vehicle_number"),
                rs.getString("owner_name"),
                rs.getString("contact_number")
        );
        vehicle.setVehicleId(rs.getLong("vehicle_id"));
        Timestamp created = rs.getTimestamp("created_at");
        if (created != null) {
            vehicle.setCreatedAt(created.toLocalDateTime());
        }
        return vehicle;
    }
}
