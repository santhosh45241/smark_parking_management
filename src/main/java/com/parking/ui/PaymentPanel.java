package com.parking.ui;

import com.parking.dao.PaymentDAO;
import com.parking.model.Payment;
import com.parking.service.ParkingFeeCalculator;
import com.parking.util.PDFGenerator;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Payment Transactions Ledger & Receipt Viewer / PDF Exporter (Demonstration Payment Module).
 */
public class PaymentPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");

    private final PaymentDAO paymentDAO = new PaymentDAO();

    private final JTextField receiptSearchField = new JTextField(18);
    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Receipt No", "Vehicle No", "Slot", "Method", "Status", "Amount (INR)", "Time", "Tx Ref"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(model);
    private final JTextArea receiptPreview = new JTextArea();

    private Payment selectedPayment;

    public PaymentPanel() {
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Payments & Receipt Management",
                "Demonstration payment ledger, receipt inspection, printing, and OpenPDF receipt export"), BorderLayout.WEST);

        JPanel searchRow = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        searchRow.setOpaque(false);
        receiptSearchField.putClientProperty("JTextField.placeholderText", "Search Receipt No...");
        JButton findBtn = UIHelper.createSecondaryButton("Find Receipt");
        findBtn.addActionListener(e -> findReceipt());
        searchRow.add(receiptSearchField);
        searchRow.add(findBtn);
        header.add(searchRow, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel split = new JPanel(new GridLayout(1, 2, 16, 16));
        split.setOpaque(false);

        JPanel tableCard = UIHelper.createCardPanel(14);
        tableCard.setLayout(new BorderLayout(8, 8));
        UIHelper.styleTable(table);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                loadSelectedReceipt();
            }
        });
        tableCard.add(new JLabel("Recorded Payment Transactions"), BorderLayout.NORTH);
        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        JPanel previewCard = UIHelper.createCardPanel(16);
        previewCard.setLayout(new BorderLayout(10, 10));
        JLabel rTitle = new JLabel("Receipt Preview (Demonstration Module)");
        rTitle.setFont(new Font("Segoe UI", Font.BOLD, 14));
        receiptPreview.setEditable(false);
        receiptPreview.setFont(new Font("Monospaced", Font.PLAIN, 12));
        receiptPreview.setText("Select a payment transaction to view, print, or save its receipt.");

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        btns.setOpaque(false);
        JButton printBtn = UIHelper.createSecondaryButton("Print Receipt");
        JButton pdfBtn = UIHelper.createPrimaryButton("Save as PDF");
        printBtn.addActionListener(e -> {
            if (selectedPayment != null) {
                UIHelper.printComponent(this, receiptPreview, "Receipt " + selectedPayment.getReceiptNumber());
            }
        });
        pdfBtn.addActionListener(e -> savePdf());
        btns.add(printBtn);
        btns.add(pdfBtn);

        previewCard.add(rTitle, BorderLayout.NORTH);
        previewCard.add(new JScrollPane(receiptPreview), BorderLayout.CENTER);
        previewCard.add(btns, BorderLayout.SOUTH);

        split.add(tableCard);
        split.add(previewCard);
        add(split, BorderLayout.CENTER);
    }

    private void findReceipt() {
        String rcp = receiptSearchField.getText().trim();
        if (rcp.isEmpty()) {
            refreshData();
            return;
        }
        UIHelper.runAsync(this, () -> paymentDAO.findByReceiptNumber(rcp)
                        .orElseThrow(() -> new IllegalArgumentException("Receipt not found: " + rcp)),
                this::showReceipt, err -> UIHelper.showError(this, err));
    }

    private void loadSelectedReceipt() {
        int row = table.getSelectedRow();
        if (row < 0) return;
        int mRow = table.convertRowIndexToModel(row);
        String receiptNo = String.valueOf(model.getValueAt(mRow, 0));
        UIHelper.runAsync(this, () -> paymentDAO.findByReceiptNumber(receiptNo)
                        .orElseThrow(() -> new IllegalArgumentException("Receipt not found")),
                this::showReceipt, err -> UIHelper.showError(this, err));
    }

    private void showReceipt(Payment p) {
        this.selectedPayment = p;
        receiptPreview.setText("""
                ===========================================
                  SMART PARKING LOT MANAGEMENT SYSTEM
                ===========================================
                Receipt Number : %s
                Transaction Ref: %s
                Vehicle Number : %s
                Vehicle Type   : %s
                Parking Slot   : %s
                Entry Time     : %s
                Exit Time      : %s
                Duration       : %s
                Payment Method : %s
                Payment Status : %s
                Transaction Dt : %s
                -------------------------------------------
                TOTAL AMOUNT   : INR %s
                ===========================================
                Note: Demonstration payment module only.
                """.formatted(
                p.getReceiptNumber(),
                p.getTransactionRef(),
                p.getVehicleNumber(),
                p.getVehicleType() != null ? p.getVehicleType().getDisplayName() : "-",
                p.getSlotNumber(),
                p.getEntryTime() != null ? p.getEntryTime().format(DT_FMT) : "-",
                p.getExitTime() != null ? p.getExitTime().format(DT_FMT) : "-",
                ParkingFeeCalculator.formatDuration(p.getParkingDurationMinutes()),
                p.getPaymentMethod().getDisplayName(),
                p.getPaymentStatus().name(),
                p.getPaymentTime() != null ? p.getPaymentTime().format(DT_FMT) : "-",
                p.getAmount().toPlainString()
        ));
    }

    private void savePdf() {
        if (selectedPayment == null) {
            UIHelper.showError(this, "No Selection", "Select a receipt first.");
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(selectedPayment.getReceiptNumber() + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                PDFGenerator.generateReceiptPdf(selectedPayment, fc.getSelectedFile());
                UIHelper.showInfo(this, "Saved", "Receipt PDF saved successfully.");
            } catch (Exception ex) {
                UIHelper.showError(this, ex);
            }
        }
    }

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> paymentDAO.listRecentPayments(200),
                (List<Payment> payments) -> {
                    model.setRowCount(0);
                    for (Payment p : payments) {
                        model.addRow(new Object[]{
                                p.getReceiptNumber(), p.getVehicleNumber(), p.getSlotNumber(),
                                p.getPaymentMethod().getDisplayName(), p.getPaymentStatus().name(),
                                p.getAmount().toPlainString(),
                                p.getPaymentTime() != null ? p.getPaymentTime().format(DT_FMT) : "-",
                                p.getTransactionRef()
                        });
                    }
                }, err -> UIHelper.showError(this, err));
    }
}
