package com.parking.service;

import com.parking.dao.EmployeeDAO;
import com.parking.dao.EvChargingDAO;
import com.parking.dao.ParkingSlotDAO;
import com.parking.dao.PaymentDAO;
import com.parking.dao.SettingsDAO;
import com.parking.dao.TransactionDAO;
import com.parking.dao.VehicleDAO;
import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.ChargingStatus;
import com.parking.model.DomainEnums.PaymentMethod;
import com.parking.model.DomainEnums.PaymentStatus;
import com.parking.model.DomainEnums.RecordStatus;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.EvChargingSession;
import com.parking.model.ParkingRate;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingSlot;
import com.parking.model.ParkingTicket;
import com.parking.model.Payment;
import com.parking.model.Vehicle;
import com.parking.util.ValidationUtil;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Central business service orchestrating vehicle entry, slot allocation, exit billing,
 * demonstration payments, and lost-ticket recovery inside atomic JDBC transactions.
 */
public class ParkingManager {

    public interface SlotAllocator {
        Optional<ParkingSlot> allocate(java.sql.Connection conn, Vehicle vehicle, SlotType preferredOverride) throws SQLException;
    }

    public interface PaymentProcessor {
        Payment process(long recordId, LocalDateTime exitTime, PaymentMethod method, boolean simulateFailure) throws SQLException;
    }

    public static class ExitBreakdown {
        private final long durationMinutes;
        private final BigDecimal baseParkingFee;
        private final BigDecimal evChargingFee;
        private final BigDecimal evEnergyKwh;
        private final BigDecimal lostTicketFee;
        private final BigDecimal totalPayable;

        public ExitBreakdown(long durationMinutes, BigDecimal baseParkingFee, BigDecimal evChargingFee,
                             BigDecimal evEnergyKwh, BigDecimal lostTicketFee, BigDecimal totalPayable) {
            this.durationMinutes = durationMinutes;
            this.baseParkingFee = baseParkingFee;
            this.evChargingFee = evChargingFee;
            this.evEnergyKwh = evEnergyKwh;
            this.lostTicketFee = lostTicketFee;
            this.totalPayable = totalPayable;
        }

        public long getDurationMinutes() { return durationMinutes; }
        public BigDecimal getBaseParkingFee() { return baseParkingFee; }
        public BigDecimal getEvChargingFee() { return evChargingFee; }
        public BigDecimal getEvEnergyKwh() { return evEnergyKwh; }
        public BigDecimal getLostTicketFee() { return lostTicketFee; }
        public BigDecimal getTotalPayable() { return totalPayable; }
    }

    private static final DateTimeFormatter COMPACT_FMT = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final VehicleDAO vehicleDAO;
    private final ParkingSlotDAO slotDAO;
    private final TransactionDAO transactionDAO;
    private final PaymentDAO paymentDAO;
    private final EvChargingDAO evChargingDAO;
    private final EmployeeDAO employeeDAO;
    private final SettingsDAO settingsDAO;
    private final ParkingFeeCalculator feeCalculator;
    private final QRCodeService qrCodeService;
    private final NotificationService notificationService;
    private final SlotAllocator slotAllocator;

    public ParkingManager() {
        this.vehicleDAO = new VehicleDAO();
        this.slotDAO = new ParkingSlotDAO();
        this.transactionDAO = new TransactionDAO();
        this.paymentDAO = new PaymentDAO();
        this.evChargingDAO = new EvChargingDAO();
        this.employeeDAO = new EmployeeDAO();
        this.settingsDAO = new SettingsDAO();
        this.feeCalculator = new ParkingFeeCalculator(this.transactionDAO);
        this.qrCodeService = new QRCodeService();
        this.notificationService = new NotificationService();
        this.slotAllocator = (conn, vehicle, preferredOverride) -> {
            List<SlotType> compatible = vehicle.getCompatibleSlotTypes();
            if (preferredOverride != null) {
                if (!compatible.contains(preferredOverride)) {
                    throw new IllegalArgumentException("Slot type " + preferredOverride.getDisplayName()
                            + " is incompatible with " + vehicle.getVehicleType().getDisplayName() + ".");
                }
                return slotDAO.lockFirstAvailableCompatibleSlot(conn, List.of(preferredOverride));
            }
            return slotDAO.lockFirstAvailableCompatibleSlot(conn, compatible);
        };
    }

    public ParkingTicket registerVehicleEntry(Vehicle vehicle, SlotType preferredSlotType, LocalDateTime entryTime)
            throws SQLException {
        return registerVehicleEntry(vehicle, preferredSlotType, entryTime, null, null, null);
    }

    /**
     * Registers a vehicle entry, allocates a compatible slot, creates a parking record with
     * configured or per-registration custom tariff details, and returns a QR parking ticket.
     */
    public ParkingTicket registerVehicleEntry(Vehicle vehicle, SlotType preferredSlotType, LocalDateTime entryTime,
                                              Integer customBlockMinutes, BigDecimal customFirstRate,
                                              BigDecimal customAdditionalRate)
            throws SQLException {
        validateVehicleInput(vehicle);
        LocalDateTime effectiveEntry = entryTime == null ? LocalDateTime.now() : entryTime;
        if (customBlockMinutes != null && customBlockMinutes <= 0) {
            throw new IllegalArgumentException("Tariff time block (minutes) must be greater than 0.");
        }
        if ((customFirstRate != null && customFirstRate.signum() < 0)
                || (customAdditionalRate != null && customAdditionalRate.signum() < 0)) {
            throw new IllegalArgumentException("Tariff amounts cannot be negative.");
        }

        ParkingRate defaultRate = transactionDAO.getRateForType(vehicle.getVehicleType())
                .orElse(new ParkingRate(vehicle.getVehicleType(), 60, new BigDecimal("20.00"), new BigDecimal("10.00")));
        int effectiveBlock = customBlockMinutes != null ? customBlockMinutes : defaultRate.getBlockMinutes();
        BigDecimal effectiveFirst = customFirstRate != null ? customFirstRate : defaultRate.getFirstHourRate();
        BigDecimal effectiveAdditional = customAdditionalRate != null ? customAdditionalRate : defaultRate.getAdditionalHourRate();

        ParkingTicket ticket = DatabaseConnection.inTransaction(conn -> {
            Vehicle savedVehicle = vehicleDAO.upsert(conn, vehicle);
            if (transactionDAO.hasActiveRecordForVehicle(conn, savedVehicle.getVehicleId())) {
                throw new IllegalStateException("Vehicle " + savedVehicle.getVehicleNumber()
                        + " is already parked inside the facility.");
            }

            ParkingSlot slot = slotAllocator.allocate(conn, savedVehicle, preferredSlotType)
                    .orElseThrow(() -> new IllegalStateException(
                            "Parking is full for " + savedVehicle.getVehicleType().getDisplayName()
                                    + ". No compatible slots are currently available."));

            slotDAO.updateSlotStatus(conn, slot.getSlotId(), SlotStatus.OCCUPIED);

            String ticketId = generateTicketId("TKT");
            transactionDAO.createActiveRecord(conn, savedVehicle.getVehicleId(), slot.getSlotId(), ticketId,
                    effectiveEntry, effectiveBlock, effectiveFirst, effectiveAdditional);

            if (savedVehicle.requiresChargingPoint() && slot.isEvSlot()) {
                evChargingDAO.startSession(conn, savedVehicle.getVehicleId(), slot.getSlotId(), effectiveEntry);
            }

            String payload = qrCodeService.buildSafePayload(ticketId, savedVehicle.getVehicleNumber(), slot.getSlotNumber());
            ParkingTicket t = new ParkingTicket();
            t.setTicketId(ticketId);
            t.setVehicleNumber(savedVehicle.getVehicleNumber());
            t.setVehicleType(savedVehicle.getVehicleType());
            t.setSlotNumber(slot.getSlotNumber());
            t.setEntryTime(effectiveEntry);
            t.setQrPayload(payload);
            t.setQrImage(qrCodeService.generateQrImage(payload, 220));
            return t;
        });

        try {
            employeeDAO.insertAuditLog(
                    AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "VEHICLE_ENTRY",
                    "Registered " + ticket.getVehicleNumber() + " at slot " + ticket.getSlotNumber()
                            + " (Ticket " + ticket.getTicketId() + ")"
            );
        } catch (SQLException ignored) {
        }
        notificationService.evaluateSmartAlerts();
        return ticket;
    }

    /**
     * Searches for an active parking record by Vehicle Registration Number, Ticket ID, or QR payload.
     */
    public ParkingRecord findActiveRecordForExit(String searchInput) throws SQLException {
        if (searchInput == null || searchInput.isBlank()) {
            throw new IllegalArgumentException("Enter a vehicle registration number, ticket ID, or QR code payload.");
        }
        String trimmed = searchInput.trim();
        if (trimmed.startsWith("SPLMS|") || trimmed.startsWith("TKT-") || trimmed.startsWith("RPL-")) {
            String ticketId = qrCodeService.extractTicketId(trimmed);
            ParkingRecord record = transactionDAO.findByTicketId(ticketId)
                    .orElseThrow(() -> new IllegalArgumentException("No parking record found for ticket: " + ticketId));
            if (record.getRecordStatus() != RecordStatus.ACTIVE) {
                throw new IllegalStateException("Ticket " + ticketId + " has already been processed ("
                        + record.getRecordStatus() + "). Duplicate ticket exit is rejected.");
            }
            return record;
        }

        String normalizedVeh = ValidationUtil.normalizeVehicleNumber(trimmed);
        return transactionDAO.findActiveByVehicleNumber(normalizedVeh)
                .orElseThrow(() -> new IllegalArgumentException("No active parked vehicle found for: " + normalizedVeh));
    }

    public ExitBreakdown calculateExitBreakdown(ParkingRecord record, LocalDateTime exitTime) throws SQLException {
        LocalDateTime effectiveExit = exitTime == null ? LocalDateTime.now() : exitTime;
        long durationMinutes = feeCalculator.calculateDurationMinutes(record.getEntryTime(), effectiveExit);
        BigDecimal baseFee = feeCalculator.calculateFeeForRecord(record, effectiveExit);

        BigDecimal evFee = BigDecimal.ZERO.setScale(2);
        BigDecimal evKwh = BigDecimal.ZERO.setScale(2);
        try (var conn = DatabaseConnection.getConnection()) {
            Optional<EvChargingSession> evSession = evChargingDAO.findActiveByVehicleId(conn, record.getVehicleId());
            if (evSession.isPresent()) {
                long chargeMinutes = Math.max(0L, Duration.between(evSession.get().getChargingStart(), effectiveExit).toMinutes());
                BigDecimal evHourlyRate = settingsDAO.getDecimal("ev_charging_hourly_rate", new BigDecimal("40.00"));
                evKwh = feeCalculator.calculateSimulatedEnergyKwh(chargeMinutes);
                evFee = feeCalculator.calculateEvChargingFee(chargeMinutes, evHourlyRate);
            }
        }

        BigDecimal lostFee = record.isLostTicket() && record.getLostTicketFee() != null
                ? record.getLostTicketFee()
                : BigDecimal.ZERO.setScale(2);
        BigDecimal total = baseFee.add(evFee).add(lostFee);
        return new ExitBreakdown(durationMinutes, baseFee, evFee, evKwh, lostFee, total);
    }

    /**
     * Completes payment (demonstration mode), marks the parking record COMPLETED,
     * completes EV charging if active, and releases the slot atomically.
     */
    public Payment completeVehicleExit(long recordId, LocalDateTime exitTime, PaymentMethod method, boolean simulateFailure)
            throws SQLException {
        if (method == null) {
            throw new IllegalArgumentException("Payment method is required.");
        }
        LocalDateTime effectiveExit = exitTime == null ? LocalDateTime.now() : exitTime;

        if (simulateFailure) {
            ParkingRecord activeRec = transactionDAO.findById(recordId)
                    .orElseThrow(() -> new IllegalArgumentException("Parking record not found."));
            ExitBreakdown breakdown = calculateExitBreakdown(activeRec, effectiveExit);

            DatabaseConnection.inTransaction(conn -> {
                Payment failed = new Payment();
                failed.setRecordId(recordId);
                failed.setReceiptNumber("FAIL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
                failed.setAmount(breakdown.getTotalPayable());
                failed.setPaymentMethod(method);
                failed.setPaymentStatus(PaymentStatus.FAILED);
                failed.setPaymentTime(effectiveExit);
                failed.setTransactionRef("DEMO-FAIL-" + System.currentTimeMillis());
                paymentDAO.insertPayment(conn, failed);
                return failed;
            });

            notificationService.recordPaymentFailureAlert(activeRec.getVehicleNumber(),
                    "Demonstration payment declined (" + method.getDisplayName() + ")");
            throw new IllegalStateException("Demonstration payment failed. Slot "
                    + activeRec.getSlotNumber() + " remains OCCUPIED until payment succeeds.");
        }

        Payment completedPayment = DatabaseConnection.inTransaction(conn -> {
            ParkingRecord record = transactionDAO.findById(conn, recordId)
                    .orElseThrow(() -> new IllegalArgumentException("Parking record not found."));
            if (record.getRecordStatus() != RecordStatus.ACTIVE) {
                throw new IllegalStateException("Parking record is already " + record.getRecordStatus() + ".");
            }
            if (paymentDAO.hasSuccessfulPayment(conn, recordId)) {
                throw new IllegalStateException("Payment has already been completed for this parking record.");
            }

            long durationMinutes = feeCalculator.calculateDurationMinutes(record.getEntryTime(), effectiveExit);
            BigDecimal baseFee = feeCalculator.calculateFeeForRecord(record, effectiveExit);

            BigDecimal evFee = BigDecimal.ZERO.setScale(2);
            BigDecimal evKwh = BigDecimal.ZERO.setScale(2);
            Optional<EvChargingSession> evOpt = evChargingDAO.findActiveByVehicleId(conn, record.getVehicleId());
            if (evOpt.isPresent()) {
                long chargeMinutes = Math.max(0L, Duration.between(evOpt.get().getChargingStart(), effectiveExit).toMinutes());
                BigDecimal evHourlyRate = settingsDAO.getDecimal("ev_charging_hourly_rate", new BigDecimal("40.00"));
                evKwh = feeCalculator.calculateSimulatedEnergyKwh(chargeMinutes);
                evFee = feeCalculator.calculateEvChargingFee(chargeMinutes, evHourlyRate);
                evChargingDAO.finishActiveSessionsForVehicle(
                        conn, record.getVehicleId(), effectiveExit, evKwh, evFee, ChargingStatus.COMPLETED);
            }

            BigDecimal lostFee = record.isLostTicket() && record.getLostTicketFee() != null
                    ? record.getLostTicketFee()
                    : BigDecimal.ZERO.setScale(2);
            BigDecimal totalPayable = baseFee.add(evFee).add(lostFee);

            transactionDAO.markRecordCompleted(conn, recordId, effectiveExit, durationMinutes, totalPayable);

            Payment payment = new Payment();
            payment.setRecordId(recordId);
            payment.setReceiptNumber(generateReceiptNumber());
            payment.setAmount(totalPayable);
            payment.setPaymentMethod(method);
            payment.setPaymentStatus(PaymentStatus.SUCCESS);
            payment.setPaymentTime(effectiveExit);
            payment.setTransactionRef("DEMO-TXN-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase());
            payment.setVehicleNumber(record.getVehicleNumber());
            payment.setVehicleType(record.getVehicleType());
            payment.setSlotNumber(record.getSlotNumber());
            payment.setEntryTime(record.getEntryTime());
            payment.setExitTime(effectiveExit);
            payment.setParkingDurationMinutes(durationMinutes);

            paymentDAO.insertPayment(conn, payment);
            slotDAO.updateSlotStatus(conn, record.getSlotId(), SlotStatus.AVAILABLE);
            return payment;
        });

        try {
            employeeDAO.insertAuditLog(
                    AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "VEHICLE_EXIT",
                    "Exit completed for " + completedPayment.getVehicleNumber()
                            + ", Receipt " + completedPayment.getReceiptNumber()
                            + ", Amount INR " + completedPayment.getAmount()
            );
        } catch (SQLException ignored) {
        }
        notificationService.evaluateSmartAlerts();
        return completedPayment;
    }

    /**
     * Verifies owner and contact details before issuing a replacement ticket and applying lost-ticket charges.
     */
    public ParkingTicket recoverLostTicket(String vehicleNumber, String ownerNameVerification, String contactVerification)
            throws SQLException {
        String normalizedVeh = ValidationUtil.normalizeVehicleNumber(vehicleNumber);
        if (!ValidationUtil.isValidVehicleNumber(normalizedVeh)) {
            throw new IllegalArgumentException("Please enter a valid vehicle registration number.");
        }
        if (ownerNameVerification == null || ownerNameVerification.isBlank()
                || contactVerification == null || contactVerification.isBlank()) {
            throw new IllegalArgumentException("Owner name and registered contact number are required for verification.");
        }

        ParkingRecord active = transactionDAO.findActiveByVehicleNumber(normalizedVeh)
                .orElseThrow(() -> new IllegalArgumentException("No active parking record found for " + normalizedVeh));

        String normalizedContact = ValidationUtil.normalizeContactNumber(contactVerification);
        boolean ownerMatches = active.getOwnerName().trim().equalsIgnoreCase(ownerNameVerification.trim());
        boolean contactMatches = active.getContactNumber().trim().equals(normalizedContact);
        if (!ownerMatches || !contactMatches) {
            throw new SecurityException("Vehicle ownership verification failed. Owner name and contact number must match entry records.");
        }

        BigDecimal lostFee = settingsDAO.getDecimal("lost_ticket_fee", new BigDecimal("100.00"));
        String replacementId = generateTicketId("RPL");

        DatabaseConnection.inTransaction(conn -> {
            transactionDAO.recordLostTicketReplacement(conn, active.getRecordId(), replacementId, lostFee);
            return null;
        });

        try {
            employeeDAO.insertAuditLog(
                    AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "LOST_TICKET_RECOVERY",
                    "Issued replacement ticket " + replacementId + " for " + normalizedVeh
                            + " (Lost fee INR " + lostFee + ")"
            );
        } catch (SQLException ignored) {
        }

        String payload = qrCodeService.buildSafePayload(replacementId, active.getVehicleNumber(), active.getSlotNumber());
        ParkingTicket replacementTicket = new ParkingTicket();
        replacementTicket.setTicketId(replacementId);
        replacementTicket.setVehicleNumber(active.getVehicleNumber());
        replacementTicket.setVehicleType(active.getVehicleType());
        replacementTicket.setSlotNumber(active.getSlotNumber());
        replacementTicket.setEntryTime(active.getEntryTime());
        replacementTicket.setQrPayload(payload);
        replacementTicket.setQrImage(qrCodeService.generateQrImage(payload, 220));
        return replacementTicket;
    }

    private void validateVehicleInput(Vehicle vehicle) {
        if (vehicle == null) {
            throw new IllegalArgumentException("Vehicle details are required.");
        }
        if (!ValidationUtil.isValidVehicleNumber(vehicle.getVehicleNumber())) {
            throw new IllegalArgumentException(
                    "Invalid vehicle registration number (expected 5-14 alphanumeric characters with letters & digits, e.g., TN01AB1234).");
        }
        if (!ValidationUtil.isValidOwnerName(vehicle.getOwnerName())) {
            throw new IllegalArgumentException("Please enter a valid owner name (2-100 letters).");
        }
        if (!ValidationUtil.isValidContactNumber(vehicle.getContactNumber())) {
            throw new IllegalArgumentException("Please enter a valid 10-12 digit contact number.");
        }
    }

    public static String generateTicketId(String prefix) {
        String ts = LocalDateTime.now().format(COMPACT_FMT);
        String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        return prefix + "-" + ts + "-" + suffix;
    }

    public static String generateReceiptNumber() {
        String ts = LocalDateTime.now().format(COMPACT_FMT);
        String suffix = UUID.randomUUID().toString().substring(0, 4).toUpperCase();
        return "RCP-" + ts + "-" + suffix;
    }
}
