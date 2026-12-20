package com.parking.model;

/**
 * Domain enums for parking slots, records, payments, reservations, EV sessions, and roles.
 */
public final class DomainEnums {

    private DomainEnums() {
    }

    public enum SlotType {
        TWO_WHEELER("Two-Wheeler"),
        CAR("Car"),
        BUS("Bus"),
        EV("EV Charging"),
        VIP("VIP");

        private final String displayName;

        SlotType(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    public enum SlotStatus {
        AVAILABLE("Available"),
        OCCUPIED("Occupied"),
        RESERVED("Reserved"),
        DISABLED("Disabled");

        private final String displayName;

        SlotStatus(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    public enum RecordStatus {
        ACTIVE, COMPLETED, CANCELLED
    }

    public enum PaymentMethod {
        CASH("Cash"),
        UPI("UPI (Demo)"),
        CARD("Card (Demo)");

        private final String displayName;

        PaymentMethod(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }
    }

    public enum PaymentStatus {
        SUCCESS, FAILED, PENDING
    }

    public enum ReservationStatus {
        PENDING_APPROVAL, CONFIRMED, ACTIVE, COMPLETED, CANCELLED, REJECTED, EXPIRED
    }

    public enum ChargingStatus {
        CHARGING, COMPLETED, STOPPED
    }

    public enum UserRole {
        ADMIN, OPERATOR
    }

    public enum AccountStatus {
        ACTIVE, INACTIVE
    }

    public enum NotificationType {
        INFO, WARNING, CRITICAL, ALERT
    }

    public enum NotificationStatus {
        UNREAD, READ
    }
}
