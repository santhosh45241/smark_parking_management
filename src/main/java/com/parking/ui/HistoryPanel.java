package com.parking.ui;

import com.parking.dao.TransactionDAO;
import com.parking.model.DomainEnums.PaymentStatus;
import com.parking.model.ParkingRecord;
import com.parking.model.VehicleType;
import com.parking.service.ParkingFeeCalculator;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * Complete Parking Transaction History Panel with multi-criteria filtering, sorting, and detail view.
 */
public class HistoryPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");

    private final TransactionDAO transactionDAO = new TransactionDAO();

    private final JTextField searchField = new JTextField(16);
    private final JTextField fromDateField = new JTextField(10);
    private final JTextField toDateField = new JTextField(10);
    private final JComboBox<String> categoryFilter = new JComboBox<>();
    private final JComboBox<String> paymentFilter = new JComboBox<>(new String[]{"ALL", "SUCCESS", "FAILED", "PENDING"});

    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Record ID", "Vehicle No", "Category", "Slot", "Entry Time", "Exit Time",
                    "Duration", "Fee (INR)", "Method", "Pay Status", "Receipt No"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(model);

    public HistoryPanel() {
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Parking Transaction History",
                "Permanent searchable archive of all parking entries, exits, and payment statuses"), BorderLayout.WEST);

        JButton detailsBtn = UIHelper.createSecondaryButton("View Selected Details");
        detailsBtn.addActionListener(e -> showSelectedDetails());
        header.add(detailsBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel filterCard = UIHelper.createCardPanel(12);
        filterCard.setLayout(new FlowLayout(FlowLayout.LEFT, 8, 4));
        searchField.putClientProperty("JTextField.placeholderText", "Vehicle No or Receipt No");
        fromDateField.putClientProperty("JTextField.placeholderText", "YYYY-MM-DD");
        toDateField.putClientProperty("JTextField.placeholderText", "YYYY-MM-DD");

        categoryFilter.addItem("ALL");
        for (VehicleType vt : VehicleType.values()) {
            categoryFilter.addItem(vt.name());
        }

        JButton filterBtn = UIHelper.createPrimaryButton("Search");
        JButton resetBtn = UIHelper.createSecondaryButton("Reset");
        filterBtn.addActionListener(e -> refreshData());
        resetBtn.addActionListener(e -> {
            searchField.setText("");
            fromDateField.setText("");
            toDateField.setText("");
            categoryFilter.setSelectedIndex(0);
            paymentFilter.setSelectedIndex(0);
            refreshData();
        });

        filterCard.add(new JLabel("Search:")); filterCard.add(searchField);
        filterCard.add(new JLabel("From:")); filterCard.add(fromDateField);
        filterCard.add(new JLabel("To:")); filterCard.add(toDateField);
        filterCard.add(new JLabel("Category:")); filterCard.add(categoryFilter);
        filterCard.add(new JLabel("Payment:")); filterCard.add(paymentFilter);
        filterCard.add(filterBtn);
        filterCard.add(resetBtn);

        JPanel tableCard = UIHelper.createCardPanel(14);
        tableCard.setLayout(new BorderLayout());
        UIHelper.styleTable(table);
        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout(12, 12));
        body.setOpaque(false);
        body.add(filterCard, BorderLayout.NORTH);
        body.add(tableCard, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);
    }

    private void showSelectedDetails() {
        int row = table.getSelectedRow();
        if (row < 0) {
            UIHelper.showError(this, "Selection", "Please select a transaction row first.");
            return;
        }
        int mRow = table.convertRowIndexToModel(row);
        String msg = String.format(
                "Record ID: %s\nVehicle Number: %s\nCategory: %s\nSlot: %s\nEntry: %s\nExit: %s\nDuration: %s\nFee: INR %s\nPayment Method: %s\nPayment Status: %s\nReceipt No: %s",
                model.getValueAt(mRow, 0), model.getValueAt(mRow, 1), model.getValueAt(mRow, 2),
                model.getValueAt(mRow, 3), model.getValueAt(mRow, 4), model.getValueAt(mRow, 5),
                model.getValueAt(mRow, 6), model.getValueAt(mRow, 7), model.getValueAt(mRow, 8),
                model.getValueAt(mRow, 9), model.getValueAt(mRow, 10)
        );
        UIHelper.showInfo(this, "Transaction Details", msg);
    }

    @Override
    public void refreshData() {
        LocalDate from = parseOptionalDate(fromDateField.getText(), "From Date");
        LocalDate to = parseOptionalDate(toDateField.getText(), "To Date");
        String catSel = (String) categoryFilter.getSelectedItem();
        VehicleType vt = (catSel == null || "ALL".equals(catSel)) ? null : VehicleType.valueOf(catSel);
        String paySel = (String) paymentFilter.getSelectedItem();
        PaymentStatus ps = (paySel == null || "ALL".equals(paySel)) ? null : PaymentStatus.valueOf(paySel);
        String query = searchField.getText();

        UIHelper.runAsync(this, () -> transactionDAO.searchHistory(query, from, to, vt, ps),
                (List<ParkingRecord> records) -> {
                    model.setRowCount(0);
                    for (ParkingRecord r : records) {
                        model.addRow(new Object[]{
                                r.getRecordId(),
                                r.getVehicleNumber(),
                                r.getVehicleType().getDisplayName(),
                                r.getSlotNumber(),
                                r.getEntryTime().format(DT_FMT),
                                r.getExitTime() != null ? r.getExitTime().format(DT_FMT) : "Active",
                                ParkingFeeCalculator.formatDuration(r.getParkingDurationMinutes()),
                                r.getParkingFee().toPlainString(),
                                r.getPaymentMethod() != null ? r.getPaymentMethod().getDisplayName() : "-",
                                r.getPaymentStatus() != null ? r.getPaymentStatus().name() : "PENDING",
                                r.getReceiptNumber() != null ? r.getReceiptNumber() : "-"
                        });
                    }
                }, err -> UIHelper.showError(this, err));
    }

    private LocalDate parseOptionalDate(String text, String label) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim());
        } catch (DateTimeParseException ex) {
            UIHelper.showError(this, "Invalid Date", label + " must use YYYY-MM-DD format.");
            return null;
        }
    }
}
