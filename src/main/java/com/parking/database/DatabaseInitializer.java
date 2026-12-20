package com.parking.database;

import com.parking.util.PasswordUtil;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * Initializes the MySQL schema and seed records idempotently at application startup.
 */
public final class DatabaseInitializer {

    private DatabaseInitializer() {
    }

    /**
     * Ensures the database, all 12 tables, default slots, rates, settings, and default accounts exist.
     */
    public static void initialize() throws SQLException {
        String dbName = DatabaseConnection.getDatabaseName();
        String sqlScript = loadSchemaScript()
                .replace("CREATE DATABASE IF NOT EXISTS parking_management", "CREATE DATABASE IF NOT EXISTS `" + dbName + "`")
                .replace("USE parking_management;", "USE `" + dbName + "`;");
        List<String> statements = splitSqlStatements(sqlScript);

        boolean dbReadyDirectly = false;
        try (Connection direct = DatabaseConnection.getConnection()) {
            dbReadyDirectly = direct != null && direct.isValid(3);
        } catch (SQLException ignored) {
        }

        if (!dbReadyDirectly) {
            try (Connection serverConn = DatabaseConnection.getServerConnection();
                 Statement stmt = serverConn.createStatement()) {
                stmt.execute("CREATE DATABASE IF NOT EXISTS `" + dbName + "` CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci");
                stmt.execute("USE `" + dbName + "`");
            }
        }

        // Migrate any pre-existing tables before running INSERT statements in the schema script
        ensureSchemaMigrations(dbName);

        try (Connection conn = DatabaseConnection.getConnection();
             Statement stmt = conn.createStatement()) {
            for (String sql : statements) {
                if (sql.isBlank()) {
                    continue;
                }
                String upper = sql.trim().toUpperCase();
                if (upper.startsWith("CREATE DATABASE") || upper.startsWith("USE ")) {
                    continue;
                }
                stmt.execute(sql);
            }
        }

        ensureDefaultAccounts();
    }

    private static void ensureSchemaMigrations(String dbName) throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            if (tableExists(conn, dbName, "parking_rates")) {
                addColumnIfMissing(conn, dbName, "parking_rates", "block_minutes",
                        "INT NOT NULL DEFAULT 60 AFTER vehicle_type");
            }
            if (tableExists(conn, dbName, "parking_records")) {
                addColumnIfMissing(conn, dbName, "parking_records", "rate_block_minutes",
                        "INT NOT NULL DEFAULT 60 AFTER parking_duration");
                addColumnIfMissing(conn, dbName, "parking_records", "applied_first_rate",
                        "DECIMAL(10,2) NULL AFTER rate_block_minutes");
                addColumnIfMissing(conn, dbName, "parking_records", "applied_additional_rate",
                        "DECIMAL(10,2) NULL AFTER applied_first_rate");
            }
            if (tableExists(conn, dbName, "system_settings")) {
                try (PreparedStatement ps = conn.prepareStatement(
                        "UPDATE system_settings SET setting_value = 'https://smark-parking-management.vercel.app/ticket' "
                                + "WHERE setting_name = 'qr_portal_base_url' AND setting_value = 'https://smartparking.city/ticket'")) {
                    ps.executeUpdate();
                }
            }
            if (tableExists(conn, dbName, "reservations")) {
                try (Statement st = conn.createStatement()) {
                    st.execute("ALTER TABLE reservations MODIFY COLUMN reservation_status "
                            + "ENUM('PENDING_APPROVAL','CONFIRMED','ACTIVE','COMPLETED','CANCELLED','REJECTED','EXPIRED') "
                            + "NOT NULL DEFAULT 'CONFIRMED'");
                }
            }
        }
    }

    private static boolean tableExists(Connection conn, String dbName, String table) throws SQLException {
        String sql = "SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, dbName);
            ps.setString(2, table);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next() && rs.getInt(1) > 0;
            }
        }
    }

    private static void addColumnIfMissing(Connection conn, String dbName, String table,
                                           String column, String definition) throws SQLException {
        String checkSql = "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                + "WHERE TABLE_SCHEMA = ? AND TABLE_NAME = ? AND COLUMN_NAME = ?";
        try (PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setString(1, dbName);
            ps.setString(2, table);
            ps.setString(3, column);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) == 0) {
                    try (Statement st = conn.createStatement()) {
                        st.execute("ALTER TABLE `" + table + "` ADD COLUMN `" + column + "` " + definition);
                    }
                }
            }
        }
    }

    private static void ensureDefaultAccounts() throws SQLException {
        try (Connection conn = DatabaseConnection.getConnection()) {
            try (PreparedStatement check = conn.prepareStatement("SELECT COUNT(*) FROM admins WHERE username = ?")) {
                check.setString(1, "admin");
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next() && rs.getInt(1) == 0) {
                        try (PreparedStatement ins = conn.prepareStatement(
                                "INSERT INTO admins (username, password_hash, role, account_status) VALUES (?, ?, 'ADMIN', 'ACTIVE')")) {
                            ins.setString(1, "admin");
                            ins.setString(2, PasswordUtil.hashPassword("admin123"));
                            ins.executeUpdate();
                        }
                    }
                }
            }

            try (PreparedStatement check = conn.prepareStatement("SELECT COUNT(*) FROM employees WHERE username = ?")) {
                check.setString(1, "operator");
                try (ResultSet rs = check.executeQuery()) {
                    if (rs.next() && rs.getInt(1) == 0) {
                        try (PreparedStatement ins = conn.prepareStatement(
                                "INSERT INTO employees (employee_name, username, password_hash, role, contact_number, account_status) "
                                        + "VALUES (?, ?, ?, 'OPERATOR', ?, 'ACTIVE')")) {
                            ins.setString(1, "System Operator");
                            ins.setString(2, "operator");
                            ins.setString(3, PasswordUtil.hashPassword("operator123"));
                            ins.setString(4, "9876543210");
                            ins.executeUpdate();
                        }
                    }
                }
            }
        }
    }

    private static String loadSchemaScript() throws SQLException {
        try (InputStream is = DatabaseInitializer.class.getResourceAsStream("/database/parking_management.sql")) {
            if (is != null) {
                return readAll(is);
            }
        } catch (IOException e) {
            throw new SQLException("Failed to read schema resource", e);
        }

        Path filePath = Paths.get("database", "parking_management.sql");
        if (Files.exists(filePath)) {
            try {
                return Files.readString(filePath, StandardCharsets.UTF_8);
            } catch (IOException e) {
                throw new SQLException("Failed to read schema file: " + filePath, e);
            }
        }
        throw new SQLException("Database initialization script not found (database/parking_management.sql)");
    }

    private static String readAll(InputStream is) throws IOException {
        StringBuilder sb = new StringBuilder();
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line).append('\n');
            }
        }
        return sb.toString();
    }

    private static List<String> splitSqlStatements(String script) {
        List<String> statements = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean inSingleQuote = false;
        String[] lines = script.split("\\R");
        for (String rawLine : lines) {
            String trimmed = rawLine.trim();
            if (!inSingleQuote && (trimmed.isEmpty() || trimmed.startsWith("--"))) {
                continue;
            }
            for (int i = 0; i < rawLine.length(); i++) {
                char ch = rawLine.charAt(i);
                if (ch == '\'' && (i == 0 || rawLine.charAt(i - 1) != '\\')) {
                    inSingleQuote = !inSingleQuote;
                }
                if (ch == ';' && !inSingleQuote) {
                    String sql = current.toString().trim();
                    if (!sql.isEmpty()) {
                        statements.add(sql);
                    }
                    current.setLength(0);
                } else {
                    current.append(ch);
                }
            }
            current.append('\n');
        }
        String trailing = current.toString().trim();
        if (!trailing.isEmpty()) {
            statements.add(trailing);
        }
        return statements;
    }
}
