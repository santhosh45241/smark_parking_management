package com.parking;

import com.parking.dao.EmployeeDAO;
import com.parking.dao.ParkingSlotDAO;
import com.parking.dao.TransactionDAO;
import com.parking.database.DatabaseConnection;
import com.parking.database.DatabaseInitializer;
import com.parking.model.DashboardStats;
import com.parking.model.DomainEnums.AccountStatus;
import com.parking.model.DomainEnums.PaymentMethod;
import com.parking.model.DomainEnums.PaymentStatus;
import com.parking.model.DomainEnums.ReservationStatus;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.DomainEnums.UserRole;
import com.parking.model.Employee;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingSlot;
import com.parking.model.ParkingTicket;
import com.parking.model.Payment;
import com.parking.model.Reservation;
import com.parking.model.UserSession;
import com.parking.model.Vehicle;
import com.parking.model.VehicleType;
import com.parking.service.AuthenticationService;
import com.parking.service.ParkingManager;
import com.parking.service.ReportService;
import com.parking.service.ReportService.ReportData;
import com.parking.service.ReportService.ReportType;
import com.parking.service.ReservationService;
import com.parking.util.PDFGenerator;
import com.parking.util.PasswordUtil;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Full end-to-end integration test suite against real MySQL 8+ covering all 28 required scenarios.
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class ParkingSystemIntegrationTest {

    private static final String TEST_DB = "parking_management_test";

    private static AuthenticationService authService;
    private static ParkingManager parkingManager;
    private static ReservationService reservationService;
    private static ParkingSlotDAO slotDAO;
    private static TransactionDAO transactionDAO;
    private static EmployeeDAO employeeDAO;
    private static ReportService reportService;

    private static String carTicketId;
    private static long carRecordId;
    private static String carSlotNumber;

    @BeforeAll
    static void setupDatabase() throws Exception {
        System.setProperty("parking.db.name", TEST_DB);
        DatabaseConnection.reloadConfig();
        try (Connection serverConn = DatabaseConnection.getServerConnection();
             Statement stmt = serverConn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS `" + TEST_DB + "`");
        }
        DatabaseInitializer.initialize();

        authService = new AuthenticationService();
        parkingManager = new ParkingManager();
        reservationService = new ReservationService();
        slotDAO = new ParkingSlotDAO();
        transactionDAO = new TransactionDAO();
        employeeDAO = new EmployeeDAO();
        reportService = new ReportService();
    }

    @AfterAll
    static void teardownDatabase() throws Exception {
        try (Connection serverConn = DatabaseConnection.getServerConnection();
             Statement stmt = serverConn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS `" + TEST_DB + "`");
        }
        System.clearProperty("parking.db.name");
        DatabaseConnection.reloadConfig();
    }

    @Test
    @Order(1)
    void testAuthenticationAndRbacScenarios() throws Exception {
        // 3. Invalid login
        assertThrows(SecurityException.class, () -> authService.login("admin", "wrongpass"));
        assertThrows(SecurityException.class, () -> authService.login("nonexistent", "admin123"));

        // 2. Operator login + 28. Unauthorized access prevention
        UserSession opSession = authService.login("operator", "operator123");
        assertEquals(UserRole.OPERATOR, opSession.getRole());
        assertThrows(SecurityException.class, AuthenticationService::requireAdmin);
        authService.logout();

        // 1. Admin login
        UserSession adminSession = authService.login("admin", "admin123");
        assertTrue(adminSession.isAdmin());
        assertDoesNotThrow(AuthenticationService::requireAdmin);
    }

    @Test
    @Order(2)
    void testVehicleEntrySlotAllocationDuplicateAndFullLot() throws Exception {
        // 4 & 6 & 14. Vehicle registration + auto slot allocation + QR ticket generation
        Vehicle car = Vehicle.create(VehicleType.CAR, "TN01AB1234", "Karthik Kumar", "9876543210");
        LocalDateTime entryTime = LocalDateTime.now().minusMinutes(141); // 2h 21m ago -> ₹70
        ParkingTicket ticket = parkingManager.registerVehicleEntry(car, SlotType.CAR, entryTime);
        assertNotNull(ticket.getTicketId());
        assertNotNull(ticket.getQrImage());
        assertTrue(ticket.getSlotNumber().startsWith("CAR-"));
        carTicketId = ticket.getTicketId();
        carSlotNumber = ticket.getSlotNumber();

        // 5. Duplicate vehicle registration prevented
        assertThrows(IllegalStateException.class, () ->
                parkingManager.registerVehicleEntry(
                        Vehicle.create(VehicleType.CAR, "TN01AB1234", "Karthik Kumar", "9876543210"),
                        SlotType.CAR, LocalDateTime.now()));

        // 8. Parking slot availability updated
        DashboardStats stats = transactionDAO.getDashboardStats();
        assertEquals(1, stats.getOccupiedSlots());
        assertEquals(35, stats.getAvailableSlots());

        // 7. Full parking lot handling for BUS (4 slots total)
        for (int i = 1; i <= 4; i++) {
            Vehicle bus = Vehicle.create(VehicleType.BUS, "TN99BUS00" + i, "Metro Transit", "987650000" + i);
            ParkingTicket bt = parkingManager.registerVehicleEntry(bus, null, LocalDateTime.now());
            assertTrue(bt.getSlotNumber().startsWith("BUS-"));
        }
        assertThrows(IllegalStateException.class, () ->
                parkingManager.registerVehicleEntry(
                        Vehicle.create(VehicleType.BUS, "TN99BUS999", "Extra Bus", "9876500099"),
                        null, LocalDateTime.now()));
    }

    @Test
    @Order(3)
    void testQrRetrievalLostTicketPaymentFailureAndExitFlow(@TempDir Path tempDir) throws Exception {
        // 15. QR ticket retrieval
        ParkingRecord activeCar = parkingManager.findActiveRecordForExit("SPLMS|TKT:" + carTicketId + "|VEH:TN01AB1234|SLOT:" + carSlotNumber);
        assertEquals("TN01AB1234", activeCar.getVehicleNumber());
        carRecordId = activeCar.getRecordId();

        // 10 & 11. Duration & Fee calculation (2h 20m -> ₹70.00)
        ParkingManager.ExitBreakdown breakdown = parkingManager.calculateExitBreakdown(activeCar, LocalDateTime.now());
        assertTrue(breakdown.getDurationMinutes() >= 140);
        assertEquals(new BigDecimal("70.00"), breakdown.getBaseParkingFee());

        // 13. Payment failure keeps slot OCCUPIED
        assertThrows(IllegalStateException.class, () ->
                parkingManager.completeVehicleExit(carRecordId, LocalDateTime.now(), PaymentMethod.UPI, true));
        ParkingRecord stillActive = transactionDAO.findById(carRecordId).orElseThrow();
        assertEquals(com.parking.model.DomainEnums.RecordStatus.ACTIVE, stillActive.getRecordStatus());

        // 27. Lost ticket recovery requires verification and cannot be bypassed
        assertThrows(SecurityException.class, () ->
                parkingManager.recoverLostTicket("TN01AB1234", "Wrong Owner", "9999999999"));
        ParkingTicket replacement = parkingManager.recoverLostTicket("TN01AB1234", "Karthik Kumar", "9876543210");
        assertTrue(replacement.getTicketId().startsWith("RPL-"));

        // 9 & 12. Vehicle exit + payment confirmation + slot release (70 + 100 lost fee = 170)
        Payment payment = parkingManager.completeVehicleExit(carRecordId, LocalDateTime.now(), PaymentMethod.CARD, false);
        assertEquals(PaymentStatus.SUCCESS, payment.getPaymentStatus());
        assertEquals(new BigDecimal("170.00"), payment.getAmount());

        // 16. Duplicate ticket processing rejected
        assertThrows(IllegalStateException.class, () ->
                parkingManager.findActiveRecordForExit(carTicketId));
        assertThrows(IllegalStateException.class, () ->
                parkingManager.findActiveRecordForExit(replacement.getTicketId()));

        // Verify slot released back to AVAILABLE
        ParkingSlot releasedSlot = slotDAO.findAllWithDetails().stream()
                .filter(s -> s.getSlotNumber().equals(carSlotNumber))
                .findFirst().orElseThrow();
        assertEquals(SlotStatus.AVAILABLE, releasedSlot.getSlotStatus());

        // 24. PDF receipt & ticket generation
        File receiptPdf = tempDir.resolve("receipt.pdf").toFile();
        PDFGenerator.generateReceiptPdf(payment, receiptPdf);
        assertTrue(receiptPdf.exists() && receiptPdf.length() > 500);
    }

    @Test
    @Order(4)
    void testEvParkingAndReservations() throws Exception {
        // 20. EV parking registration + exit charging fee
        Vehicle ev = Vehicle.create(VehicleType.ELECTRIC_VEHICLE, "KA01EV2026", "Priya Nair", "9845012345");
        ParkingTicket evTicket = parkingManager.registerVehicleEntry(ev, SlotType.EV, LocalDateTime.now().minusMinutes(65));
        assertTrue(evTicket.getSlotNumber().startsWith("EV-"));
        ParkingRecord evRec = parkingManager.findActiveRecordForExit(evTicket.getTicketId());
        Payment evPayment = parkingManager.completeVehicleExit(evRec.getRecordId(), LocalDateTime.now(), PaymentMethod.UPI, false);
        assertEquals(PaymentStatus.SUCCESS, evPayment.getPaymentStatus());
        // EV: 20 + 10 = 30 parking + 2h * 40 EV charging = 80 -> 110.00
        assertEquals(new BigDecimal("110.00"), evPayment.getAmount());

        // 17 & 19. Advance reservation + conflict prevention
        List<ParkingSlot> availCars = slotDAO.findAvailableByTypes(List.of(SlotType.CAR));
        assertFalse(availCars.isEmpty());
        long targetSlotId = availCars.get(0).getSlotId();

        LocalDateTime start = LocalDateTime.now().plusHours(1);
        LocalDateTime end = LocalDateTime.now().plusHours(3);
        Reservation r1 = reservationService.createReservation(
                Vehicle.create(VehicleType.CAR, "KL07RES100", "Arjun", "9895011223"),
                targetSlotId, start, end);
        assertEquals(ReservationStatus.CONFIRMED, r1.getReservationStatus());

        assertThrows(IllegalStateException.class, () ->
                reservationService.createReservation(
                        Vehicle.create(VehicleType.CAR, "KL07RES200", "Meera", "9895011224"),
                        targetSlotId, start.plusMinutes(30), end.plusMinutes(30)));

        // 18. Reservation expiry
        long secondSlotId = availCars.get(1).getSlotId();
        Reservation overdue = reservationService.createReservation(
                Vehicle.create(VehicleType.CAR, "KL07EXP999", "Suresh", "9895011225"),
                secondSlotId, LocalDateTime.now().minusHours(2), LocalDateTime.now().minusHours(1));
        int expiredCount = reservationService.expireOverdueReservations(LocalDateTime.now());
        assertTrue(expiredCount >= 1);
        Reservation refreshedOverdue = reservationService.listAllReservations().stream()
                .filter(r -> r.getReservationId() == overdue.getReservationId())
                .findFirst().orElseThrow();
        assertEquals(ReservationStatus.EXPIRED, refreshedOverdue.getReservationStatus());
    }

    @Test
    @Order(5)
    void testHistoryReportsExportsEmployeesAndPersistence(@TempDir Path tempDir) throws Exception {
        // 21 & 22 & 25. History & Revenue analytics persisted across fresh DAO instances
        TransactionDAO freshDao = new TransactionDAO();
        List<ParkingRecord> history = freshDao.searchHistory("TN01AB1234", null, null, VehicleType.CAR, PaymentStatus.SUCCESS);
        assertEquals(1, history.size());

        DashboardStats stats = freshDao.getDashboardStats();
        assertTrue(stats.getTodayRevenue().compareTo(new BigDecimal("280.00")) >= 0);

        // 23 & 24. Reports, CSV, Excel, PDF export
        ReportData revReport = reportService.generateReport(ReportType.REVENUE);
        assertFalse(revReport.getRows().isEmpty());
        File csvFile = tempDir.resolve("revenue.csv").toFile();
        File xlsxFile = tempDir.resolve("revenue.xlsx").toFile();
        File pdfFile = tempDir.resolve("revenue.pdf").toFile();
        reportService.exportCsv(revReport, csvFile);
        reportService.exportExcel(revReport, xlsxFile);
        reportService.exportPdf(revReport, pdfFile);
        assertTrue(csvFile.exists() && csvFile.length() > 10);
        assertTrue(xlsxFile.exists() && xlsxFile.length() > 1000);
        assertTrue(pdfFile.exists() && pdfFile.length() > 500);

        // 26. Employee management (create, edit, reset password, deactivate)
        Employee emp = new Employee();
        emp.setEmployeeName("Deepak Sharma");
        emp.setUsername("deepak_op");
        emp.setPasswordHash(PasswordUtil.hashPassword("deepak123"));
        emp.setRole(UserRole.OPERATOR);
        emp.setContactNumber("9811223344");
        emp.setAccountStatus(AccountStatus.ACTIVE);
        Employee created = employeeDAO.createEmployee(emp);
        assertTrue(created.getEmployeeId() > 0);

        UserSession newOpSession = authService.login("deepak_op", "deepak123");
        assertEquals("deepak_op", newOpSession.getUsername());
        authService.logout();

        employeeDAO.deactivateEmployee(created.getEmployeeId());
        assertThrows(SecurityException.class, () -> authService.login("deepak_op", "deepak123"));
    }

    @Test
    @Order(6)
    void testCustomPerRegistrationTariffAndTimeBlockFromEntryToExit() throws Exception {
        LocalDateTime regTime = LocalDateTime.now().minusMinutes(75);
        Vehicle customCar = Vehicle.create(VehicleType.CAR, "TN10CUST99", "Vikram", "9876540001");
        // Custom: 30-min block, ₹50 first 30m, ₹25 per extra 30m; 75m = 50 + 2*25 = ₹100.00
        ParkingTicket ticket = parkingManager.registerVehicleEntry(
                customCar, SlotType.CAR, regTime, 30, new BigDecimal("50.00"), new BigDecimal("25.00"));
        ParkingRecord rec = parkingManager.findActiveRecordForExit(ticket.getTicketId());
        assertEquals(30, rec.getRateBlockMinutes());
        assertEquals(new BigDecimal("50.00"), rec.getAppliedFirstRate());
        assertEquals(new BigDecimal("25.00"), rec.getAppliedAdditionalRate());

        Payment paid = parkingManager.completeVehicleExit(
                rec.getRecordId(), regTime.plusMinutes(75), PaymentMethod.CASH, false);
        assertEquals(new BigDecimal("100.00"), paid.getAmount());
    }

    @Test
    @Order(7)
    void testReservationAdminApprovalWorkflow() throws Exception {
        // Ensure admin starts cleanly
        authService.login("admin", "admin123");
        List<ParkingSlot> availCars = slotDAO.findAvailableByTypes(List.of(SlotType.CAR));
        assertTrue(availCars.size() >= 2);
        long slotA = availCars.get(0).getSlotId();
        long slotB = availCars.get(1).getSlotId();

        // Operator submits a reservation request -> PENDING_APPROVAL, slot stays AVAILABLE
        authService.login("operator", "operator123");
        Reservation pendingReq = reservationService.createReservation(
                Vehicle.create(VehicleType.CAR, "TN07REQ11", "Karthik", "9876501122"),
                slotA, LocalDateTime.now().plusHours(2), LocalDateTime.now().plusHours(4), true);
        assertEquals(ReservationStatus.PENDING_APPROVAL, pendingReq.getReservationStatus());
        assertEquals(SlotStatus.AVAILABLE, slotDAO.findById(slotA).orElseThrow().getSlotStatus());

        // Operator cannot approve or reject
        assertThrows(SecurityException.class, () -> reservationService.approveReservation(pendingReq.getReservationId()));
        assertThrows(SecurityException.class, () -> reservationService.rejectReservation(pendingReq.getReservationId()));

        // Admin approves -> CONFIRMED and slot becomes RESERVED
        authService.login("admin", "admin123");
        reservationService.approveReservation(pendingReq.getReservationId());
        Reservation approved = reservationService.listAllReservations().stream()
                .filter(r -> r.getReservationId() == pendingReq.getReservationId())
                .findFirst().orElseThrow();
        assertEquals(ReservationStatus.CONFIRMED, approved.getReservationStatus());
        assertEquals(SlotStatus.RESERVED, slotDAO.findById(slotA).orElseThrow().getSlotStatus());

        // Admin rejects another pending request -> REJECTED and slot remains AVAILABLE
        Reservation toReject = reservationService.createReservation(
                Vehicle.create(VehicleType.CAR, "TN07REJ22", "Priya", "9876502233"),
                slotB, LocalDateTime.now().plusHours(2), LocalDateTime.now().plusHours(4), true);
        assertEquals(ReservationStatus.PENDING_APPROVAL, toReject.getReservationStatus());
        reservationService.rejectReservation(toReject.getReservationId());
        Reservation afterReject = reservationService.listAllReservations().stream()
                .filter(r -> r.getReservationId() == toReject.getReservationId())
                .findFirst().orElseThrow();
        assertEquals(ReservationStatus.REJECTED, afterReject.getReservationStatus());
        assertEquals(SlotStatus.AVAILABLE, slotDAO.findById(slotB).orElseThrow().getSlotStatus());
    }
}
