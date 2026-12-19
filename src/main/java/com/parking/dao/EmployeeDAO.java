package com.parking.dao;

import com.parking.database.DatabaseConnection;
import com.parking.model.AuditLog;
import com.parking.model.DomainEnums.AccountStatus;
import com.parking.model.DomainEnums.UserRole;
import com.parking.model.Employee;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.sql.Types;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * JDBC Data Access Object for admins, employees, authentication lookups, and audit logs.
 */
public class EmployeeDAO {

    public static class AuthAccount {
        private final long id;
        private final Long employeeId;
        private final String username;
        private final String displayName;
        private final String passwordHash;
        private final UserRole role;
        private final AccountStatus status;

        public AuthAccount(long id, Long employeeId, String username, String displayName,
                           String passwordHash, UserRole role, AccountStatus status) {
            this.id = id;
            this.employeeId = employeeId;
            this.username = username;
            this.displayName = displayName;
            this.passwordHash = passwordHash;
            this.role = role;
            this.status = status;
        }

        public long getId() { return id; }
        public Long getEmployeeId() { return employeeId; }
        public String getUsername() { return username; }
        public String getDisplayName() { return displayName; }
        public String getPasswordHash() { return passwordHash; }
        public UserRole getRole() { return role; }
        public AccountStatus getStatus() { return status; }
    }

    public Optional<AuthAccount> findAuthAccountByUsername(String username) throws SQLException {
        String cleanUser = username == null ? "" : username.trim();
        try (Connection conn = DatabaseConnection.getConnection()) {
            String adminSql = "SELECT admin_id, username, password_hash, role, account_status FROM admins WHERE username = ?";
            try (PreparedStatement ps = conn.prepareStatement(adminSql)) {
                ps.setString(1, cleanUser);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return Optional.of(new AuthAccount(
                                rs.getLong("admin_id"),
                                null,
                                rs.getString("username"),
                                "Administrator (" + rs.getString("username") + ")",
                                rs.getString("password_hash"),
                                UserRole.valueOf(rs.getString("role")),
                                AccountStatus.valueOf(rs.getString("account_status"))
                        ));
                    }
                }
            }

            String empSql = "SELECT employee_id, employee_name, username, password_hash, role, account_status "
                    + "FROM employees WHERE username = ?";
            try (PreparedStatement ps = conn.prepareStatement(empSql)) {
                ps.setString(1, cleanUser);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        long empId = rs.getLong("employee_id");
                        return Optional.of(new AuthAccount(
                                empId,
                                empId,
                                rs.getString("username"),
                                rs.getString("employee_name"),
                                rs.getString("password_hash"),
                                UserRole.valueOf(rs.getString("role")),
                                AccountStatus.valueOf(rs.getString("account_status"))
                        ));
                    }
                }
            }
        }
        return Optional.empty();
    }

    public List<Employee> listAllEmployees() throws SQLException {
        String sql = "SELECT employee_id, employee_name, username, password_hash, role, contact_number, account_status, created_at "
                + "FROM employees ORDER BY employee_id DESC";
        List<Employee> list = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                list.add(mapEmployee(rs));
            }
        }
        return list;
    }

    public Employee createEmployee(Employee emp) throws SQLException {
        String sql = "INSERT INTO employees (employee_name, username, password_hash, role, contact_number, account_status) "
                + "VALUES (?, ?, ?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, emp.getEmployeeName());
            ps.setString(2, emp.getUsername());
            ps.setString(3, emp.getPasswordHash());
            ps.setString(4, emp.getRole().name());
            ps.setString(5, emp.getContactNumber());
            ps.setString(6, emp.getAccountStatus().name());
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (keys.next()) {
                    emp.setEmployeeId(keys.getLong(1));
                }
            }
        }
        return emp;
    }

    public void updateEmployee(long employeeId, String name, UserRole role, String contactNumber, AccountStatus status)
            throws SQLException {
        String sql = "UPDATE employees SET employee_name = ?, role = ?, contact_number = ?, account_status = ? "
                + "WHERE employee_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setString(2, role.name());
            ps.setString(3, contactNumber);
            ps.setString(4, status.name());
            ps.setLong(5, employeeId);
            ps.executeUpdate();
        }
    }

    public void updatePassword(long employeeId, String newPasswordHash) throws SQLException {
        String sql = "UPDATE employees SET password_hash = ? WHERE employee_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, newPasswordHash);
            ps.setLong(2, employeeId);
            ps.executeUpdate();
        }
    }

    public void deactivateEmployee(long employeeId) throws SQLException {
        String sql = "UPDATE employees SET account_status = 'INACTIVE' WHERE employee_id = ?";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setLong(1, employeeId);
            ps.executeUpdate();
        }
    }

    public void insertAuditLog(Long employeeId, String actorUsername, String action, String description) throws SQLException {
        String sql = "INSERT INTO audit_logs (employee_id, actor_username, action, description) VALUES (?, ?, ?, ?)";
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            if (employeeId != null) {
                ps.setLong(1, employeeId);
            } else {
                ps.setNull(1, Types.BIGINT);
            }
            ps.setString(2, actorUsername);
            ps.setString(3, action);
            ps.setString(4, description);
            ps.executeUpdate();
        }
    }

    public List<AuditLog> listAuditLogs(int limit) throws SQLException {
        String sql = "SELECT log_id, employee_id, actor_username, action, description, created_at "
                + "FROM audit_logs ORDER BY created_at DESC LIMIT ?";
        List<AuditLog> logs = new ArrayList<>();
        try (Connection conn = DatabaseConnection.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    AuditLog log = new AuditLog();
                    log.setLogId(rs.getLong("log_id"));
                    long empId = rs.getLong("employee_id");
                    log.setEmployeeId(rs.wasNull() ? null : empId);
                    log.setActorUsername(rs.getString("actor_username"));
                    log.setAction(rs.getString("action"));
                    log.setDescription(rs.getString("description"));
                    Timestamp ts = rs.getTimestamp("created_at");
                    if (ts != null) {
                        log.setCreatedAt(ts.toLocalDateTime());
                    }
                    logs.add(log);
                }
            }
        }
        return logs;
    }

    private Employee mapEmployee(ResultSet rs) throws SQLException {
        Employee emp = new Employee();
        emp.setEmployeeId(rs.getLong("employee_id"));
        emp.setEmployeeName(rs.getString("employee_name"));
        emp.setUsername(rs.getString("username"));
        emp.setPasswordHash(rs.getString("password_hash"));
        emp.setRole(UserRole.valueOf(rs.getString("role")));
        emp.setContactNumber(rs.getString("contact_number"));
        emp.setAccountStatus(AccountStatus.valueOf(rs.getString("account_status")));
        Timestamp ts = rs.getTimestamp("created_at");
        if (ts != null) {
            emp.setCreatedAt(ts.toLocalDateTime());
        }
        return emp;
    }
}
