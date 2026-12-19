package com.parking.service;

import com.parking.dao.NotificationDAO;
import com.parking.dao.ReservationDAO;
import com.parking.dao.SettingsDAO;
import com.parking.dao.TransactionDAO;
import com.parking.model.DashboardStats;
import com.parking.model.DomainEnums.NotificationType;
import com.parking.model.NotificationItem;
import com.parking.model.ParkingRecord;
import com.parking.model.Reservation;

import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Evaluates smart parking operational alerts without generating duplicate spam notifications.
 */
public class NotificationService {

    private final NotificationDAO notificationDAO;
    private final TransactionDAO transactionDAO;
    private final ReservationDAO reservationDAO;
    private final SettingsDAO settingsDAO;

    public NotificationService() {
        this(new NotificationDAO(), new TransactionDAO(), new ReservationDAO(), new SettingsDAO());
    }

    public NotificationService(NotificationDAO notificationDAO, TransactionDAO transactionDAO,
                               ReservationDAO reservationDAO, SettingsDAO settingsDAO) {
        this.notificationDAO = notificationDAO;
        this.transactionDAO = transactionDAO;
        this.reservationDAO = reservationDAO;
        this.settingsDAO = settingsDAO;
    }

    public void evaluateSmartAlerts() {
        if (!settingsDAO.getBoolean("alerts_enabled", true)) {
            return;
        }
        try {
            DashboardStats stats = transactionDAO.getDashboardStats();
            int threshold = settingsDAO.getInt("occupancy_alert_threshold", 80);

            if (stats.getAvailableSlots() == 0 && stats.getTotalSlots() > 0) {
                notificationDAO.createIfNotDuplicate(
                        "Parking lot is 100% FULL! No available slots remaining.",
                        NotificationType.CRITICAL,
                        "LOT_FULL",
                        30
                );
            } else if (stats.getOccupancyPercentage() >= threshold) {
                notificationDAO.createIfNotDuplicate(
                        String.format("High occupancy alert: %.1f%% of active slots are occupied.",
                                stats.getOccupancyPercentage()),
                        NotificationType.WARNING,
                        "OCCUPANCY_HIGH",
                        30
                );
            }

            int maxHours = settingsDAO.getInt("max_parking_hours", 24);
            LocalDateTime now = LocalDateTime.now();
            List<ParkingRecord> active = transactionDAO.listActiveRecords();
            for (ParkingRecord rec : active) {
                long hoursParked = Duration.between(rec.getEntryTime(), now).toHours();
                if (hoursParked >= maxHours) {
                    notificationDAO.createIfNotDuplicate(
                            "Overstay alert: Vehicle " + rec.getVehicleNumber() + " at slot "
                                    + rec.getSlotNumber() + " parked for " + hoursParked + " hours.",
                            NotificationType.ALERT,
                            "OVERSTAY_" + rec.getRecordId(),
                            120
                    );
                }
            }

            List<Reservation> expiringSoon = reservationDAO.findConfirmedExpiringSoon(now, now.plusMinutes(15));
            for (Reservation res : expiringSoon) {
                notificationDAO.createIfNotDuplicate(
                        "Reservation #" + res.getReservationId() + " for " + res.getVehicleNumber()
                                + " (Slot " + res.getSlotNumber() + ") arrival window is due soon.",
                        NotificationType.INFO,
                        "RES_SOON_" + res.getReservationId(),
                        60
                );
            }
        } catch (SQLException ignored) {
        }
    }

    public void recordPaymentFailureAlert(String vehicleNumber, String reason) {
        try {
            notificationDAO.createIfNotDuplicate(
                    "Payment failed for vehicle " + vehicleNumber + ": " + reason,
                    NotificationType.CRITICAL,
                    "PAY_FAIL_" + vehicleNumber,
                    5
            );
        } catch (SQLException ignored) {
        }
    }

    public void recordSystemAlert(String message, NotificationType type, String dedupKey) {
        try {
            notificationDAO.createIfNotDuplicate(message, type, dedupKey, 15);
        } catch (SQLException ignored) {
        }
    }

    public List<NotificationItem> getRecentNotifications(int limit) throws SQLException {
        return notificationDAO.listRecent(limit);
    }

    public void markAllAsRead() throws SQLException {
        notificationDAO.markAllRead();
    }
}
