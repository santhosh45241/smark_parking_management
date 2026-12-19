package com.parking.ui;

import com.parking.dao.EmployeeDAO;
import com.parking.dao.ParkingSlotDAO;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.DomainEnums.SlotType;
import com.parking.model.ParkingSlot;
import com.parking.service.AuthenticationService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.util.ArrayList;
import java.util.List;

/**
 * Interactive Visual Parking Slot Grid with live color-coded statuses and Admin slot management.
 */
public class ParkingSlotPanel extends JPanel implements RefreshablePanel {

    private final ParkingSlotDAO slotDAO = new ParkingSlotDAO();
    private final EmployeeDAO employeeDAO = new EmployeeDAO();
    private final boolean isAdmin;
    private final Runnable onDataChanged;

    private final JTextField searchField = new JTextField(16);
    private final JComboBox<String> categoryFilter = new JComboBox<>(
            new String[]{"ALL", "TWO_WHEELER", "CAR", "BUS", "EV", "VIP"});
    private final JLabel occupancySummaryLbl = new JLabel("Occupancy: 0%");
    private final JPanel gridContainer = new JPanel(new GridLayout(0, 6, 12, 12));
    private List<ParkingSlot> allSlots = new ArrayList<>();

    public ParkingSlotPanel(boolean isAdmin, Runnable onDataChanged) {
        this.isAdmin = isAdmin;
        this.onDataChanged = onDataChanged;
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Smart Parking Slot Layout",
                "Interactive visual grid: Green = Available, Red = Occupied, Orange = Reserved, Grey = Disabled"), BorderLayout.WEST);

        JPanel adminBar = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        adminBar.setOpaque(false);
        JButton refreshBtn = UIHelper.createSecondaryButton("Refresh");
        refreshBtn.addActionListener(e -> refreshData());
        adminBar.add(refreshBtn);

        if (isAdmin) {
            JButton addSlotBtn = UIHelper.createPrimaryButton("+ Add New Slot");
            addSlotBtn.addActionListener(e -> openAddSlotDialog());
            adminBar.add(addSlotBtn);
        }
        header.add(adminBar, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Filter & Legend bar
        JPanel filterCard = UIHelper.createCardPanel(12);
        filterCard.setLayout(new BorderLayout(10, 6));

        JPanel leftFilters = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 2));
        leftFilters.setOpaque(false);
        searchField.putClientProperty("JTextField.placeholderText", "Search slot or vehicle...");
        JButton applyBtn = UIHelper.createSecondaryButton("Filter");
        applyBtn.addActionListener(e -> renderGrid());
        searchField.addActionListener(e -> renderGrid());
        categoryFilter.addActionListener(e -> renderGrid());
        leftFilters.add(new JLabel("Search:"));
        leftFilters.add(searchField);
        leftFilters.add(new JLabel("Category:"));
        leftFilters.add(categoryFilter);
        leftFilters.add(applyBtn);

        JPanel legend = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 2));
        legend.setOpaque(false);
        occupancySummaryLbl.setFont(new Font("Segoe UI", Font.BOLD, 13));
        occupancySummaryLbl.setForeground(ThemeManager.EMERALD_DARK);
        legend.add(occupancySummaryLbl);
        legend.add(legendChip("Available", ThemeManager.AVAILABLE_GREEN));
        legend.add(legendChip("Occupied", ThemeManager.OCCUPIED_RED));
        legend.add(legendChip("Reserved", ThemeManager.RESERVED_ORANGE));
        legend.add(legendChip("Disabled", ThemeManager.DISABLED_GREY));

        filterCard.add(leftFilters, BorderLayout.WEST);
        filterCard.add(legend, BorderLayout.EAST);

        JPanel centerPanel = new JPanel(new BorderLayout(12, 12));
        centerPanel.setOpaque(false);
        centerPanel.add(filterCard, BorderLayout.NORTH);

        gridContainer.setOpaque(false);
        JPanel gridWrapper = new JPanel(new BorderLayout());
        gridWrapper.setOpaque(false);
        gridWrapper.add(gridContainer, BorderLayout.NORTH);

        JScrollPane scroll = new JScrollPane(gridWrapper);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        centerPanel.add(scroll, BorderLayout.CENTER);
        add(centerPanel, BorderLayout.CENTER);
    }

    private JLabel legendChip(String text, Color color) {
        JLabel lbl = new JLabel(" " + text + " ");
        lbl.setOpaque(true);
        lbl.setBackground(color);
        lbl.setForeground(Color.WHITE);
        lbl.setFont(new Font("Segoe UI", Font.BOLD, 11));
        lbl.setBorder(BorderFactory.createEmptyBorder(3, 6, 3, 6));
        return lbl;
    }

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, slotDAO::findAllWithDetails,
                slots -> {
                    this.allSlots = slots;
                    renderGrid();
                },
                err -> UIHelper.showError(this, err));
    }

    private void renderGrid() {
        String search = searchField.getText().trim().toUpperCase();
        String category = (String) categoryFilter.getSelectedItem();

        long activeCap = allSlots.stream().filter(s -> s.getSlotStatus() != SlotStatus.DISABLED).count();
        long occupied = allSlots.stream().filter(s -> s.getSlotStatus() == SlotStatus.OCCUPIED).count();
        double pct = activeCap > 0 ? (occupied * 100.0) / activeCap : 0.0;
        occupancySummaryLbl.setText(String.format("Occupancy: %.1f%% (%d / %d active)", pct, occupied, activeCap));

        gridContainer.removeAll();
        for (ParkingSlot slot : allSlots) {
            if (category != null && !"ALL".equals(category) && !slot.getSlotType().name().equals(category)) {
                continue;
            }
            if (!search.isEmpty()) {
                boolean matchSlot = slot.getSlotNumber().toUpperCase().contains(search);
                boolean matchVeh = slot.getActiveVehicleNumber() != null
                        && slot.getActiveVehicleNumber().toUpperCase().contains(search);
                if (!matchSlot && !matchVeh) {
                    continue;
                }
            }
            gridContainer.add(createSlotTile(slot));
        }
        gridContainer.revalidate();
        gridContainer.repaint();
    }

    private JButton createSlotTile(ParkingSlot slot) {
        Color bgColor = switch (slot.getSlotStatus()) {
            case AVAILABLE -> ThemeManager.AVAILABLE_GREEN;
            case OCCUPIED -> ThemeManager.OCCUPIED_RED;
            case RESERVED -> ThemeManager.RESERVED_ORANGE;
            case DISABLED -> ThemeManager.DISABLED_GREY;
        };

        String subText = switch (slot.getSlotStatus()) {
            case OCCUPIED -> slot.getActiveVehicleNumber() != null ? slot.getActiveVehicleNumber() : "Occupied";
            case RESERVED -> "Reserved";
            case DISABLED -> "Disabled";
            case AVAILABLE -> "Available";
        };

        String html = "<html><center>"
                + "<div style='font-size:13px;font-weight:bold;'>" + slot.getSlotNumber() + "</div>"
                + "<div style='font-size:9px;'>" + slot.getSlotType().getDisplayName() + "</div>"
                + "<div style='font-size:10px;margin-top:4px;'>" + subText + "</div>"
                + "</center></html>";

        JButton btn = new JButton(html);
        btn.setPreferredSize(new Dimension(135, 92));
        btn.setBackground(bgColor);
        btn.setForeground(Color.WHITE);
        btn.setFocusPainted(false);
        btn.setHorizontalAlignment(SwingConstants.CENTER);
        btn.addActionListener(e -> openSlotDetailDialog(slot));
        return btn;
    }

    private void openSlotDetailDialog(ParkingSlot slot) {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                "Slot Details - " + slot.getSlotNumber(), JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(420, 300);
        dialog.setLocationRelativeTo(this);

        JPanel panel = new JPanel(new BorderLayout(10, 12));
        panel.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));

        JPanel info = new JPanel(new GridLayout(6, 2, 8, 6));
        info.add(new JLabel("Slot ID:")); info.add(new JLabel(String.valueOf(slot.getSlotId())));
        info.add(new JLabel("Slot Number:")); info.add(new JLabel(slot.getSlotNumber()));
        info.add(new JLabel("Category:")); info.add(new JLabel(slot.getSlotType().getDisplayName()));
        info.add(new JLabel("Status:")); info.add(new JLabel(slot.getSlotStatus().getDisplayName()));
        info.add(new JLabel("Parked Vehicle:"));
        info.add(new JLabel(slot.getActiveVehicleNumber() != null
                ? slot.getActiveVehicleNumber() + " (" + slot.getActiveOwnerName() + ")" : "None"));
        info.add(new JLabel("Reservation Info:"));
        info.add(new JLabel(slot.getReservationSummary() != null ? slot.getReservationSummary() : "None"));
        panel.add(info, BorderLayout.CENTER);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        if (isAdmin) {
            if (slot.getSlotStatus() == SlotStatus.AVAILABLE) {
                JButton disableBtn = UIHelper.createSecondaryButton("Disable Slot");
                disableBtn.addActionListener(e -> changeSlotStatus(dialog, slot, SlotStatus.DISABLED));
                actions.add(disableBtn);
            } else if (slot.getSlotStatus() == SlotStatus.DISABLED) {
                JButton enableBtn = UIHelper.createPrimaryButton("Enable Slot");
                enableBtn.addActionListener(e -> changeSlotStatus(dialog, slot, SlotStatus.AVAILABLE));
                actions.add(enableBtn);
            }
            if (slot.getSlotStatus() == SlotStatus.AVAILABLE || slot.getSlotStatus() == SlotStatus.DISABLED) {
                JButton delBtn = UIHelper.createDangerButton("Remove Slot");
                delBtn.addActionListener(e -> deleteSlot(dialog, slot));
                actions.add(delBtn);
            }
        }
        JButton closeBtn = UIHelper.createSecondaryButton("Close");
        closeBtn.addActionListener(e -> dialog.dispose());
        actions.add(closeBtn);
        panel.add(actions, BorderLayout.SOUTH);

        dialog.setContentPane(panel);
        dialog.setVisible(true);
    }

    private void changeSlotStatus(JDialog dialog, ParkingSlot slot, SlotStatus newStatus) {
        UIHelper.runAsync(dialog.getRootPane(), () -> {
            slotDAO.updateSlotStatus(slot.getSlotId(), newStatus);
            employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                    AuthenticationService.currentActorUsername(),
                    "SLOT_STATUS_CHANGE",
                    "Changed slot " + slot.getSlotNumber() + " to " + newStatus);
            return null;
        }, ok -> {
            dialog.dispose();
            refreshData();
            if (onDataChanged != null) {
                onDataChanged.run();
            }
        }, err -> UIHelper.showError(dialog, err));
    }

    private void deleteSlot(JDialog dialog, ParkingSlot slot) {
        if (!UIHelper.confirm(dialog, "Remove Slot", "Remove slot " + slot.getSlotNumber() + "?")) {
            return;
        }
        UIHelper.runAsync(dialog.getRootPane(), () -> slotDAO.deleteSlotIfUnused(slot.getSlotId()),
                deleted -> {
                    if (deleted) {
                        dialog.dispose();
                        refreshData();
                        if (onDataChanged != null) {
                            onDataChanged.run();
                        }
                    } else {
                        UIHelper.showError(dialog, "Cannot Remove",
                                "Slot has historical records or is currently occupied/reserved. Disable it instead.");
                    }
                }, err -> UIHelper.showError(dialog, err));
    }

    private void openAddSlotDialog() {
        JDialog dialog = new JDialog(SwingUtilities.getWindowAncestor(this),
                "Add New Parking Slot", JDialog.ModalityType.APPLICATION_MODAL);
        dialog.setSize(380, 250);
        dialog.setLocationRelativeTo(this);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(6, 6, 6, 6);
        gc.fill = GridBagConstraints.HORIZONTAL;

        JTextField numField = new JTextField(14);
        JComboBox<SlotType> typeBox = new JComboBox<>(SlotType.values());
        JCheckBox evBox = new JCheckBox("Has EV Charger");
        JCheckBox vipBox = new JCheckBox("VIP Priority Bay");
        typeBox.addActionListener(e -> {
            SlotType st = (SlotType) typeBox.getSelectedItem();
            evBox.setSelected(st == SlotType.EV);
            vipBox.setSelected(st == SlotType.VIP);
        });

        gc.gridx = 0; gc.gridy = 0; form.add(new JLabel("Slot Number (e.g. CAR-13)"), gc);
        gc.gridx = 1; form.add(numField, gc);
        gc.gridx = 0; gc.gridy = 1; form.add(new JLabel("Slot Category"), gc);
        gc.gridx = 1; form.add(typeBox, gc);
        gc.gridx = 0; gc.gridy = 2; form.add(evBox, gc);
        gc.gridx = 1; form.add(vipBox, gc);

        JButton saveBtn = UIHelper.createPrimaryButton("Create Slot");
        gc.gridx = 0; gc.gridy = 3; gc.gridwidth = 2;
        form.add(saveBtn, gc);

        saveBtn.addActionListener(e -> {
            String num = numField.getText().trim();
            if (num.isEmpty()) {
                UIHelper.showError(dialog, "Validation", "Slot number is required.");
                return;
            }
            SlotType st = (SlotType) typeBox.getSelectedItem();
            UIHelper.runAsync(dialog.getRootPane(), () -> {
                ParkingSlot created = slotDAO.createSlot(num, st, evBox.isSelected(), vipBox.isSelected());
                employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                        AuthenticationService.currentActorUsername(),
                        "SLOT_ADD", "Added slot " + created.getSlotNumber() + " (" + st + ")");
                return created;
            }, created -> {
                dialog.dispose();
                refreshData();
                if (onDataChanged != null) {
                    onDataChanged.run();
                }
            }, err -> UIHelper.showError(dialog, err));
        });

        dialog.setContentPane(form);
        dialog.setVisible(true);
    }
}
