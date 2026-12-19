package com.parking.model;

/**
 * Supported vehicle categories in the Smart Parking Lot Management System.
 */
public enum VehicleType {
    TWO_WHEELER("Two-Wheeler", "TWO_WHEELER"),
    CAR("Car", "CAR"),
    BUS("Bus", "BUS"),
    OTHER("Other Vehicle", "OTHER"),
    ELECTRIC_VEHICLE("Electric Vehicle", "ELECTRIC_VEHICLE");

    private final String displayName;
    private final String dbValue;

    VehicleType(String displayName, String dbValue) {
        this.displayName = displayName;
        this.dbValue = dbValue;
    }

    public String getDisplayName() {
        return displayName;
    }

    public String getDbValue() {
        return dbValue;
    }

    @Override
    public String toString() {
        return displayName;
    }

    public static VehicleType fromString(String value) {
        if (value == null) {
            throw new IllegalArgumentException("Vehicle type cannot be null");
        }
        String normalized = value.trim().toUpperCase().replace('-', '_').replace(' ', '_');
        if ("OTHER_VEHICLE".equals(normalized)) {
            return OTHER;
        }
        if ("EV".equals(normalized)) {
            return ELECTRIC_VEHICLE;
        }
        for (VehicleType type : values()) {
            if (type.name().equals(normalized) || type.dbValue.equals(normalized)
                    || type.displayName.equalsIgnoreCase(value.trim())) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown vehicle type: " + value);
    }
}
