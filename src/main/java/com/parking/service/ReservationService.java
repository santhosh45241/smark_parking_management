package com.parking.service;

import com.parking.dao.EmployeeDAO;
import com.parking.dao.NotificationDAO;
import com.parking.dao.ParkingSlotDAO;
import com.parking.dao.ReservationDAO;
import com.parking.dao.SettingsDAO;
import com.parking.dao.TransactionDAO;
import com.parking.dao.VehicleDAO;
import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.NotificationType;
import com.parking.model.DomainEnums.ReservationStatus;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.ParkingSlot;
import com.parking.model.ParkingTicket;
import com.parking.model.Reservation;
import com.parking.model.Vehicle;
import com.parking.util.ValidationUtil;

import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Manages advance parking reservations, overlap checks, automatic expiration, and arrival check-in.
 */
public class ReservationService {

    private final ReservationDAO reservationDAO;
    private final VehicleDAO vehicleDAO;
    private final ParkingSlotDAO slotDAO;
    private final TransactionDAO transactionDAO;
    private final SettingsDAO settingsDAO;
    private final NotificationDAO notificationDAO;
    private final EmployeeDAO employeeDAO;
    private final QRCodeService qrCodeService;

    public ReservationService() {
        this.reservationDAO = new ReservationDAO();
        this.vehicleDAO = new VehicleDAO();
        this.slotDAO = new ParkingSlotDAO();
        this.transactionDAO = new TransactionDAO();
        this.settingsDAO = new SettingsDAO();
        this.notificationDAO = new NotificationDAO();
        this.employeeDAO = new EmployeeDAO();
        this.qrCodeService = new QRCodeService();
    }

    public Reservation createReservation(Vehicle vehicle, long slotId, LocalDateTime start, LocalDateTime end)
            throws SQLException {
        return createReservation(vehicle, slotId, start, end, false);
    }

    public Reservation createReservation(Vehicle vehicle, long slotId, LocalDateTime start, LocalDateTime end,
                                         boolean pendingApproval) throws SQLException {
        if (!ValidationUtil.isValidVehicleNumber(vehicle.getVehicleNumber())) {
            throw new IllegalArgumentException("Invalid vehicle registration number.");
        }
        if (!ValidationUtil.isValidOwnerName(vehicle.getOwnerName())) {
            throw new IllegalArgumentException("Invalid owner name.");
        }
        if (!ValidationUtil.isValidContactNumber(vehicle.getContactNumber())) {
            throw new IllegalArgumentException("Invalid contact number.");
        }
        if (start == null || end == null || !end.isAfter(start)) {
            throw new IllegalArgumentException("Departure time must be after arrival time.");
        }

        Reservation created = DatabaseConnection.inTransaction(conn -> {
            ParkingSlot slot = slotDAO.findById(conn, slotId)
                    .orElseThrow(() -> new IllegalArgumentException("Selected parking slot does not exist."));
            if (slot.getSlotStatus() == SlotStatus.DISABLED) {
                throw new IllegalStateException("Cannot reserve a disabled slot (" + slot.getSlotNumber() + ").");
            }
            if (!vehicle.getCompatibleSlotTypes().contains(slot.getSlotType())) {
                throw new IllegalArgumentException("Slot " + slot.getSlotNumber() + " ("
                        + slot.getSlotType().getDisplayName() + ") is incompatible with "
                        + vehicle.getVehicleType().getDisplayName() + ".");
            }
            if (reservationDAO.hasOverlappingReservation(conn, slotId, start, end, null)) {
                throw new IllegalStateException("Slot " + slot.getSlotNumber()
                        + " already has an overlapping reservation in that time window.");
            }

            Vehicle savedVehicle = vehicleDAO.upsert(conn, vehicle);
            Reservation reservation = new Reservation();
            reservation.setVehicleId(savedVehicle.getVehicleId());
            reservation.setSlotId(slotId);
            reservation.setReservationStart(start);
            reservation.setReservationEnd(end);
            reservation.setReservationStatus(pendingApproval ? ReservationStatus.PENDING_APPROVAL : ReservationStatus.CONFIRMED);
            reservationDAO.insert(conn, reservation);

            if (!pendingApproval && slot.getSlotStatus() == SlotStatus.AVAILABLE) {
                slotDAO.updateSlotStatus(conn, slotId, SlotStatus.RESERVED);
            }
            reservation.setVehicleNumber(savedVehicle.getVehicleNumber());
            reservation.setVehicleType(savedVehicle.getVehicleType());
            reservation.setOwnerName(savedVehicle.getOwnerName());
            reservation.setContactNumber(savedVehicle.getContactNumber());
            reservation.setSlotNumber(slot.getSlotNumber());
            reservation.setSlotType(slot.getSlotType());
            return reservation;
        });

        try {
            employeeDAO.insertAuditLog(
                    AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    pendingApproval ? "RESERVATION_REQUEST" : "RESERVATION_CREATE",
                    (pendingApproval ? "Requested" : "Reserved") + " slot " + created.getSlotNumber()
                            + " for " + created.getVehicleNumber()
            );
            if (pendingApproval) {
                notificationDAO.createIfNotDuplicate(
                        "New reservation request #" + created.getReservationId() + " for "
                                + created.getVehicleNumber() + " (Slot " + created.getSlotNumber() + ") awaits Admin approval.",
                        NotificationType.INFO,
                        "RES_REQ_" + created.getReservationId(),
                        5
                );
            }
        } catch (SQLException ignored) {
        }
        return created;
    }

    public void approveReservation(long reservationId) throws SQLException {
        AuthenticationService.requireAdmin();
        Reservation approved = DatabaseConnection.inTransaction(conn -> {
            Reservation res = reservationDAO.findById(conn, reservationId)
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            if (res.getReservationStatus() != ReservationStatus.PENDING_APPROVAL) {
                throw new IllegalStateException("Only PENDING_APPROVAL reservations can be approved.");
            }
            if (reservationDAO.hasOverlappingReservation(conn, res.getSlotId(),
                    res.getReservationStart(), res.getReservationEnd(), reservationId)) {
                throw new IllegalStateException("Slot " + res.getSlotNumber()
                        + " now has an overlapping confirmed reservation.");
            }
            ParkingSlot slot = slotDAO.findById(conn, res.getSlotId())
                    .orElseThrow(() -> new IllegalStateException("Slot not found."));
            if (slot.getSlotStatus() == SlotStatus.DISABLED) {
                throw new IllegalStateException("Slot " + slot.getSlotNumber() + " is disabled.");
            }
            reservationDAO.updateStatus(conn, reservationId, ReservationStatus.CONFIRMED);
            if (slot.getSlotStatus() == SlotStatus.AVAILABLE) {
                slotDAO.updateSlotStatus(conn, res.getSlotId(), SlotStatus.RESERVED);
            }
            res.setReservationStatus(ReservationStatus.CONFIRMED);
            return res;
        });

        try {
            employeeDAO.insertAuditLog(
                    AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "RESERVATION_APPROVE",
                    "Approved reservation #" + reservationId + " for " + approved.getVehicleNumber()
                            + " (Slot " + approved.getSlotNumber() + ")"
            );
        } catch (SQLException ignored) {
        }
    }

    public void rejectReservation(long reservationId) throws SQLException {
        AuthenticationService.requireAdmin();
        DatabaseConnection.inTransaction(conn -> {
            Reservation res = reservationDAO.findById(conn, reservationId)
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            if (res.getReservationStatus() != ReservationStatus.PENDING_APPROVAL) {
                throw new IllegalStateException("Only PENDING_APPROVAL reservations can be rejected.");
            }
            reservationDAO.updateStatus(conn, reservationId, ReservationStatus.REJECTED);
            return null;
        });
        try {
            employeeDAO.insertAuditLog(
                    AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "RESERVATION_REJECT",
                    "Rejected reservation #" + reservationId
            );
        } catch (SQLException ignored) {
        }
    }

    public void updateReservation(long reservationId, long slotId, LocalDateTime start, LocalDateTime end)
            throws SQLException {
        if (start == null || end == null || !end.isAfter(start)) {
            throw new IllegalArgumentException("Departure time must be after arrival time.");
        }

        DatabaseConnection.inTransaction(conn -> {
            Reservation existing = reservationDAO.findById(conn, reservationId)
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            if (existing.getReservationStatus() != ReservationStatus.CONFIRMED) {
                throw new IllegalStateException("Only CONFIRMED reservations can be modified.");
            }

            ParkingSlot newSlot = slotDAO.findById(conn, slotId)
                    .orElseThrow(() -> new IllegalArgumentException("Selected slot not found."));
            if (newSlot.getSlotStatus() == SlotStatus.DISABLED) {
                throw new IllegalStateException("Cannot assign a disabled slot.");
            }
            Vehicle v = Vehicle.create(existing.getVehicleType(), existing.getVehicleNumber(),
                    existing.getOwnerName(), existing.getContactNumber());
            if (!v.getCompatibleSlotTypes().contains(newSlot.getSlotType())) {
                throw new IllegalArgumentException("Slot " + newSlot.getSlotNumber() + " is incompatible with "
                        + existing.getVehicleType().getDisplayName());
            }
            if (reservationDAO.hasOverlappingReservation(conn, slotId, start, end, reservationId)) {
                throw new IllegalStateException("Selected slot has an overlapping reservation.");
            }

            if (existing.getSlotId() != slotId) {
                if (!reservationDAO.hasOtherActiveReservationOnSlot(conn, existing.getSlotId(), reservationId)) {
                    ParkingSlot oldSlot = slotDAO.findById(conn, existing.getSlotId()).orElse(null);
                    if (oldSlot != null && oldSlot.getSlotStatus() == SlotStatus.RESERVED) {
                        slotDAO.updateSlotStatus(conn, existing.getSlotId(), SlotStatus.AVAILABLE);
                    }
                }
                if (newSlot.getSlotStatus() == SlotStatus.AVAILABLE) {
                    slotDAO.updateSlotStatus(conn, slotId, SlotStatus.RESERVED);
                }
            }
            reservationDAO.updateScheduleAndSlot(conn, reservationId, slotId, start, end);
            return null;
        });
    }

    public void cancelReservation(long reservationId) throws SQLException {
        DatabaseConnection.inTransaction(conn -> {
            Reservation existing = reservationDAO.findById(conn, reservationId)
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            if (existing.getReservationStatus() != ReservationStatus.CONFIRMED
                    && existing.getReservationStatus() != ReservationStatus.PENDING_APPROVAL) {
                throw new IllegalStateException("Only CONFIRMED or PENDING_APPROVAL reservations can be cancelled.");
            }
            reservationDAO.updateStatus(conn, reservationId, ReservationStatus.CANCELLED);
            if (!reservationDAO.hasOtherActiveReservationOnSlot(conn, existing.getSlotId(), reservationId)) {
                ParkingSlot slot = slotDAO.findById(conn, existing.getSlotId()).orElse(null);
                if (slot != null && slot.getSlotStatus() == SlotStatus.RESERVED) {
                    slotDAO.updateSlotStatus(conn, existing.getSlotId(), SlotStatus.AVAILABLE);
                }
            }
            return null;
        });
    }

    /**
     * Converts a CONFIRMED reservation into an ACTIVE parking record when the vehicle arrives.
     */
    public ParkingTicket checkInReservation(long reservationId) throws SQLException {
        return DatabaseConnection.inTransaction(conn -> {
            Reservation res = reservationDAO.findById(conn, reservationId)
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            if (res.getReservationStatus() != ReservationStatus.CONFIRMED) {
                throw new IllegalStateException("Reservation #" + reservationId + " is " + res.getReservationStatus()
                        + " and cannot be checked in.");
            }
            if (transactionDAO.hasActiveRecordForVehicle(conn, res.getVehicleId())) {
                throw new IllegalStateException("Vehicle " + res.getVehicleNumber() + " already has an active parking record.");
            }

            ParkingSlot slot = slotDAO.findById(conn, res.getSlotId())
                    .orElseThrow(() -> new IllegalStateException("Reserved slot not found."));
            if (slot.getSlotStatus() == SlotStatus.OCCUPIED || slot.getSlotStatus() == SlotStatus.DISABLED) {
                throw new IllegalStateException("Reserved slot " + slot.getSlotNumber() + " is currently " + slot.getSlotStatus());
            }

            LocalDateTime now = LocalDateTime.now();
            String ticketId = ParkingManager.generateTicketId("TKT");
            slotDAO.updateSlotStatus(conn, slot.getSlotId(), SlotStatus.OCCUPIED);
            transactionDAO.createActiveRecord(conn, res.getVehicleId(), slot.getSlotId(), ticketId, now);
            reservationDAO.updateStatus(conn, reservationId, ReservationStatus.ACTIVE);

            String payload = qrCodeService.buildSafePayload(ticketId, res.getVehicleNumber(), slot.getSlotNumber());
            ParkingTicket ticket = new ParkingTicket();
            ticket.setTicketId(ticketId);
            ticket.setVehicleNumber(res.getVehicleNumber());
            ticket.setVehicleType(res.getVehicleType());
            ticket.setSlotNumber(slot.getSlotNumber());
            ticket.setEntryTime(now);
            ticket.setQrPayload(payload);
            ticket.setQrImage(qrCodeService.generateQrImage(payload, 220));
            return ticket;
        });
    }

    /**
     * Expires all CONFIRMED reservations whose start time + configurable grace period has elapsed.
     */
    public int expireOverdueReservations(LocalDateTime referenceTime) throws SQLException {
        int graceMinutes = settingsDAO.getInt("reservation_grace_minutes", 30);
        LocalDateTime cutoff = (referenceTime == null ? LocalDateTime.now() : referenceTime).minusMinutes(graceMinutes);

        List<Reservation> expired = DatabaseConnection.inTransaction(conn -> {
            List<Reservation> overdue = reservationDAO.findOverdueConfirmed(conn, cutoff);
            for (Reservation res : overdue) {
                reservationDAO.updateStatus(conn, res.getReservationId(), ReservationStatus.EXPIRED);
                if (!reservationDAO.hasOtherActiveReservationOnSlot(conn, res.getSlotId(), res.getReservationId())) {
                    ParkingSlot slot = slotDAO.findById(conn, res.getSlotId()).orElse(null);
                    if (slot != null && slot.getSlotStatus() == SlotStatus.RESERVED) {
                        slotDAO.updateSlotStatus(conn, res.getSlotId(), SlotStatus.AVAILABLE);
                    }
                }
            }
            return overdue;
        });

        for (Reservation res : expired) {
            notificationDAO.createIfNotDuplicate(
                    "Reservation #" + res.getReservationId() + " for " + res.getVehicleNumber()
                            + " (Slot " + res.getSlotNumber() + ") expired after " + graceMinutes + "m grace period.",
                    NotificationType.WARNING,
                    "RES_EXP_" + res.getReservationId(),
                    1440
            );
        }
        return expired.size();
    }

    public List<Reservation> listAllReservations() throws SQLException {
        return reservationDAO.listAll();
    }

    public List<ParkingSlot> findSlotsForCategory(SlotType category) throws SQLException {
        return slotDAO.findAvailableByTypes(List.of(category));
    }
}
