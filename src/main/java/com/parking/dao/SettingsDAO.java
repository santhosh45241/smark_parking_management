package com.parking.dao;

import com.parking.database.DatabaseConnection;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * JDBC Data Access Object for persistent system configuration settings.
 */
public class SettingsDAO {

    public Map<String, String> getAllSettings() throws SQLException {
        String sql = "SELECT setting_name, setting_value FROM system_settings ORDER BY setting_id";
        Map<String, String> map = new LinkedHashMap<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                map.put(rs.getString("setting_name"), rs.getString("setting_value"));
            }
        }
        return map;
    }

    public String getString(String key, String defaultValue) {
        String sql = "SELECT setting_value FROM system_settings WHERE setting_name = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("setting_value");
                }
            }
        } catch (SQLException ignored) {
        }
        return defaultValue;
    }

    public int getInt(String key, int defaultValue) {
        String val = getString(key, null);
        if (val == null) {
            return defaultValue;
        }
        try {
            return Integer.parseInt(val.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public BigDecimal getDecimal(String key, BigDecimal defaultValue) {
        String val = getString(key, null);
        if (val == null) {
            return defaultValue;
        }
        try {
            return new BigDecimal(val.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        String val = getString(key, null);
        return val == null ? defaultValue : Boolean.parseBoolean(val.trim());
    }

    public void saveSetting(String key, String value) throws SQLException {
        String sql = "INSERT INTO system_settings (setting_name, setting_value) VALUES (?, ?) "
                + "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, key);
            ps.setString(2, value);
            ps.executeUpdate();
        }
    }

    public void saveAll(Map<String, String> settings) throws SQLException {
        DatabaseConnection.inTransaction(conn -> {
            String sql = "INSERT INTO system_settings (setting_name, setting_value) VALUES (?, ?) "
                    + "ON DUPLICATE KEY UPDATE setting_value = VALUES(setting_value)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                for (Map.Entry<String, String> entry : settings.entrySet()) {
                    ps.setString(1, entry.getKey());
                    ps.setString(2, entry.getValue());
                    ps.addBatch();
                }
                ps.executeBatch();
            }
            return null;
        });
    }
}
