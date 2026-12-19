package com.parking.util;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Input validation and normalization utilities for Smart Parking Lot Management System.
 */
public final class ValidationUtil {

    private static final Pattern VEHICLE_NUMBER_PATTERN = Pattern.compile("^[A-Z0-9]{5,14}$");
    private static final Pattern CONTACT_PATTERN = Pattern.compile("^(\\+?91)?[6-9][0-9]{9}$|^[0-9]{10,12}$");
    private static final Pattern OWNER_NAME_PATTERN = Pattern.compile("^[\\p{L} .'-]{2,100}$");
    private static final Pattern USERNAME_PATTERN = Pattern.compile("^[a-zA-Z0-9._-]{3,40}$");

    private ValidationUtil() {
    }

    /**
     * Normalizes a vehicle registration number by trimming, removing spaces/hyphens, and uppercasing.
     */
    public static String normalizeVehicleNumber(String input) {
        if (input == null) {
            return "";
        }
        return input.trim().replaceAll("[\\s-]+", "").toUpperCase(Locale.ROOT);
    }

    /**
     * Validates a vehicle registration number (5-14 alphanumeric characters with both letters and digits).
     */
    public static boolean isValidVehicleNumber(String input) {
        String normalized = normalizeVehicleNumber(input);
        if (!VEHICLE_NUMBER_PATTERN.matcher(normalized).matches()) {
            return false;
        }
        int letters = 0;
        int digits = 0;
        for (int i = 0; i < normalized.length(); i++) {
            char c = normalized.charAt(i);
            if (Character.isLetter(c)) {
                letters++;
            } else if (Character.isDigit(c)) {
                digits++;
            }
        }
        return letters >= 2 && digits >= 2;
    }

    /**
     * Normalizes a phone number by removing spaces and hyphens.
     */
    public static String normalizeContactNumber(String input) {
        if (input == null) {
            return "";
        }
        return input.trim().replaceAll("[\\s-]+", "");
    }

    /**
     * Validates a contact phone number (10-digit Indian mobile or 10-12 digit phone).
     */
    public static boolean isValidContactNumber(String input) {
        String normalized = normalizeContactNumber(input);
        return CONTACT_PATTERN.matcher(normalized).matches();
    }

    public static boolean isValidOwnerName(String input) {
        if (input == null) {
            return false;
        }
        String trimmed = input.trim();
        return OWNER_NAME_PATTERN.matcher(trimmed).matches();
    }

    public static boolean isValidUsername(String input) {
        if (input == null) {
            return false;
        }
        return USERNAME_PATTERN.matcher(input.trim()).matches();
    }

    public static boolean isValidPassword(String password) {
        return password != null && password.length() >= 6 && password.length() <= 128;
    }

    public static boolean isNonNegativeAmount(BigDecimal amount) {
        return amount != null && amount.compareTo(BigDecimal.ZERO) >= 0;
    }

    public static boolean isPositiveAmount(BigDecimal amount) {
        return amount != null && amount.compareTo(BigDecimal.ZERO) > 0;
    }

    public static String requireNonBlank(String value, String fieldName) {
        if (value == null || value.trim().isEmpty()) {
            throw new IllegalArgumentException(fieldName + " is required.");
        }
        return value.trim();
    }
}
