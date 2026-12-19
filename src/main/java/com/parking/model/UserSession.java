package com.parking.model;

import com.parking.model.DomainEnums.UserRole;

import java.time.LocalDateTime;

/**
 * Represents the currently authenticated user session and role permissions.
 */
public class UserSession {

    private final long userId;
    private final Long employeeId;
    private final String username;
    private final String displayName;
    private final UserRole role;
    private final LocalDateTime loginTime;

    public UserSession(long userId, Long employeeId, String username, String displayName, UserRole role) {
        this.userId = userId;
        this.employeeId = employeeId;
        this.username = username;
        this.displayName = displayName;
        this.role = role;
        this.loginTime = LocalDateTime.now();
    }

    public long getUserId() {
        return userId;
    }

    public Long getEmployeeId() {
        return employeeId;
    }

    public String getUsername() {
        return username;
    }

    public String getDisplayName() {
        return displayName;
    }

    public UserRole getRole() {
        return role;
    }

    public LocalDateTime getLoginTime() {
        return loginTime;
    }

    public boolean isAdmin() {
        return role == UserRole.ADMIN;
    }
}
