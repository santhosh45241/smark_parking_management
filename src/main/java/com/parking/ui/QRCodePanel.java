package com.parking.ui;

import com.parking.dao.MessageLogDAO;
import com.parking.dao.TransactionDAO;
import com.parking.model.MessageLog;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingTicket;
import com.parking.service.MessagingService;
import com.parking.service.MessagingService.DispatchResult;
import com.parking.service.QRCodeService;
import com.parking.util.PDFGenerator;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.image.BufferedImage;
import java.io.File;
import java.time.format.DateTimeFormatter;

/**
 * QR Ticket Viewer, Decoder, and Print/Export Center.
 */
public class QRCodePanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");

    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final MessageLogDAO messageLogDAO = new MessageLogDAO();
    private final QRCodeService qrCodeService = new QRCodeService();
    private final MessagingService messagingService = new MessagingService();

    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"Ticket ID", "Vehicle No", "Category", "Slot", "Entry Time", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(model);

    private final DefaultTableModel msgModel = new DefaultTableModel(
            new Object[]{"Log ID", "Vehicle No", "Mobile", "Ticket ID", "Channel", "Status", "Sent At"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable msgTable = new JTable(msgModel);

    private final JLabel qrLabel = new JLabel("Select an active ticket to preview QR", SwingConstants.CENTER);
    private final JLabel detailsLbl = new JLabel("<html><i>No ticket selected.</i></html>", SwingConstants.CENTER);
    private final JTextField decodeResultField = new JTextField(28);
    private final JPanel previewCard = UIHelper.createCardPanel(16);

    private ParkingTicket currentTicket;
    private ParkingRecord currentRecord;

    public QRCodePanel() {
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("QR Digital Tickets",
                "View active ZXing QR parking tickets, decode uploaded QR images, and export/print tickets"), BorderLayout.WEST);

        JButton scanFileBtn = UIHelper.createPrimaryButton("Scan / Verify QR Image");
        scanFileBtn.addActionListener(e -> scanQrFile());
        header.add(scanFileBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel split = new JPanel(new GridLayout(1, 2, 16, 16));
        split.setOpaque(false);

        JPanel tableCard = UIHelper.createCardPanel(14);
        tableCard.setLayout(new BorderLayout(8, 8));
        UIHelper.styleTable(table);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) {
                loadSelectedTicket();
            }
        });
        tableCard.add(new JLabel("Active Parking Tickets"), BorderLayout.NORTH);
        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        previewCard.setLayout(new BorderLayout(10, 10));
        qrLabel.setPreferredSize(new Dimension(240, 240));
        qrLabel.setBorder(BorderFactory.createLineBorder(ThemeManager.border()));
        previewCard.add(qrLabel, BorderLayout.NORTH);
        previewCard.add(detailsLbl, BorderLayout.CENTER);

        JPanel bottom = new JPanel(new BorderLayout(6, 6));
        bottom.setOpaque(false);
        decodeResultField.setEditable(false);
        decodeResultField.putClientProperty("JTextField.placeholderText", "Decoded QR payload appears here...");
        bottom.add(decodeResultField, BorderLayout.NORTH);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.CENTER, 8, 4));
        btns.setOpaque(false);
        JButton printBtn = UIHelper.createSecondaryButton("Print Ticket");
        JButton savePngBtn = UIHelper.createSecondaryButton("Save PNG");
        JButton savePdfBtn = UIHelper.createPrimaryButton("Save PDF");
        JButton sendMobileBtn = UIHelper.createPrimaryButton("Send to Mobile");
        printBtn.addActionListener(e -> {
            if (currentTicket != null) {
                UIHelper.printComponent(this, previewCard, "QR Ticket " + currentTicket.getTicketId());
            }
        });
        savePngBtn.addActionListener(e -> savePng());
        savePdfBtn.addActionListener(e -> savePdf());
        sendMobileBtn.addActionListener(e -> sendCurrentTicketToMobile());
        btns.add(printBtn);
        btns.add(savePngBtn);
        btns.add(savePdfBtn);
        btns.add(sendMobileBtn);
        bottom.add(btns, BorderLayout.SOUTH);

        previewCard.add(bottom, BorderLayout.SOUTH);

        split.add(tableCard);
        split.add(previewCard);

        JPanel msgCard = UIHelper.createCardPanel(14);
        msgCard.setLayout(new BorderLayout(8, 8));
        UIHelper.styleTable(msgTable);
        msgCard.add(new JLabel("Mobile Online QR & Greeting Dispatch Logs"), BorderLayout.NORTH);
        msgCard.add(new JScrollPane(msgTable), BorderLayout.CENTER);

        JTabbedPane tabs = new JTabbedPane();
        tabs.addTab("Active QR Tickets", split);
        tabs.addTab("Mobile Message Logs", msgCard);
        add(tabs, BorderLayout.CENTER);
    }

    private void loadSelectedTicket() {
        int row = table.getSelectedRow();
        if (row < 0) return;
        int mRow = table.convertRowIndexToModel(row);
        String ticketId = String.valueOf(model.getValueAt(mRow, 0));

        UIHelper.runAsync(this, () -> transactionDAO.findByTicketId(ticketId)
                        .orElseThrow(() -> new IllegalArgumentException("Ticket not found")),
                (ParkingRecord r) -> {
                    String activeId = r.getReplacementTicketId() != null ? r.getReplacementTicketId() : r.getTicketId();
                    String payload = qrCodeService.buildSafePayload(activeId, r.getVehicleNumber(), r.getSlotNumber());
                    BufferedImage img = qrCodeService.generateQrImage(payload, 230);

                    ParkingTicket t = new ParkingTicket();
                    t.setTicketId(activeId);
                    t.setVehicleNumber(r.getVehicleNumber());
                    t.setVehicleType(r.getVehicleType());
                    t.setSlotNumber(r.getSlotNumber());
                    t.setEntryTime(r.getEntryTime());
                    t.setQrPayload(payload);
                    t.setQrImage(img);
                    currentTicket = t;
                    currentRecord = r;

                    qrLabel.setText(null);
                    qrLabel.setIcon(new ImageIcon(img));
                    detailsLbl.setText("<html><center><b>Ticket:</b> " + activeId
                            + "<br><b>Vehicle:</b> " + r.getVehicleNumber() + " (" + r.getVehicleType().getDisplayName() + ")"
                            + "<br><b>Slot:</b> " + r.getSlotNumber()
                            + "<br><b>Entry:</b> " + r.getEntryTime().format(DT_FMT) + "</center></html>");
                    decodeResultField.setText(payload);
                }, err -> UIHelper.showError(this, err));
    }

    private void scanQrFile() {
        JFileChooser fc = new JFileChooser();
        if (fc.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            UIHelper.runAsync(this, () -> {
                String payload = qrCodeService.decodeQrFromFile(fc.getSelectedFile());
                String ticketId = qrCodeService.extractTicketId(payload);
                ParkingRecord rec = transactionDAO.findByTicketId(ticketId)
                        .orElseThrow(() -> new IllegalArgumentException("Ticket not found in database: " + ticketId));
                return new Object[]{payload, rec};
            }, res -> {
                String payload = (String) res[0];
                ParkingRecord rec = (ParkingRecord) res[1];
                decodeResultField.setText(payload);
                UIHelper.showInfo(this, "QR Verified",
                        "Valid Smart Parking Ticket\nTicket ID: " + rec.getTicketId()
                                + "\nVehicle: " + rec.getVehicleNumber()
                                + "\nSlot: " + rec.getSlotNumber()
                                + "\nStatus: " + rec.getRecordStatus());
            }, err -> UIHelper.showError(this, err));
        }
    }

    private void savePng() {
        if (currentTicket == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(currentTicket.getTicketId() + ".png"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                qrCodeService.saveQrImage(currentTicket.getQrPayload(), fc.getSelectedFile(), 320);
                UIHelper.showInfo(this, "Saved", "QR image saved.");
            } catch (Exception ex) {
                UIHelper.showError(this, ex);
            }
        }
    }

    private void savePdf() {
        if (currentTicket == null) return;
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(currentTicket.getTicketId() + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                PDFGenerator.generateTicketPdf(currentTicket, fc.getSelectedFile());
                UIHelper.showInfo(this, "Saved", "Ticket PDF saved.");
            } catch (Exception ex) {
                UIHelper.showError(this, ex);
            }
        }
    }

    private void sendCurrentTicketToMobile() {
        if (currentTicket == null || currentRecord == null) {
            UIHelper.showError(this, "No Ticket Selected", "Select an active ticket from the table first.");
            return;
        }
        UIHelper.runAsync(this,
                () -> messagingService.dispatchEntryGreetingAndQr(
                        currentTicket, currentRecord.getOwnerName(), currentRecord.getContactNumber()),
                (DispatchResult res) -> {
                    refreshData();
                    int choice = javax.swing.JOptionPane.showOptionDialog(
                            this,
                            "Online QR & Greeting prepared for " + res.getLog().getMobileNumber()
                                    + "\nChannel: " + res.getLog().getDeliveryChannel()
                                    + "\n\n" + res.getLog().getGreetingMessage(),
                            "Mobile QR & Greeting Sent",
                            javax.swing.JOptionPane.YES_NO_OPTION,
                            javax.swing.JOptionPane.INFORMATION_MESSAGE,
                            null,
                            new Object[]{"Open WhatsApp", "Close"},
                            "Open WhatsApp"
                    );
                    if (choice == 0 && Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                        try {
                            Desktop.getDesktop().browse(res.getWhatsAppUri());
                        } catch (Exception ex) {
                            UIHelper.showError(this, ex);
                        }
                    }
                },
                err -> UIHelper.showError(this, err));
    }

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> new Object[]{
                        transactionDAO.listActiveRecords(),
                        messageLogDAO.listRecent(100)
                },
                res -> {
                    @SuppressWarnings("unchecked")
                    java.util.List<ParkingRecord> list = (java.util.List<ParkingRecord>) res[0];
                    @SuppressWarnings("unchecked")
                    java.util.List<MessageLog> logs = (java.util.List<MessageLog>) res[1];

                    model.setRowCount(0);
                    for (ParkingRecord r : list) {
                        String id = r.getReplacementTicketId() != null ? r.getReplacementTicketId() : r.getTicketId();
                        model.addRow(new Object[]{
                                id, r.getVehicleNumber(), r.getVehicleType().getDisplayName(),
                                r.getSlotNumber(), r.getEntryTime().format(DT_FMT), r.getRecordStatus().name()
                        });
                    }

                    msgModel.setRowCount(0);
                    for (MessageLog m : logs) {
                        msgModel.addRow(new Object[]{
                                m.getLogId(), m.getVehicleNumber(), m.getMobileNumber(),
                                m.getTicketId(), m.getDeliveryChannel(), m.getDeliveryStatus(),
                                m.getSentAt() != null ? m.getSentAt().format(DT_FMT) : "-"
                        });
                    }
                }, err -> UIHelper.showError(this, err));
    }
}
