package com.parking.ui;

import com.parking.dao.SettingsDAO;
import com.parking.dao.TransactionDAO;
import com.parking.model.DomainEnums.PaymentMethod;
import com.parking.model.ParkingRate;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingTicket;
import com.parking.model.Payment;
import com.parking.service.MessagingService;
import com.parking.service.MessagingService.DispatchResult;
import com.parking.service.ParkingFeeCalculator;
import com.parking.service.ParkingManager;
import com.parking.service.ParkingManager.ExitBreakdown;
import com.parking.service.QRCodeService;
import com.parking.util.PDFGenerator;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.File;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Vehicle Exit, Fee Calculation, Demonstration Payment Confirmation, Receipt Generation,
 * and Lost-Ticket Recovery Panel.
 */
public class VehicleExitPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");
    private static final DateTimeFormatter INPUT_DT_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ParkingManager parkingManager = new ParkingManager();
    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final SettingsDAO settingsDAO = new SettingsDAO();
    private final ParkingFeeCalculator feeCalculator = new ParkingFeeCalculator(this.transactionDAO);
    private final QRCodeService qrCodeService = new QRCodeService();
    private final MessagingService messagingService = new MessagingService();
    private final Runnable onDataChanged;

    private final JTextField searchField = new JTextField(24);
    private final JLabel vehNoLbl = new JLabel("-");
    private final JLabel vehTypeLbl = new JLabel("-");
    private final JLabel ownerLbl = new JLabel("-");
    private final JLabel slotLbl = new JLabel("-");
    private final JLabel entryTimeLbl = new JLabel("-");
    private final JCheckBox autoExitTimeBox = new JCheckBox("Auto Current Exit Time", true);
    private final JTextField exitTimeInputField = new JTextField(16);
    private final JButton recalcBtn = UIHelper.createSecondaryButton("Recalculate");
    private final JLabel durationLbl = new JLabel("-");
    private final JLabel appliedRateLbl = new JLabel("-");
    private final JLabel baseFeeLbl = new JLabel("₹0.00");
    private final JLabel evFeeLbl = new JLabel("₹0.00");
    private final JLabel lostFeeLbl = new JLabel("₹0.00");
    private final JLabel totalFeeLbl = new JLabel("₹0.00");

    private final JComboBox<PaymentMethod> paymentMethodBox = new JComboBox<>(PaymentMethod.values());
    private final JLabel receivingUpiLbl = new JLabel("Receiving UPI: -");
    private final JButton setUpiBtn = UIHelper.createSecondaryButton("Set My UPI ID");
    private final JCheckBox autoSendUpiBox = new JCheckBox("Auto-send UPI Pay Link via WhatsApp on Exit", true);
    private final JCheckBox simulateFailureBox = new JCheckBox("Simulate Payment Failure (Demo Test)");
    private final JButton sendUpiBtn = UIHelper.createSecondaryButton("Send UPI Pay Link & QR via WhatsApp");
    private final JButton confirmExitBtn = UIHelper.createPrimaryButton("Confirm Payment & Release Slot");

    private final DefaultTableModel activeModel = new DefaultTableModel(
            new Object[]{"Ticket ID", "Vehicle No", "Category", "Slot", "Owner", "Entry Time"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };

    private ParkingRecord selectedRecord;
    private LocalDateTime calculatedExitTime;
    private ExitBreakdown calculatedBreakdown;
    private boolean upiLinkSentForCurrent;
    private Payment lastReceipt;

    public VehicleExitPanel(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Vehicle Exit & Billing Settlement",
                "Search by Vehicle Number, Ticket ID, or QR Code image; process demo payment and release slot"), BorderLayout.WEST);

        JButton lostTicketBtn = UIHelper.createSecondaryButton("Lost Parking Ticket Recovery");
        lostTicketBtn.addActionListener(e -> openLostTicketDialog());
        header.add(lostTicketBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Search Bar Card
        JPanel searchCard = UIHelper.createCardPanel(12);
        searchCard.setLayout(new FlowLayout(FlowLayout.LEFT, 10, 4));
        searchField.putClientProperty("JTextField.placeholderText", "Enter Vehicle No (TN01AB1234), Ticket ID, or QR text");
        JButton searchBtn = UIHelper.createPrimaryButton("Search Vehicle / Ticket");
        JButton scanQrBtn = UIHelper.createSecondaryButton("Upload QR Image");
        searchBtn.addActionListener(e -> searchVehicle(searchField.getText()));
        scanQrBtn.addActionListener(e -> uploadAndDecodeQr());
        searchCard.add(new JLabel("Search:"));
        searchCard.add(searchField);
        searchCard.add(searchBtn);
        searchCard.add(scanQrBtn);

        JPanel centerSplit = new JPanel(new GridLayout(1, 2, 16, 16));
        centerSplit.setOpaque(false);

        // Left: Active Parked Vehicles Table for 1-click selection
        JPanel activeCard = UIHelper.createCardPanel(14);
        activeCard.setLayout(new BorderLayout(8, 8));
        JLabel activeTitle = new JLabel("Currently Parked Vehicles (Double-click to load)");
        activeTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        JTable activeTable = new JTable(activeModel);
        UIHelper.styleTable(activeTable);
        activeTable.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                int row = activeTable.getSelectedRow();
                if (row >= 0) {
                    int modelRow = activeTable.convertRowIndexToModel(row);
                    String veh = String.valueOf(activeModel.getValueAt(modelRow, 1));
                    searchField.setText(veh);
                    searchVehicle(veh);
                }
            }
        });
        activeCard.add(activeTitle, BorderLayout.NORTH);
        activeCard.add(new JScrollPane(activeTable), BorderLayout.CENTER);

        // Right: Exit Details & Demonstration Payment Card
        JPanel exitCard = UIHelper.createCardPanel(18);
        exitCard.setLayout(new BorderLayout(10, 12));

        JPanel infoGrid = new JPanel(new GridLayout(12, 2, 8, 6));
        infoGrid.setOpaque(false);
        infoGrid.add(bold("Vehicle Number:")); infoGrid.add(vehNoLbl);
        infoGrid.add(bold("Vehicle Category:")); infoGrid.add(vehTypeLbl);
        infoGrid.add(bold("Owner Name:")); infoGrid.add(ownerLbl);
        infoGrid.add(bold("Assigned Slot:")); infoGrid.add(slotLbl);
        infoGrid.add(bold("Registration Time:")); infoGrid.add(entryTimeLbl);

        exitTimeInputField.setEditable(false);
        exitTimeInputField.setText(LocalDateTime.now().format(INPUT_DT_FMT));
        autoExitTimeBox.setOpaque(false);
        autoExitTimeBox.addActionListener(e -> {
            boolean auto = autoExitTimeBox.isSelected();
            exitTimeInputField.setEditable(!auto);
            if (auto) {
                exitTimeInputField.setText(LocalDateTime.now().format(INPUT_DT_FMT));
                recalculateForSelectedRecord();
            }
        });
        recalcBtn.addActionListener(e -> recalculateForSelectedRecord());
        JPanel exitCtrl = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
        exitCtrl.setOpaque(false);
        exitCtrl.add(exitTimeInputField);
        exitCtrl.add(recalcBtn);
        infoGrid.add(autoExitTimeBox); infoGrid.add(exitCtrl);

        infoGrid.add(bold("Duration (Reg -> Exit):")); infoGrid.add(durationLbl);
        infoGrid.add(bold("Applied Tariff:")); infoGrid.add(appliedRateLbl);
        infoGrid.add(bold("Parking Fee:")); infoGrid.add(baseFeeLbl);
        infoGrid.add(bold("EV Charging Fee:")); infoGrid.add(evFeeLbl);
        infoGrid.add(bold("Lost Ticket Fee:")); infoGrid.add(lostFeeLbl);

        JLabel totLabel = bold("Total Amount Due:");
        totLabel.setFont(new Font("Segoe UI", Font.BOLD, 15));
        totalFeeLbl.setFont(new Font("Segoe UI", Font.BOLD, 18));
        totalFeeLbl.setForeground(ThemeManager.EMERALD_DARK);
        infoGrid.add(totLabel);
        infoGrid.add(totalFeeLbl);

        JPanel paymentBox = new JPanel(new GridBagLayout());
        paymentBox.setOpaque(false);
        paymentBox.setBorder(UIHelper.sectionBorder("Demonstration Payment Settlement"));
        GridBagConstraints pgc = new GridBagConstraints();
        pgc.insets = new Insets(6, 6, 6, 6);
        pgc.fill = GridBagConstraints.HORIZONTAL;
        pgc.gridx = 0; pgc.gridy = 0;
        paymentBox.add(new JLabel("Payment Method:"), pgc);
        pgc.gridx = 1;
        paymentBox.add(paymentMethodBox, pgc);

        JPanel uRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        uRow.setOpaque(false);
        receivingUpiLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        receivingUpiLbl.setForeground(ThemeManager.EMERALD_DARK);
        setUpiBtn.addActionListener(e -> promptAndSaveUpiId());
        uRow.add(receivingUpiLbl);
        uRow.add(setUpiBtn);

        pgc.gridx = 0; pgc.gridy = 1; pgc.gridwidth = 2;
        paymentBox.add(uRow, pgc);

        pgc.gridy = 2;
        autoSendUpiBox.setOpaque(false);
        paymentBox.add(autoSendUpiBox, pgc);

        pgc.gridy = 3;
        simulateFailureBox.setOpaque(false);
        paymentBox.add(simulateFailureBox, pgc);

        pgc.gridy = 4;
        JLabel demoNotice = new JLabel("<html><i>Note: UPI link opens customer's UPI app; settlement confirmation is demonstration mode.</i></html>");
        demoNotice.setForeground(ThemeManager.muted());
        paymentBox.add(demoNotice, pgc);

        pgc.gridy = 5;
        JPanel exitBtnRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        exitBtnRow.setOpaque(false);
        sendUpiBtn.setEnabled(false);
        sendUpiBtn.addActionListener(e -> sendUpiPaymentLinkViaWhatsApp(true));
        confirmExitBtn.setEnabled(false);
        confirmExitBtn.setPreferredSize(new Dimension(240, 38));
        confirmExitBtn.addActionListener(e -> confirmPaymentAndExit());
        exitBtnRow.add(sendUpiBtn);
        exitBtnRow.add(confirmExitBtn);
        paymentBox.add(exitBtnRow, pgc);

        exitCard.add(infoGrid, BorderLayout.CENTER);
        exitCard.add(paymentBox, BorderLayout.SOUTH);

        centerSplit.add(activeCard);
        centerSplit.add(exitCard);

        JPanel wrapper = new JPanel(new BorderLayout(12, 12));
        wrapper.setOpaque(false);
        wrapper.add(searchCard, BorderLayout.NORTH);
        wrapper.add(centerSplit, BorderLayout.CENTER);
        add(wrapper, BorderLayout.CENTER);
    }

    private JLabel bold(String s) {
        JLabel l = new JLabel(s);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        return l;
    }

    private void uploadAndDecodeQr() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            UIHelper.runAsync(this,
                    () -> qrCodeService.decodeQrFromFile(fc.getSelectedFile()),
                    payload -> {
                        searchField.setText(payload);
                        searchVehicle(payload);
                    },
                    err -> UIHelper.showError(this, err));
        }
    }

    private void searchVehicle(String query) {
        if (query == null || query.isBlank()) {
            UIHelper.showError(this, "Validation", "Enter a vehicle number, ticket ID, or QR payload.");
            return;
        }
        UIHelper.runAsync(this, () -> {
            ParkingRecord rec = parkingManager.findActiveRecordForExit(query);
            LocalDateTime exitDt = resolveRequestedExitTime();
            ExitBreakdown breakdown = parkingManager.calculateExitBreakdown(rec, exitDt);
            return new Object[]{rec, exitDt, breakdown};
        }, res -> {
            selectedRecord = (ParkingRecord) res[0];
            calculatedExitTime = (LocalDateTime) res[1];
            calculatedBreakdown = (ExitBreakdown) res[2];
            upiLinkSentForCurrent = false;
            renderExitSummary(selectedRecord, calculatedExitTime, calculatedBreakdown);
        }, err -> {
            clearExitSummary();
            UIHelper.showError(this, err);
        });
    }

    private LocalDateTime resolveRequestedExitTime() {
        if (autoExitTimeBox.isSelected()) {
            return LocalDateTime.now();
        }
        String raw = exitTimeInputField.getText().trim();
        if (raw.length() == 16) {
            raw = raw + ":00";
        }
        return LocalDateTime.parse(raw, INPUT_DT_FMT);
    }

    private void recalculateForSelectedRecord() {
        if (selectedRecord == null) {
            return;
        }
        final ParkingRecord rec = selectedRecord;
        UIHelper.runAsync(this, () -> {
            LocalDateTime exitDt = resolveRequestedExitTime();
            ExitBreakdown breakdown = parkingManager.calculateExitBreakdown(rec, exitDt);
            return new Object[]{exitDt, breakdown};
        }, res -> {
            calculatedExitTime = (LocalDateTime) res[0];
            calculatedBreakdown = (ExitBreakdown) res[1];
            renderExitSummary(rec, calculatedExitTime, calculatedBreakdown);
        }, err -> UIHelper.showError(this, "Invalid Exit Time",
                "Use YYYY-MM-DD HH:mm:ss and ensure exit time is after entry time.\n" + err.getMessage()));
    }

    private void renderExitSummary(ParkingRecord rec, LocalDateTime exitTime, ExitBreakdown b) {
        vehNoLbl.setText(rec.getVehicleNumber());
        vehTypeLbl.setText(rec.getVehicleType().getDisplayName());
        ownerLbl.setText(rec.getOwnerName());
        slotLbl.setText(rec.getSlotNumber());
        entryTimeLbl.setText(rec.getEntryTime().format(DT_FMT));
        exitTimeInputField.setText(exitTime.format(INPUT_DT_FMT));
        durationLbl.setText(ParkingFeeCalculator.formatDuration(b.getDurationMinutes()));
        ParkingRate eff = feeCalculator.resolveEffectiveRate(rec);
        appliedRateLbl.setText(String.format("₹%s / %dm + ₹%s / %dm",
                eff.getFirstHourRate().toPlainString(), eff.getBlockMinutes(),
                eff.getAdditionalHourRate().toPlainString(), eff.getBlockMinutes()));
        baseFeeLbl.setText("₹" + b.getBaseParkingFee().toPlainString());
        evFeeLbl.setText("₹" + b.getEvChargingFee().toPlainString()
                + (b.getEvEnergyKwh().signum() > 0 ? " (" + b.getEvEnergyKwh() + " kWh)" : ""));
        lostFeeLbl.setText("₹" + b.getLostTicketFee().toPlainString());
        totalFeeLbl.setText("₹" + b.getTotalPayable().toPlainString());
        sendUpiBtn.setEnabled(true);
        confirmExitBtn.setEnabled(true);
    }

    private void clearExitSummary() {
        selectedRecord = null;
        calculatedExitTime = null;
        calculatedBreakdown = null;
        upiLinkSentForCurrent = false;
        vehNoLbl.setText("-");
        vehTypeLbl.setText("-");
        ownerLbl.setText("-");
        slotLbl.setText("-");
        entryTimeLbl.setText("-");
        exitTimeInputField.setText(LocalDateTime.now().format(INPUT_DT_FMT));
        durationLbl.setText("-");
        appliedRateLbl.setText("-");
        baseFeeLbl.setText("₹0.00");
        evFeeLbl.setText("₹0.00");
        lostFeeLbl.setText("₹0.00");
        totalFeeLbl.setText("₹0.00");
        sendUpiBtn.setEnabled(false);
        confirmExitBtn.setEnabled(false);
    }

    private boolean promptAndSaveUpiId() {
        String currentVpa = settingsDAO.getString("upi_vpa", "smartparking@upi").trim();
        String currentPayee = settingsDAO.getString("upi_payee_name", "Smart City Parking").trim();

        JPanel panel = new JPanel(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(5, 5, 5, 5);
        gc.fill = GridBagConstraints.HORIZONTAL;
        JTextField vpaField = new JTextField("smartparking@upi".equalsIgnoreCase(currentVpa) ? "" : currentVpa, 22);
        vpaField.putClientProperty("JTextField.placeholderText", "e.g. yourname@okaxis or 9876543210@ybl");
        JTextField payeeField = new JTextField(currentPayee, 22);

        gc.gridx = 0; gc.gridy = 0; panel.add(new JLabel("Your Receiving UPI ID (VPA) *"), gc);
        gc.gridx = 1; panel.add(vpaField, gc);
        gc.gridx = 0; gc.gridy = 1; panel.add(new JLabel("Payee Display Name *"), gc);
        gc.gridx = 1; panel.add(payeeField, gc);

        int res = javax.swing.JOptionPane.showConfirmDialog(this, panel,
                "Configure Receiving UPI ID", javax.swing.JOptionPane.OK_CANCEL_OPTION,
                javax.swing.JOptionPane.PLAIN_MESSAGE);
        if (res != javax.swing.JOptionPane.OK_OPTION) {
            return false;
        }
        String newVpa = vpaField.getText().trim();
        String newPayee = payeeField.getText().trim();
        if (!newVpa.matches("^[a-zA-Z0-9._-]{2,}@[a-zA-Z0-9]{2,}$")) {
            UIHelper.showError(this, "Invalid UPI ID",
                    "Enter a valid UPI ID such as yourname@okaxis, name@okhdfcbank, or 9876543210@ybl.");
            return false;
        }
        if (newPayee.isEmpty()) {
            newPayee = "Smart City Parking";
        }
        try {
            settingsDAO.saveSetting("upi_vpa", newVpa);
            settingsDAO.saveSetting("upi_payee_name", newPayee);
            updateReceivingUpiLabel();
            return true;
        } catch (Exception ex) {
            UIHelper.showError(this, ex);
            return false;
        }
    }

    private void updateReceivingUpiLabel() {
        String vpa = settingsDAO.getString("upi_vpa", "smartparking@upi").trim();
        if ("smartparking@upi".equalsIgnoreCase(vpa) || vpa.isEmpty()) {
            receivingUpiLbl.setForeground(ThemeManager.RESERVED_ORANGE);
            receivingUpiLbl.setText("Receiving UPI: Not configured (Click 'Set My UPI ID')");
        } else {
            receivingUpiLbl.setForeground(ThemeManager.EMERALD_DARK);
            receivingUpiLbl.setText("Receiving UPI: " + vpa);
        }
    }

    private void sendUpiPaymentLinkViaWhatsApp(boolean showDialog) {
        if (selectedRecord == null || calculatedBreakdown == null) {
            return;
        }
        String currentVpa = settingsDAO.getString("upi_vpa", "smartparking@upi").trim();
        if (showDialog && ("smartparking@upi".equalsIgnoreCase(currentVpa) || currentVpa.isEmpty())) {
            if (!promptAndSaveUpiId()) {
                return;
            }
        }
        final ParkingRecord rec = selectedRecord;
        final LocalDateTime exitDt = calculatedExitTime != null ? calculatedExitTime : LocalDateTime.now();
        final ExitBreakdown bd = calculatedBreakdown;

        sendUpiBtn.setEnabled(false);
        UIHelper.runAsync(this,
                () -> messagingService.dispatchExitUpiPaymentRequest(rec, exitDt, bd),
                res -> {
                    sendUpiBtn.setEnabled(true);
                    upiLinkSentForCurrent = true;
                    if (showDialog) {
                        showUpiDispatchDialog(res);
                    }
                },
                err -> {
                    sendUpiBtn.setEnabled(true);
                    if (showDialog) {
                        UIHelper.showError(this, err);
                    }
                });
    }

    private void showUpiDispatchDialog(DispatchResult res) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                "UPI Payment Link & QR -> " + res.getLog().getMobileNumber(),
                JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(620, 560);
        dialog.setLocationRelativeTo(this);

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JLabel statusLbl = new JLabel("<html><b>Vehicle:</b> " + res.getLog().getVehicleNumber()
                + " &nbsp;|&nbsp; <b>Mobile:</b> " + res.getLog().getMobileNumber()
                + " &nbsp;|&nbsp; <b>Channel:</b> " + res.getLog().getDeliveryChannel()
                + " (" + res.getLog().getDeliveryStatus() + ")</html>");
        statusLbl.setForeground(ThemeManager.EMERALD_DARK);
        root.add(statusLbl, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(10, 10));
        JLabel qrCardLbl = new JLabel(new ImageIcon(res.getPassCardImage()), SwingConstants.CENTER);
        qrCardLbl.setBorder(BorderFactory.createLineBorder(ThemeManager.border()));
        center.add(qrCardLbl, BorderLayout.NORTH);

        JTextArea msgArea = new JTextArea(res.getLog().getGreetingMessage());
        msgArea.setEditable(false);
        msgArea.setLineWrap(true);
        msgArea.setWrapStyleWord(true);
        msgArea.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        center.add(new JScrollPane(msgArea), BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        JButton waBtn = UIHelper.createPrimaryButton("Open WhatsApp");
        JButton copyUpiBtn = UIHelper.createSecondaryButton("Copy UPI Link");
        JButton closeBtn = UIHelper.createSecondaryButton("Close");

        waBtn.addActionListener(e -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(res.getWhatsAppUri());
                } else {
                    UIHelper.showInfo(dialog, "WhatsApp Link", res.getWhatsAppUri().toString());
                }
            } catch (Exception ex) {
                UIHelper.showError(dialog, ex);
            }
        });
        copyUpiBtn.addActionListener(e -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new java.awt.datatransfer.StringSelection(res.getLog().getQrLink()), null);
            UIHelper.showInfo(dialog, "Copied", "UPI payment link copied to clipboard:\n" + res.getLog().getQrLink());
        });
        closeBtn.addActionListener(e -> dialog.dispose());

        btns.add(waBtn);
        btns.add(copyUpiBtn);
        btns.add(closeBtn);
        root.add(btns, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.setVisible(true);
    }

    private void confirmPaymentAndExit() {
        if (selectedRecord == null) {
            return;
        }
        PaymentMethod method = (PaymentMethod) paymentMethodBox.getSelectedItem();
        boolean failDemo = simulateFailureBox.isSelected();
        long recordId = selectedRecord.getRecordId();
        LocalDateTime exitTime = calculatedExitTime != null ? calculatedExitTime : LocalDateTime.now();
        final ParkingRecord recCopy = selectedRecord;
        final ExitBreakdown bdCopy = calculatedBreakdown;
        final boolean shouldAutoSendUpi = autoSendUpiBox.isSelected() && !upiLinkSentForCurrent && !failDemo;

        confirmExitBtn.setEnabled(false);
        sendUpiBtn.setEnabled(false);
        UIHelper.runAsync(this,
                () -> {
                    Payment paid = parkingManager.completeVehicleExit(recordId, exitTime, method, failDemo);
                    if (shouldAutoSendUpi && bdCopy != null) {
                        try {
                            messagingService.dispatchExitUpiPaymentRequest(recCopy, exitTime, bdCopy);
                        } catch (Exception ignored) {
                        }
                    }
                    return paid;
                },
                payment -> {
                    lastReceipt = payment;
                    clearExitSummary();
                    searchField.setText("");
                    refreshData();
                    if (onDataChanged != null) {
                        onDataChanged.run();
                    }
                    showReceiptDialog(payment);
                },
                err -> {
                    confirmExitBtn.setEnabled(true);
                    UIHelper.showError(this, err);
                    refreshData();
                    if (onDataChanged != null) {
                        onDataChanged.run();
                    }
                });
    }

    private void showReceiptDialog(Payment payment) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this), "Official Parking Receipt",
                JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(470, 480);
        dialog.setLocationRelativeTo(this);

        JTextArea area = new JTextArea();
        area.setEditable(false);
        area.setFont(new Font("Monospaced", Font.PLAIN, 12));
        area.setText(formatReceiptText(payment));
        area.setBorder(BorderFactory.createEmptyBorder(14, 14, 14, 14));

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        JButton printBtn = UIHelper.createSecondaryButton("Print Receipt");
        JButton pdfBtn = UIHelper.createPrimaryButton("Save as PDF");
        JButton closeBtn = UIHelper.createSecondaryButton("Close");

        printBtn.addActionListener(e -> UIHelper.printComponent(dialog, area, "Receipt " + payment.getReceiptNumber()));
        pdfBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new File(payment.getReceiptNumber() + ".pdf"));
            if (fc.showSaveDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                try {
                    PDFGenerator.generateReceiptPdf(payment, fc.getSelectedFile());
                    UIHelper.showInfo(dialog, "PDF Saved", "Receipt PDF saved successfully.");
                } catch (Exception ex) {
                    UIHelper.showError(dialog, ex);
                }
            }
        });
        closeBtn.addActionListener(e -> dialog.dispose());

        btns.add(printBtn);
        btns.add(pdfBtn);
        btns.add(closeBtn);

        dialog.setLayout(new BorderLayout());
        dialog.add(new JScrollPane(area), BorderLayout.CENTER);
        dialog.add(btns, BorderLayout.SOUTH);
        dialog.setVisible(true);
    }

    private String formatReceiptText(Payment p) {
        return """
               ===========================================
                 SMART PARKING LOT MANAGEMENT SYSTEM
               ===========================================
               Receipt No     : %s
               Transaction Ref: %s
               Vehicle No     : %s
               Category       : %s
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
               Demonstration payment receipt. Thank you!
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
        );
    }

    private void openLostTicketDialog() {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                "Lost Parking Ticket Recovery", JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(440, 290);
        dialog.setLocationRelativeTo(this);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(6, 6, 6, 6);
        gc.fill = GridBagConstraints.HORIZONTAL;

        JTextField vehField = new JTextField(18);
        JTextField ownerField = new JTextField(18);
        JTextField contactField = new JTextField(18);

        gc.gridx = 0; gc.gridy = 0; form.add(new JLabel("Vehicle Number *"), gc);
        gc.gridx = 1; form.add(vehField, gc);
        gc.gridx = 0; gc.gridy = 1; form.add(new JLabel("Owner Name (Verify) *"), gc);
        gc.gridx = 1; form.add(ownerField, gc);
        gc.gridx = 0; gc.gridy = 2; form.add(new JLabel("Contact No (Verify) *"), gc);
        gc.gridx = 1; form.add(contactField, gc);

        JLabel note = new JLabel("<html><i>Verification is mandatory. Configured lost-ticket fee applies.</i></html>");
        gc.gridx = 0; gc.gridy = 3; gc.gridwidth = 2;
        form.add(note, gc);

        JButton recoverBtn = UIHelper.createPrimaryButton("Verify & Issue Replacement Ticket");
        gc.gridy = 4;
        form.add(recoverBtn, gc);

        recoverBtn.addActionListener(e -> UIHelper.runAsync(dialog.getRootPane(),
                () -> parkingManager.recoverLostTicket(vehField.getText(), ownerField.getText(), contactField.getText()),
                (ParkingTicket replacement) -> {
                    dialog.dispose();
                    UIHelper.showInfo(this, "Replacement Ticket Issued",
                            "Replacement Ticket ID: " + replacement.getTicketId()
                                    + "\nVehicle: " + replacement.getVehicleNumber()
                                    + "\nSlot: " + replacement.getSlotNumber()
                                    + "\nLost-ticket charge will be added at exit.");
                    searchField.setText(replacement.getTicketId());
                    searchVehicle(replacement.getTicketId());
                },
                err -> UIHelper.showError(dialog, err)));

        dialog.setContentPane(form);
        dialog.setVisible(true);
    }

    @Override
    public void refreshData() {
        updateReceivingUpiLabel();
        UIHelper.runAsync(this, transactionDAO::listActiveRecords,
                (List<ParkingRecord> records) -> {
                    activeModel.setRowCount(0);
                    for (ParkingRecord r : records) {
                        activeModel.addRow(new Object[]{
                                r.getTicketId(), r.getVehicleNumber(), r.getVehicleType().getDisplayName(),
                                r.getSlotNumber(), r.getOwnerName(), r.getEntryTime().format(DT_FMT)
                        });
                    }
                },
                err -> UIHelper.showError(this, err));
    }
}
