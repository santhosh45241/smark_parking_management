package com.parking.service;

import com.parking.dao.EmployeeDAO;
import com.parking.dao.EmployeeDAO.AuthAccount;
import com.parking.model.DomainEnums.AccountStatus;
import com.parking.model.UserSession;
import com.parking.util.PasswordUtil;

import java.sql.SQLException;
import java.util.Optional;

/**
 * Handles user authentication, password verification, session lifecycle, and role-based checks.
 */
public class AuthenticationService {

    private final EmployeeDAO employeeDAO;
    private static volatile UserSession currentSession;

    public AuthenticationService() {
        this(new EmployeeDAO());
    }

    public AuthenticationService(EmployeeDAO employeeDAO) {
        this.employeeDAO = employeeDAO;
    }

    public UserSession login(String username, String password) throws SQLException {
        if (username == null || username.isBlank() || password == null || password.isEmpty()) {
            throw new IllegalArgumentException("Username and password are required.");
        }

        Optional<AuthAccount> accountOpt = employeeDAO.findAuthAccountByUsername(username.trim());
        if (accountOpt.isEmpty()) {
            throw new SecurityException("Invalid username or password.");
        }

        AuthAccount account = accountOpt.get();
        if (account.getStatus() != AccountStatus.ACTIVE) {
            throw new SecurityException("This account has been deactivated. Contact an administrator.");
        }
        if (!PasswordUtil.verifyPassword(password, account.getPasswordHash())) {
            throw new SecurityException("Invalid username or password.");
        }

        UserSession session = new UserSession(
                account.getId(),
                account.getEmployeeId(),
                account.getUsername(),
                account.getDisplayName(),
                account.getRole()
        );
        currentSession = session;

        try {
            employeeDAO.insertAuditLog(session.getEmployeeId(), session.getUsername(),
                    "LOGIN", "User signed in with role " + session.getRole());
        } catch (SQLException ignored) {
        }
        return session;
    }

    public void logout() {
        UserSession session = currentSession;
        currentSession = null;
        if (session != null) {
            try {
                employeeDAO.insertAuditLog(session.getEmployeeId(), session.getUsername(),
                        "LOGOUT", "User signed out");
            } catch (SQLException ignored) {
            }
        }
    }

    public static UserSession getCurrentSession() {
        return currentSession;
    }

    public static void setCurrentSession(UserSession session) {
        currentSession = session;
    }

    public static void requireAdmin() {
        UserSession session = currentSession;
        if (session == null || !session.isAdmin()) {
            throw new SecurityException("Administrator privileges are required for this operation.");
        }
    }

    public static String currentActorUsername() {
        UserSession session = currentSession;
        return session != null ? session.getUsername() : "system";
    }

    public static Long currentEmployeeId() {
        UserSession session = currentSession;
        return session != null ? session.getEmployeeId() : null;
    }
}
