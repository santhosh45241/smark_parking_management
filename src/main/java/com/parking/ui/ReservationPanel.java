package com.parking.ui;

import com.parking.dao.ParkingSlotDAO;
import com.parking.model.DomainEnums.ReservationStatus;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.ParkingSlot;
import com.parking.model.ParkingTicket;
import com.parking.model.Reservation;
import com.parking.model.Vehicle;
import com.parking.model.VehicleType;
import com.parking.service.AuthenticationService;
import com.parking.service.ReservationService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSpinner;
import javax.swing.JTable;
import javax.swing.JTextField;
import javax.swing.SpinnerDateModel;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Date;
import java.util.List;

/**
 * Advance Parking Reservation Management Panel with overlap prevention, expiry sweep, and check-in conversion.
 */
public class ReservationPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");

    private final ReservationService reservationService = new ReservationService();
    private final ParkingSlotDAO slotDAO = new ParkingSlotDAO();
    private final Runnable onDataChanged;

    private final JTextField vehField = new JTextField(16);
    private final JComboBox<VehicleType> vehTypeBox = new JComboBox<>(VehicleType.values());
    private final JTextField ownerField = new JTextField(16);
    private final JTextField contactField = new JTextField(16);
    private final JComboBox<SlotType> categoryBox = new JComboBox<>(SlotType.values());
    private final JComboBox<SlotOption> slotBox = new JComboBox<>();
    private final JSpinner arrivalSpinner;
    private final JSpinner departureSpinner;
    private final JCheckBox requestApprovalBox = new JCheckBox("Submit as Pending Request (Requires Admin Approval)", false);

    private final DefaultTableModel model = new DefaultTableModel(
            new Object[]{"ID", "Vehicle No", "Category", "Owner", "Slot", "Arrival", "Departure", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable table = new JTable(model);

    private record SlotOption(long slotId, String label) {
        @Override public String toString() { return label; }
    }

    public ReservationPanel(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;

        LocalDateTime now = LocalDateTime.now().plusMinutes(15);
        Date startInit = Date.from(now.atZone(ZoneId.systemDefault()).toInstant());
        Date endInit = Date.from(now.plusHours(2).atZone(ZoneId.systemDefault()).toInstant());
        arrivalSpinner = new JSpinner(new SpinnerDateModel(startInit, null, null, java.util.Calendar.MINUTE));
        arrivalSpinner.setEditor(new JSpinner.DateEditor(arrivalSpinner, "dd-MMM-yyyy HH:mm"));
        departureSpinner = new JSpinner(new SpinnerDateModel(endInit, null, null, java.util.Calendar.MINUTE));
        departureSpinner.setEditor(new JSpinner.DateEditor(departureSpinner, "dd-MMM-yyyy HH:mm"));

        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Advance Parking Reservations",
                "Book slots in advance, prevent overlaps, auto-expire overdue bookings, and check in arrivals"), BorderLayout.WEST);

        JPanel topBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        topBtns.setOpaque(false);
        JButton copyLinkBtn = UIHelper.createSecondaryButton("Copy User Booking Link");
        copyLinkBtn.addActionListener(e -> {
            String url = "https://smark-parking-management.vercel.app/reserve";
            java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                    new java.awt.datatransfer.StringSelection(url), null);
            UIHelper.showInfo(this, "Booking Link Copied",
                    "Share this reservation link with customers:\n" + url);
        });
        JButton expireBtn = UIHelper.createSecondaryButton("Expire Overdue Now");
        expireBtn.addActionListener(e -> runExpiryCheck());
        topBtns.add(copyLinkBtn);
        topBtns.add(expireBtn);
        header.add(topBtns, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel split = new JPanel(new BorderLayout(16, 16));
        split.setOpaque(false);

        // Top Booking Form Card
        JPanel formCard = UIHelper.createCardPanel(16);
        formCard.setLayout(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(5, 8, 5, 8);
        gc.fill = GridBagConstraints.HORIZONTAL;

        addPair(formCard, gc, 0, 0, "Vehicle Number *", vehField);
        addPair(formCard, gc, 0, 2, "Vehicle Category *", vehTypeBox);
        addPair(formCard, gc, 1, 0, "Owner Name *", ownerField);
        addPair(formCard, gc, 1, 2, "Contact Number *", contactField);
        addPair(formCard, gc, 2, 0, "Parking Category *", categoryBox);
        addPair(formCard, gc, 2, 2, "Available Slot *", slotBox);
        addPair(formCard, gc, 3, 0, "Expected Arrival *", arrivalSpinner);
        addPair(formCard, gc, 3, 2, "Expected Departure *", departureSpinner);

        JButton bookBtn = UIHelper.createPrimaryButton("Submit Reservation");
        bookBtn.addActionListener(e -> createReservation());
        gc.gridx = 0; gc.gridy = 4; gc.gridwidth = 4;
        JPanel btnRow = new JPanel(new BorderLayout());
        btnRow.setOpaque(false);
        requestApprovalBox.setOpaque(false);
        boolean isAdmin = AuthenticationService.getCurrentSession() != null
                && AuthenticationService.getCurrentSession().isAdmin();
        if (!isAdmin) {
            requestApprovalBox.setSelected(true);
            requestApprovalBox.setEnabled(false);
        }
        btnRow.add(requestApprovalBox, BorderLayout.WEST);
        btnRow.add(bookBtn, BorderLayout.EAST);
        formCard.add(btnRow, gc);

        // Bottom Reservations Table Card
        JPanel tableCard = UIHelper.createCardPanel(14);
        tableCard.setLayout(new BorderLayout(8, 8));
        UIHelper.styleTable(table);

        JPanel actionRow = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        actionRow.setOpaque(false);
        JButton approveBtn = UIHelper.createPrimaryButton("Approve Request");
        JButton rejectBtn = UIHelper.createDangerButton("Reject Request");
        JButton checkInBtn = UIHelper.createPrimaryButton("Check-In Arrival (Convert to Active)");
        JButton modifyBtn = UIHelper.createSecondaryButton("Modify Time (+1h)");
        JButton cancelBtn = UIHelper.createDangerButton("Cancel Reservation");

        approveBtn.setEnabled(isAdmin);
        rejectBtn.setEnabled(isAdmin);
        approveBtn.addActionListener(e -> approveSelected());
        rejectBtn.addActionListener(e -> rejectSelected());
        checkInBtn.addActionListener(e -> checkInSelected());
        modifyBtn.addActionListener(e -> extendSelectedReservation());
        cancelBtn.addActionListener(e -> cancelSelected());

        actionRow.add(approveBtn);
        actionRow.add(rejectBtn);
        actionRow.add(checkInBtn);
        actionRow.add(modifyBtn);
        actionRow.add(cancelBtn);

        tableCard.add(actionRow, BorderLayout.NORTH);
        tableCard.add(new JScrollPane(table), BorderLayout.CENTER);

        split.add(formCard, BorderLayout.NORTH);
        split.add(tableCard, BorderLayout.CENTER);
        add(split, BorderLayout.CENTER);

        vehTypeBox.addActionListener(e -> syncCategoryWithVehicleType());
        categoryBox.addActionListener(e -> loadCompatibleSlots());
        syncCategoryWithVehicleType();
    }

    private void addPair(JPanel panel, GridBagConstraints gc, int row, int colStart, String label, java.awt.Component comp) {
        gc.gridwidth = 1;
        gc.gridy = row;
        gc.gridx = colStart;
        gc.weightx = 0.15;
        JLabel l = new JLabel(label);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        panel.add(l, gc);
        gc.gridx = colStart + 1;
        gc.weightx = 0.35;
        panel.add(comp, gc);
    }

    private void syncCategoryWithVehicleType() {
        VehicleType vt = (VehicleType) vehTypeBox.getSelectedItem();
        if (vt != null) {
            Vehicle sample = Vehicle.create(vt, "TEMP0001", "Temp", "9876543210");
            categoryBox.setSelectedItem(sample.getPreferredSlotType());
            loadCompatibleSlots();
        }
    }

    private void loadCompatibleSlots() {
        SlotType cat = (SlotType) categoryBox.getSelectedItem();
        if (cat == null) {
            return;
        }
        UIHelper.runAsync(this, () -> slotDAO.findAllWithDetails().stream()
                        .filter(s -> s.getSlotType() == cat && s.getSlotStatus() != SlotStatus.DISABLED)
                        .toList(),
                slots -> {
                    slotBox.removeAllItems();
                    for (ParkingSlot s : slots) {
                        slotBox.addItem(new SlotOption(s.getSlotId(),
                                s.getSlotNumber() + " (" + s.getSlotStatus().getDisplayName() + ")"));
                    }
                }, err -> UIHelper.showError(this, err));
    }

    private void createReservation() {
        SlotOption selectedSlot = (SlotOption) slotBox.getSelectedItem();
        if (selectedSlot == null) {
            UIHelper.showError(this, "No Slot", "No compatible parking slots available in this category.");
            return;
        }
        VehicleType vt = (VehicleType) vehTypeBox.getSelectedItem();
        Vehicle v = Vehicle.create(vt, vehField.getText(), ownerField.getText(), contactField.getText());
        LocalDateTime start = LocalDateTime.ofInstant(((Date) arrivalSpinner.getValue()).toInstant(), ZoneId.systemDefault());
        LocalDateTime end = LocalDateTime.ofInstant(((Date) departureSpinner.getValue()).toInstant(), ZoneId.systemDefault());

        boolean pending = requestApprovalBox.isSelected();
        UIHelper.runAsync(this, () -> reservationService.createReservation(v, selectedSlot.slotId(), start, end, pending),
                res -> {
                    UIHelper.showInfo(this, pending ? "Request Submitted" : "Reservation Confirmed",
                            (pending ? "Reservation request #" : "Reservation #") + res.getReservationId()
                                    + (pending ? " sent for Admin approval" : " confirmed")
                                    + " for " + res.getVehicleNumber() + " (Slot " + res.getSlotNumber() + ").");
                    vehField.setText("");
                    ownerField.setText("");
                    contactField.setText("");
                    refreshData();
                    if (onDataChanged != null) {
                        onDataChanged.run();
                    }
                }, err -> UIHelper.showError(this, err));
    }

    private void approveSelected() {
        Long id = getSelectedReservationId();
        if (id == null) return;
        UIHelper.runAsync(this, () -> {
            reservationService.approveReservation(id);
            return null;
        }, ok -> {
            UIHelper.showInfo(this, "Approved", "Reservation #" + id + " approved and slot reserved.");
            refreshData();
            if (onDataChanged != null) {
                onDataChanged.run();
            }
        }, err -> UIHelper.showError(this, err));
    }

    private void rejectSelected() {
        Long id = getSelectedReservationId();
        if (id == null) return;
        if (!UIHelper.confirm(this, "Reject Reservation", "Reject reservation request #" + id + "?")) {
            return;
        }
        UIHelper.runAsync(this, () -> {
            reservationService.rejectReservation(id);
            return null;
        }, ok -> {
            refreshData();
            if (onDataChanged != null) {
                onDataChanged.run();
            }
        }, err -> UIHelper.showError(this, err));
    }

    private Long getSelectedReservationId() {
        int row = table.getSelectedRow();
        if (row < 0) {
            UIHelper.showError(this, "Selection Required", "Please select a reservation from the table.");
            return null;
        }
        int modelRow = table.convertRowIndexToModel(row);
        return Long.parseLong(String.valueOf(model.getValueAt(modelRow, 0)));
    }

    private void checkInSelected() {
        Long id = getSelectedReservationId();
        if (id == null) return;
        UIHelper.runAsync(this, () -> reservationService.checkInReservation(id),
                (ParkingTicket ticket) -> {
                    UIHelper.showInfo(this, "Checked In",
                            "Reservation converted to active parking!\nTicket: " + ticket.getTicketId()
                                    + "\nSlot: " + ticket.getSlotNumber());
                    refreshData();
                    if (onDataChanged != null) {
                        onDataChanged.run();
                    }
                }, err -> UIHelper.showError(this, err));
    }

    private void extendSelectedReservation() {
        Long id = getSelectedReservationId();
        if (id == null) return;
        String hrsStr = JOptionPane.showInputDialog(this, "Shift reservation window forward by hours (e.g. 1):", "1");
        if (hrsStr == null || hrsStr.isBlank()) return;
        int hours;
        try {
            hours = Integer.parseInt(hrsStr.trim());
        } catch (NumberFormatException ex) {
            UIHelper.showError(this, "Invalid Input", "Enter a valid integer number of hours.");
            return;
        }
        UIHelper.runAsync(this, () -> {
            Reservation r = reservationService.listAllReservations().stream()
                    .filter(x -> x.getReservationId() == id).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Reservation not found."));
            reservationService.updateReservation(id, r.getSlotId(),
                    r.getReservationStart().plusHours(hours), r.getReservationEnd().plusHours(hours));
            return null;
        }, ok -> {
            refreshData();
            if (onDataChanged != null) {
                onDataChanged.run();
            }
        }, err -> UIHelper.showError(this, err));
    }

    private void cancelSelected() {
        Long id = getSelectedReservationId();
        if (id == null) return;
        if (!UIHelper.confirm(this, "Cancel Reservation", "Cancel reservation #" + id + "?")) {
            return;
        }
        UIHelper.runAsync(this, () -> {
            reservationService.cancelReservation(id);
            return null;
        }, ok -> {
            refreshData();
            if (onDataChanged != null) {
                onDataChanged.run();
            }
        }, err -> UIHelper.showError(this, err));
    }

    private void runExpiryCheck() {
        UIHelper.runAsync(this, () -> reservationService.expireOverdueReservations(LocalDateTime.now()),
                count -> {
                    UIHelper.showInfo(this, "Reservation Expiry Check", count + " overdue reservation(s) expired.");
                    refreshData();
                    if (onDataChanged != null) {
                        onDataChanged.run();
                    }
                }, err -> UIHelper.showError(this, err));
    }

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> {
            reservationService.expireOverdueReservations(LocalDateTime.now());
            return reservationService.listAllReservations();
        }, list -> {
            model.setRowCount(0);
            for (Reservation r : list) {
                model.addRow(new Object[]{
                        r.getReservationId(), r.getVehicleNumber(), r.getVehicleType().getDisplayName(),
                        r.getOwnerName(), r.getSlotNumber(),
                        r.getReservationStart().format(DT_FMT), r.getReservationEnd().format(DT_FMT),
                        r.getReservationStatus().name()
                });
            }
            loadCompatibleSlots();
        }, err -> UIHelper.showError(this, err));
    }
}
