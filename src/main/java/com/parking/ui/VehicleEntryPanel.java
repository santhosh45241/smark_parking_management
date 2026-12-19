package com.parking.ui;

import com.parking.dao.ParkingSlotDAO;
import com.parking.dao.TransactionDAO;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.ParkingRate;
import com.parking.model.ParkingSlot;
import com.parking.model.ParkingTicket;
import com.parking.model.Vehicle;
import com.parking.model.VehicleType;
import com.parking.service.MessagingService;
import com.parking.service.MessagingService.DispatchResult;
import com.parking.service.ParkingManager;
import com.parking.service.QRCodeService;
import com.parking.util.PDFGenerator;

import javax.imageio.ImageIO;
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
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Desktop;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Vehicle Entry Registration Panel with automatic compatible slot allocation and QR ticket generation.
 */
public class VehicleEntryPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("HH:mm:ss");
    private static final DateTimeFormatter FULL_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");

    private final ParkingManager parkingManager = new ParkingManager();
    private final ParkingSlotDAO slotDAO = new ParkingSlotDAO();
    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final QRCodeService qrCodeService = new QRCodeService();
    private final MessagingService messagingService = new MessagingService();
    private final Runnable onDataChanged;

    private final JTextField regNumberField = new JTextField(14);
    private final JComboBox<VehicleType> vehicleTypeBox = new JComboBox<>(VehicleType.values());
    private final JComboBox<String> slotPreferenceBox = new JComboBox<>();
    private final JTextField ownerNameField = new JTextField(14);
    private final JTextField contactField = new JTextField(14);
    private final JCheckBox autoEntryTimeBox = new JCheckBox("Auto Current Registration Time", true);
    private final JTextField entryDateField = new JTextField(9);
    private final JTextField entryTimeField = new JTextField(9);
    private final JTextField blockMinutesField = new JTextField("60", 4);
    private final JTextField firstRateField = new JTextField("30.00", 5);
    private final JTextField additionalRateField = new JTextField("20.00", 5);
    private final JCheckBox sendMobileQrBox = new JCheckBox("Send Online QR & Greeting to Mobile Number", true);
    private final JLabel availabilityHint = new JLabel("Checking compatible slots...");
    private final JButton registerBtn = UIHelper.createPrimaryButton("Register & Allocate Slot");

    // Ticket preview card
    private final JPanel ticketCard = UIHelper.createCardPanel(20);
    private final JLabel qrImageLabel = new JLabel("QR Ticket Preview", SwingConstants.CENTER);
    private final JLabel ticketIdLbl = new JLabel("-");
    private final JLabel ticketVehicleLbl = new JLabel("-");
    private final JLabel ticketSlotLbl = new JLabel("-");
    private final JLabel ticketTimeLbl = new JLabel("-");
    private final JLabel ticketGuideLbl = new JLabel("<html><i>Register a vehicle to generate a digital QR parking ticket.</i></html>");
    private final JButton printTicketBtn = UIHelper.createSecondaryButton("Print Ticket");
    private final JButton savePngBtn = UIHelper.createSecondaryButton("Save QR PNG");
    private final JButton savePdfBtn = UIHelper.createSecondaryButton("Save Ticket PDF");
    private final JButton sendQrMsgBtn = UIHelper.createPrimaryButton("Send QR & Greeting");

    private ParkingTicket latestTicket;
    private String latestOwnerName;
    private String latestMobileNumber;

    public VehicleEntryPanel(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
        startClock();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Vehicle Entry & Smart Slot Allocation",
                "Validate vehicle registration, auto-allocate compatible parking bay, and issue QR ticket"), BorderLayout.WEST);
        JButton linkWaBtn = UIHelper.createSecondaryButton("Link WhatsApp (QR)");
        linkWaBtn.addActionListener(e -> WhatsAppLinkDialog.showDialog(this, null));
        header.add(linkWaBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel body = new JPanel(new GridLayout(1, 2, 16, 16));
        body.setOpaque(false);

        // Left: Registration Form Card
        JPanel formCard = UIHelper.createCardPanel(16);
        formCard.setLayout(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(4, 5, 4, 5);
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.anchor = GridBagConstraints.WEST;

        int row = 0;
        addField(formCard, gc, row++, "Vehicle Registration No *", regNumberField);
        regNumberField.putClientProperty("JTextField.placeholderText", "e.g. TN01AB1234");

        addField(formCard, gc, row++, "Vehicle Category *", vehicleTypeBox);
        addField(formCard, gc, row++, "Slot Allocation Mode", slotPreferenceBox);
        addField(formCard, gc, row++, "Owner Name *", ownerNameField);
        ownerNameField.putClientProperty("JTextField.placeholderText", "Full name of driver/owner");

        addField(formCard, gc, row++, "Contact Number *", contactField);
        contactField.putClientProperty("JTextField.placeholderText", "10-digit mobile e.g. 9876543210");

        entryDateField.setEditable(false);
        entryTimeField.setEditable(false);
        autoEntryTimeBox.setOpaque(false);
        autoEntryTimeBox.addActionListener(e -> {
            boolean auto = autoEntryTimeBox.isSelected();
            entryDateField.setEditable(!auto);
            entryTimeField.setEditable(!auto);
            if (auto) {
                updateTimestampFields();
            }
        });

        gc.gridx = 0; gc.gridy = row++; gc.gridwidth = 2;
        formCard.add(autoEntryTimeBox, gc);
        addField(formCard, gc, row++, "Entry Date (YYYY-MM-DD)", entryDateField);
        addField(formCard, gc, row++, "Entry Time (HH:mm:ss)", entryTimeField);

        JPanel rateRow = new JPanel(new GridLayout(1, 3, 6, 0));
        rateRow.setOpaque(false);
        rateRow.add(labeledMini("Mins", blockMinutesField));
        rateRow.add(labeledMini("1st ₹", firstRateField));
        rateRow.add(labeledMini("Extra ₹", additionalRateField));
        addField(formCard, gc, row++, "Tariff (Editable) *", rateRow);

        gc.gridx = 0;
        gc.gridy = row++;
        gc.gridwidth = 2;
        sendMobileQrBox.setOpaque(false);
        sendMobileQrBox.setFont(new Font("Segoe UI", Font.BOLD, 12));
        formCard.add(sendMobileQrBox, gc);

        gc.gridx = 0;
        gc.gridy = row++;
        gc.gridwidth = 2;
        availabilityHint.setFont(new Font("Segoe UI", Font.BOLD, 12));
        availabilityHint.setForeground(ThemeManager.EMERALD_DARK);
        formCard.add(availabilityHint, gc);

        gc.gridy = row++;
        gc.insets = new Insets(14, 6, 6, 6);
        JPanel btnBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        btnBar.setOpaque(false);
        registerBtn.setPreferredSize(new Dimension(210, 38));
        JButton clearBtn = UIHelper.createSecondaryButton("Clear");
        clearBtn.addActionListener(e -> clearForm());
        btnBar.add(registerBtn);
        btnBar.add(clearBtn);
        formCard.add(btnBar, gc);

        // Right: QR Ticket Preview Card
        ticketCard.setLayout(new BorderLayout(10, 10));
        JLabel tTitle = new JLabel("Digital QR Parking Ticket", SwingConstants.CENTER);
        tTitle.setFont(new Font("Segoe UI", Font.BOLD, 16));
        tTitle.setForeground(ThemeManager.EMERALD_DARK);
        ticketCard.add(tTitle, BorderLayout.NORTH);

        JPanel centerTicket = new JPanel(new BorderLayout(10, 10));
        centerTicket.setOpaque(false);
        qrImageLabel.setPreferredSize(new Dimension(220, 220));
        qrImageLabel.setBorder(BorderFactory.createLineBorder(ThemeManager.border()));
        centerTicket.add(qrImageLabel, BorderLayout.NORTH);

        JPanel details = new JPanel(new GridLayout(5, 2, 6, 6));
        details.setOpaque(false);
        details.add(boldLbl("Ticket ID:"));
        details.add(ticketIdLbl);
        details.add(boldLbl("Vehicle Number:"));
        details.add(ticketVehicleLbl);
        details.add(boldLbl("Assigned Slot:"));
        details.add(ticketSlotLbl);
        details.add(boldLbl("Entry Timestamp:"));
        details.add(ticketTimeLbl);
        details.add(boldLbl("Smart Guideline:"));
        details.add(ticketGuideLbl);
        centerTicket.add(details, BorderLayout.CENTER);
        ticketCard.add(centerTicket, BorderLayout.CENTER);

        JPanel ticketBtns = new JPanel(new GridLayout(2, 2, 8, 6));
        ticketBtns.setOpaque(false);
        printTicketBtn.setEnabled(false);
        savePngBtn.setEnabled(false);
        savePdfBtn.setEnabled(false);
        sendQrMsgBtn.setEnabled(false);
        ticketBtns.add(printTicketBtn);
        ticketBtns.add(savePngBtn);
        ticketBtns.add(savePdfBtn);
        ticketBtns.add(sendQrMsgBtn);
        ticketCard.add(ticketBtns, BorderLayout.SOUTH);

        javax.swing.JScrollPane formScroll = new javax.swing.JScrollPane(formCard);
        formScroll.setBorder(null);
        formScroll.setOpaque(false);
        formScroll.getViewport().setOpaque(false);
        formScroll.getVerticalScrollBar().setUnitIncrement(14);

        body.add(formScroll);
        body.add(ticketCard);
        add(body, BorderLayout.CENTER);

        vehicleTypeBox.addActionListener(e -> updateSlotPreferenceOptions());
        registerBtn.addActionListener(e -> submitEntry());
        printTicketBtn.addActionListener(e -> {
            if (latestTicket != null) {
                UIHelper.printComponent(this, ticketCard, "Parking Ticket " + latestTicket.getTicketId());
            }
        });
        savePngBtn.addActionListener(e -> saveQrPng());
        savePdfBtn.addActionListener(e -> saveTicketPdf());
        sendQrMsgBtn.addActionListener(e -> {
            if (latestTicket != null && latestMobileNumber != null) {
                dispatchAndShowMobileGreeting(latestTicket, latestOwnerName, latestMobileNumber);
            }
        });

        updateSlotPreferenceOptions();
    }

    private void startClock() {
        updateTimestampFields();
        new Timer(1000, e -> updateTimestampFields()).start();
    }

    private void updateTimestampFields() {
        if (!autoEntryTimeBox.isSelected()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        entryDateField.setText(now.format(DATE_FMT));
        entryTimeField.setText(now.format(TIME_FMT));
    }

    private void addField(JPanel panel, GridBagConstraints gc, int row, String label, java.awt.Component comp) {
        gc.gridwidth = 1;
        gc.gridx = 0;
        gc.gridy = row;
        gc.weightx = 0.35;
        JLabel lbl = new JLabel(label);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        panel.add(lbl, gc);

        gc.gridx = 1;
        gc.weightx = 0.65;
        panel.add(comp, gc);
    }

    private JPanel labeledMini(String label, java.awt.Component comp) {
        JPanel p = new JPanel(new BorderLayout(4, 0));
        p.setOpaque(false);
        JLabel l = new JLabel(label);
        l.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        p.add(l, BorderLayout.WEST);
        p.add(comp, BorderLayout.CENTER);
        return p;
    }

    private JLabel boldLbl(String text) {
        JLabel l = new JLabel(text);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        return l;
    }

    private void updateSlotPreferenceOptions() {
        VehicleType type = (VehicleType) vehicleTypeBox.getSelectedItem();
        if (type == null) {
            return;
        }
        slotPreferenceBox.removeAllItems();
        slotPreferenceBox.addItem("Auto-Allocate Best Slot");
        Vehicle sample = Vehicle.create(type, "TEMP0001", "Temp", "9876543210");
        for (SlotType st : sample.getCompatibleSlotTypes()) {
            slotPreferenceBox.addItem(st.name() + " (" + st.getDisplayName() + ")");
        }
        refreshAvailabilityHint(sample.getCompatibleSlotTypes());
        refreshTariffDefaults(type);
    }

    private void refreshTariffDefaults(VehicleType type) {
        UIHelper.runAsync(this, () -> transactionDAO.getRateForType(type)
                        .orElse(new ParkingRate(type, 60, new BigDecimal("20.00"), new BigDecimal("10.00"))),
                rate -> {
                    blockMinutesField.setText(String.valueOf(rate.getBlockMinutes()));
                    firstRateField.setText(rate.getFirstHourRate().toPlainString());
                    additionalRateField.setText(rate.getAdditionalHourRate().toPlainString());
                }, err -> {});
    }

    private void refreshAvailabilityHint(List<SlotType> compatible) {
        UIHelper.runAsync(this, () -> slotDAO.findAvailableByTypes(compatible),
                slots -> {
                    if (slots.isEmpty()) {
                        availabilityHint.setForeground(ThemeManager.OCCUPIED_RED);
                        availabilityHint.setText("PARKING FULL: No compatible slots available right now.");
                    } else {
                        availabilityHint.setForeground(ThemeManager.EMERALD_DARK);
                        String nextSlot = slots.get(0).getSlotNumber();
                        availabilityHint.setText(slots.size() + " compatible slot(s) available (Next auto-slot: " + nextSlot + ")");
                    }
                },
                err -> availabilityHint.setText("Unable to check slot availability."));
    }

    private void submitEntry() {
        VehicleType type = (VehicleType) vehicleTypeBox.getSelectedItem();
        String regNo = regNumberField.getText();
        String owner = ownerNameField.getText();
        String contact = contactField.getText();
        Vehicle vehicle = Vehicle.create(type, regNo, owner, contact);

        SlotType preferred = null;
        String selPref = (String) slotPreferenceBox.getSelectedItem();
        if (selPref != null && !selPref.startsWith("Auto-Allocate")) {
            preferred = SlotType.valueOf(selPref.split(" ")[0]);
        }
        final SlotType finalPreferred = preferred;

        LocalDateTime parsedEntryTime;
        int parsedBlockMins;
        BigDecimal parsedFirstRate;
        BigDecimal parsedAddRate;
        try {
            if (autoEntryTimeBox.isSelected()) {
                parsedEntryTime = LocalDateTime.now();
            } else {
                LocalDate d = LocalDate.parse(entryDateField.getText().trim(), DATE_FMT);
                String tRaw = entryTimeField.getText().trim();
                if (tRaw.length() == 5) {
                    tRaw = tRaw + ":00";
                }
                LocalTime t = LocalTime.parse(tRaw, TIME_FMT);
                parsedEntryTime = LocalDateTime.of(d, t);
            }
            parsedBlockMins = Integer.parseInt(blockMinutesField.getText().trim());
            parsedFirstRate = new BigDecimal(firstRateField.getText().trim());
            parsedAddRate = new BigDecimal(additionalRateField.getText().trim());
            if (parsedBlockMins <= 0 || parsedFirstRate.signum() < 0 || parsedAddRate.signum() < 0) {
                throw new IllegalArgumentException("Tariff minutes must be > 0 and amounts >= 0.");
            }
        } catch (Exception ex) {
            UIHelper.showError(this, "Invalid Entry Time or Tariff",
                    "Check Entry Date (YYYY-MM-DD), Time (HH:mm:ss), and Tariff numbers.\n" + ex.getMessage());
            return;
        }

        registerBtn.setEnabled(false);
        final boolean autoSend = sendMobileQrBox.isSelected();
        UIHelper.runAsync(this,
                () -> parkingManager.registerVehicleEntry(vehicle, finalPreferred, parsedEntryTime,
                        parsedBlockMins, parsedFirstRate, parsedAddRate),
                ticket -> {
                    registerBtn.setEnabled(true);
                    latestTicket = ticket;
                    latestOwnerName = vehicle.getOwnerName();
                    latestMobileNumber = vehicle.getContactNumber();
                    displayTicket(ticket, vehicle.getParkingGuideline());
                    clearForm();
                    refreshData();
                    if (onDataChanged != null) {
                        onDataChanged.run();
                    }
                    if (autoSend) {
                        dispatchAndShowMobileGreeting(ticket, latestOwnerName, latestMobileNumber);
                    } else {
                        UIHelper.showInfo(this, "Vehicle Registered",
                                "Vehicle " + ticket.getVehicleNumber() + " assigned to slot "
                                        + ticket.getSlotNumber() + ".\nTicket ID: " + ticket.getTicketId());
                    }
                },
                err -> {
                    registerBtn.setEnabled(true);
                    UIHelper.showError(this, err);
                });
    }

    private void dispatchAndShowMobileGreeting(ParkingTicket ticket, String ownerName, String mobileNumber) {
        UIHelper.runAsync(this,
                () -> messagingService.dispatchEntryGreetingAndQr(ticket, ownerName, mobileNumber),
                this::showMobileDispatchDialog,
                err -> UIHelper.showError(this, err));
    }

    private void showMobileDispatchDialog(DispatchResult result) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                "Online QR & Greeting Sent to " + result.getLog().getMobileNumber(),
                JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(620, 580);
        dialog.setLocationRelativeTo(this);

        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JLabel statusLbl = new JLabel("<html><b>Vehicle:</b> " + result.getLog().getVehicleNumber()
                + " &nbsp;|&nbsp; <b>Mobile:</b> " + result.getLog().getMobileNumber()
                + " &nbsp;|&nbsp; <b>Channel:</b> " + result.getLog().getDeliveryChannel()
                + " (" + result.getLog().getDeliveryStatus() + ")</html>");
        statusLbl.setForeground(ThemeManager.EMERALD_DARK);
        root.add(statusLbl, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(10, 10));
        JLabel passPreview = new JLabel(new ImageIcon(result.getPassCardImage()), SwingConstants.CENTER);
        passPreview.setBorder(BorderFactory.createLineBorder(ThemeManager.border()));
        center.add(passPreview, BorderLayout.NORTH);

        JTextArea msgArea = new JTextArea(result.getLog().getGreetingMessage());
        msgArea.setEditable(false);
        msgArea.setLineWrap(true);
        msgArea.setWrapStyleWord(true);
        msgArea.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        center.add(new JScrollPane(msgArea), BorderLayout.CENTER);
        root.add(center, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 4));
        JButton whatsappBtn = UIHelper.createPrimaryButton("Send via WhatsApp");
        JButton copyBtn = UIHelper.createSecondaryButton("Copy Greeting & QR Link");
        JButton savePassBtn = UIHelper.createSecondaryButton("Save QR Pass PNG");
        JButton closeBtn = UIHelper.createSecondaryButton("Done");

        whatsappBtn.addActionListener(e -> {
            try {
                if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                    Desktop.getDesktop().browse(result.getWhatsAppUri());
                } else {
                    UIHelper.showInfo(dialog, "WhatsApp Link", result.getWhatsAppUri().toString());
                }
            } catch (Exception ex) {
                UIHelper.showError(dialog, ex);
            }
        });
        copyBtn.addActionListener(e -> {
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new java.awt.datatransfer.StringSelection(result.getLog().getGreetingMessage()), null);
            UIHelper.showInfo(dialog, "Copied", "Greeting message and online QR link copied to clipboard.");
        });
        savePassBtn.addActionListener(e -> {
            JFileChooser fc = new JFileChooser();
            fc.setSelectedFile(new File(result.getLog().getVehicleNumber() + "_QR_Pass.png"));
            if (fc.showSaveDialog(dialog) == JFileChooser.APPROVE_OPTION) {
                try {
                    ImageIO.write(result.getPassCardImage(), "PNG", fc.getSelectedFile());
                    UIHelper.showInfo(dialog, "Saved", "Digital QR Pass image saved.");
                } catch (Exception ex) {
                    UIHelper.showError(dialog, ex);
                }
            }
        });
        closeBtn.addActionListener(e -> dialog.dispose());

        btns.add(whatsappBtn);
        btns.add(copyBtn);
        btns.add(savePassBtn);
        btns.add(closeBtn);
        root.add(btns, BorderLayout.SOUTH);

        dialog.setContentPane(root);
        dialog.setVisible(true);
    }

    private void displayTicket(ParkingTicket ticket, String guideline) {
        if (ticket.getQrImage() != null) {
            qrImageLabel.setText(null);
            qrImageLabel.setIcon(new ImageIcon(ticket.getQrImage()));
        }
        ticketIdLbl.setText(ticket.getTicketId());
        ticketVehicleLbl.setText(ticket.getVehicleNumber() + " (" + ticket.getVehicleType().getDisplayName() + ")");
        ticketSlotLbl.setText(ticket.getSlotNumber());
        ticketSlotLbl.setForeground(ThemeManager.EMERALD_DARK);
        ticketSlotLbl.setFont(new Font("Segoe UI", Font.BOLD, 14));
        ticketTimeLbl.setText(ticket.getEntryTime().format(FULL_FMT));
        ticketGuideLbl.setText("<html>" + guideline + "</html>");
        printTicketBtn.setEnabled(true);
        savePngBtn.setEnabled(true);
        savePdfBtn.setEnabled(true);
        sendQrMsgBtn.setEnabled(true);
    }

    private void saveQrPng() {
        if (latestTicket == null) {
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(latestTicket.getTicketId() + ".png"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                qrCodeService.saveQrImage(latestTicket.getQrPayload(), fc.getSelectedFile(), 320);
                UIHelper.showInfo(this, "Saved", "QR Ticket image saved to " + fc.getSelectedFile().getAbsolutePath());
            } catch (Exception ex) {
                UIHelper.showError(this, ex);
            }
        }
    }

    private void saveTicketPdf() {
        if (latestTicket == null) {
            return;
        }
        JFileChooser fc = new JFileChooser();
        fc.setSelectedFile(new File(latestTicket.getTicketId() + ".pdf"));
        if (fc.showSaveDialog(this) == JFileChooser.APPROVE_OPTION) {
            try {
                PDFGenerator.generateTicketPdf(latestTicket, fc.getSelectedFile());
                UIHelper.showInfo(this, "Saved", "Ticket PDF saved to " + fc.getSelectedFile().getAbsolutePath());
            } catch (Exception ex) {
                UIHelper.showError(this, ex);
            }
        }
    }

    private void clearForm() {
        regNumberField.setText("");
        ownerNameField.setText("");
        contactField.setText("");
        updateTimestampFields();
    }

    @Override
    public void refreshData() {
        updateSlotPreferenceOptions();
    }
}
