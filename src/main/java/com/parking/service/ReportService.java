package com.parking.service;

import com.parking.dao.EvChargingDAO;
import com.parking.dao.ParkingSlotDAO;
import com.parking.dao.PaymentDAO;
import com.parking.dao.ReservationDAO;
import com.parking.dao.TransactionDAO;
import com.parking.model.EvChargingSession;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingSlot;
import com.parking.model.Payment;
import com.parking.model.Reservation;
import com.parking.model.VehicleType;
import com.parking.util.ExcelExporter;
import com.parking.util.PDFGenerator;

import java.io.BufferedWriter;
import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Generates analytical reports from live MySQL records and exports them to CSV, Excel, and PDF.
 */
public class ReportService {

    public enum ReportType {
        DAILY_PARKING("Daily Parking Report"),
        MONTHLY_PARKING("Monthly Parking Report"),
        REVENUE("Revenue Report"),
        VEHICLE_CATEGORY("Vehicle Category Report"),
        PARKING_OCCUPANCY("Parking Occupancy Report"),
        RESERVATION("Reservation Report"),
        PAYMENT("Payment Report"),
        EV_PARKING("EV Parking Report");

        private final String title;

        ReportType(String title) {
            this.title = title;
        }

        public String getTitle() {
            return title;
        }

        @Override
        public String toString() {
            return title;
        }
    }

    public static class ReportData {
        private final String title;
        private final List<String> headers;
        private final List<List<String>> rows;

        public ReportData(String title, List<String> headers, List<List<String>> rows) {
            this.title = title;
            this.headers = headers;
            this.rows = rows;
        }

        public String getTitle() { return title; }
        public List<String> getHeaders() { return headers; }
        public List<List<String>> getRows() { return rows; }
    }

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");

    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final ParkingSlotDAO slotDAO = new ParkingSlotDAO();
    private final ReservationDAO reservationDAO = new ReservationDAO();
    private final PaymentDAO paymentDAO = new PaymentDAO();
    private final EvChargingDAO evChargingDAO = new EvChargingDAO();

    public ReportData generateReport(ReportType type) throws SQLException {
        return switch (type) {
            case DAILY_PARKING -> buildParkingRecordsReport(type.getTitle(), LocalDate.now(), LocalDate.now());
            case MONTHLY_PARKING -> buildParkingRecordsReport(type.getTitle(), LocalDate.now().withDayOfMonth(1), LocalDate.now());
            case REVENUE -> buildRevenueReport();
            case VEHICLE_CATEGORY -> buildVehicleCategoryReport();
            case PARKING_OCCUPANCY -> buildOccupancyReport();
            case RESERVATION -> buildReservationReport();
            case PAYMENT -> buildPaymentReport();
            case EV_PARKING -> buildEvReport();
        };
    }

    private ReportData buildParkingRecordsReport(String title, LocalDate from, LocalDate to) throws SQLException {
        List<ParkingRecord> records = transactionDAO.searchHistory(null, from, to, null, null);
        List<String> headers = List.of("Record ID", "Vehicle No", "Category", "Slot", "Entry Time", "Exit Time", "Duration", "Fee (INR)", "Status");
        List<List<String>> rows = new ArrayList<>();
        for (ParkingRecord r : records) {
            rows.add(List.of(
                    String.valueOf(r.getRecordId()),
                    r.getVehicleNumber(),
                    r.getVehicleType().getDisplayName(),
                    r.getSlotNumber(),
                    r.getEntryTime().format(DT_FMT),
                    r.getExitTime() != null ? r.getExitTime().format(DT_FMT) : "-",
                    ParkingFeeCalculator.formatDuration(r.getParkingDurationMinutes()),
                    r.getParkingFee().toPlainString(),
                    r.getRecordStatus().name()
            ));
        }
        return new ReportData(title, headers, rows);
    }

    private ReportData buildRevenueReport() throws SQLException {
        Map<String, BigDecimal> daily = transactionDAO.getDailyRevenueLastNDays(30);
        List<String> headers = List.of("Date", "Total Revenue (INR)");
        List<List<String>> rows = new ArrayList<>();
        BigDecimal grandTotal = BigDecimal.ZERO;
        for (Map.Entry<String, BigDecimal> entry : daily.entrySet()) {
            rows.add(List.of(entry.getKey(), entry.getValue().toPlainString()));
            grandTotal = grandTotal.add(entry.getValue());
        }
        rows.add(List.of("TOTAL (Last 30 Days)", grandTotal.toPlainString()));
        return new ReportData(ReportType.REVENUE.getTitle(), headers, rows);
    }

    private ReportData buildVehicleCategoryReport() throws SQLException {
        Map<VehicleType, Integer> counts = transactionDAO.getVehicleCategoryCounts();
        List<String> headers = List.of("Vehicle Category", "Total Parked Visits");
        List<List<String>> rows = new ArrayList<>();
        for (Map.Entry<VehicleType, Integer> e : counts.entrySet()) {
            rows.add(List.of(e.getKey().getDisplayName(), String.valueOf(e.getValue())));
        }
        return new ReportData(ReportType.VEHICLE_CATEGORY.getTitle(), headers, rows);
    }

    private ReportData buildOccupancyReport() throws SQLException {
        List<ParkingSlot> slots = slotDAO.findAllWithDetails();
        List<String> headers = List.of("Slot No", "Category", "Status", "EV", "VIP", "Active Vehicle");
        List<List<String>> rows = new ArrayList<>();
        for (ParkingSlot s : slots) {
            rows.add(List.of(
                    s.getSlotNumber(),
                    s.getSlotType().getDisplayName(),
                    s.getSlotStatus().getDisplayName(),
                    s.isEvSlot() ? "Yes" : "No",
                    s.isVipSlot() ? "Yes" : "No",
                    s.getActiveVehicleNumber() != null ? s.getActiveVehicleNumber() : "-"
            ));
        }
        return new ReportData(ReportType.PARKING_OCCUPANCY.getTitle(), headers, rows);
    }

    private ReportData buildReservationReport() throws SQLException {
        List<Reservation> reservations = reservationDAO.listAll();
        List<String> headers = List.of("Reservation ID", "Vehicle No", "Category", "Slot", "Arrival", "Departure", "Status");
        List<List<String>> rows = new ArrayList<>();
        for (Reservation r : reservations) {
            rows.add(List.of(
                    String.valueOf(r.getReservationId()),
                    r.getVehicleNumber(),
                    r.getVehicleType().getDisplayName(),
                    r.getSlotNumber(),
                    r.getReservationStart().format(DT_FMT),
                    r.getReservationEnd().format(DT_FMT),
                    r.getReservationStatus().name()
            ));
        }
        return new ReportData(ReportType.RESERVATION.getTitle(), headers, rows);
    }

    private ReportData buildPaymentReport() throws SQLException {
        List<Payment> payments = paymentDAO.listRecentPayments(250);
        List<String> headers = List.of("Receipt No", "Vehicle No", "Slot", "Amount (INR)", "Method", "Status", "Payment Time", "Tx Ref");
        List<List<String>> rows = new ArrayList<>();
        for (Payment p : payments) {
            rows.add(List.of(
                    p.getReceiptNumber(),
                    p.getVehicleNumber(),
                    p.getSlotNumber(),
                    p.getAmount().toPlainString(),
                    p.getPaymentMethod().getDisplayName(),
                    p.getPaymentStatus().name(),
                    p.getPaymentTime() != null ? p.getPaymentTime().format(DT_FMT) : "-",
                    p.getTransactionRef()
            ));
        }
        return new ReportData(ReportType.PAYMENT.getTitle(), headers, rows);
    }

    private ReportData buildEvReport() throws SQLException {
        List<EvChargingSession> sessions = evChargingDAO.listAllSessions();
        List<String> headers = List.of("Session ID", "Vehicle No", "EV Slot", "Start", "End", "Energy (kWh)", "Charging Fee (INR)", "Status");
        List<List<String>> rows = new ArrayList<>();
        for (EvChargingSession s : sessions) {
            rows.add(List.of(
                    String.valueOf(s.getSessionId()),
                    s.getVehicleNumber(),
                    s.getSlotNumber(),
                    s.getChargingStart().format(DT_FMT),
                    s.getChargingEnd() != null ? s.getChargingEnd().format(DT_FMT) : "-",
                    s.getEnergyKwh().toPlainString(),
                    s.getChargingFee().toPlainString(),
                    s.getChargingStatus().name()
            ));
        }
        return new ReportData(ReportType.EV_PARKING.getTitle(), headers, rows);
    }

    public void exportCsv(ReportData report, File file) throws IOException {
        try (BufferedWriter writer = Files.newBufferedWriter(file.toPath(), StandardCharsets.UTF_8)) {
            writer.write(toCsvLine(report.getHeaders()));
            writer.newLine();
            for (List<String> row : report.getRows()) {
                writer.write(toCsvLine(row));
                writer.newLine();
            }
        }
    }

    public void exportExcel(ReportData report, File file) throws IOException {
        ExcelExporter.exportToExcel(report.getTitle(), report.getHeaders(), report.getRows(), file);
    }

    public void exportPdf(ReportData report, File file) throws IOException {
        PDFGenerator.generateTableReportPdf(report.getTitle(), report.getHeaders(), report.getRows(), file);
    }

    private String toCsvLine(List<String> values) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) {
                sb.append(',');
            }
            String v = values.get(i) == null ? "" : values.get(i);
            String escaped = v.replace("\"", "\"\"");
            sb.append('"').append(escaped).append('"');
        }
        return sb.toString();
    }
}
