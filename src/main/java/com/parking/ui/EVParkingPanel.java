package com.parking.ui;

import com.parking.dao.EvChargingDAO;
import com.parking.dao.ParkingSlotDAO;
import com.parking.dao.SettingsDAO;
import com.parking.model.DomainEnums.ChargingStatus;
import com.parking.model.DomainEnums.SlotStatus;
import com.parking.model.EvChargingSession;
import com.parking.model.ParkingSlot;
import com.parking.service.ParkingFeeCalculator;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.GridLayout;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Electric Vehicle Parking & Software-Simulated Charging Monitor Panel.
 */
public class EVParkingPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM HH:mm");

    private final ParkingSlotDAO slotDAO = new ParkingSlotDAO();
    private final EvChargingDAO evChargingDAO = new EvChargingDAO();
    private final SettingsDAO settingsDAO = new SettingsDAO();
    private final ParkingFeeCalculator feeCalculator = new ParkingFeeCalculator();

    private final JLabel totalEvLbl = new JLabel("0");
    private final JLabel availEvLbl = new JLabel("0");
    private final JLabel activeSessionsLbl = new JLabel("0");
    private final JLabel evRateLbl = new JLabel("₹40.00 / hr");

    private final DefaultTableModel slotModel = new DefaultTableModel(
            new Object[]{"EV Slot", "Status", "Current EV", "Owner"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel sessionModel = new DefaultTableModel(
            new Object[]{"Session ID", "Vehicle No", "EV Slot", "Charging Start", "Charging End", "Energy (kWh)", "Fee (INR)", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final JTable sessionTable = new JTable(sessionModel);

    public EVParkingPanel() {
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Electric Vehicle (EV) Parking & Charging",
                "Monitor dedicated EV charging slots and software-simulated charging sessions"), BorderLayout.WEST);
        JButton refreshBtn = UIHelper.createSecondaryButton("Refresh");
        refreshBtn.addActionListener(e -> refreshData());
        header.add(refreshBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JPanel statsRow = new JPanel(new GridLayout(1, 4, 12, 12));
        statsRow.setOpaque(false);
        statsRow.add(UIHelper.createStatCard("Total EV Slots", totalEvLbl, new JLabel("Dedicated EV bays"), ThemeManager.EMERALD_DARK));
        statsRow.add(UIHelper.createStatCard("Available EV Chargers", availEvLbl, new JLabel("Ready for EV check-in"), ThemeManager.AVAILABLE_GREEN));
        statsRow.add(UIHelper.createStatCard("Active Charging", activeSessionsLbl, new JLabel("Software-simulated 7.2kW"), ThemeManager.RESERVED_ORANGE));
        statsRow.add(UIHelper.createStatCard("EV Charging Tariff", evRateLbl, new JLabel("Configured in Settings"), ThemeManager.EMERALD));

        JPanel tablesPanel = new JPanel(new GridLayout(1, 2, 14, 14));
        tablesPanel.setOpaque(false);

        JPanel slotCard = UIHelper.createCardPanel(14);
        slotCard.setLayout(new BorderLayout(8, 8));
        JTable slotTable = new JTable(slotModel);
        UIHelper.styleTable(slotTable);
        slotCard.add(new JLabel("EV Charging Slot Status"), BorderLayout.NORTH);
        slotCard.add(new JScrollPane(slotTable), BorderLayout.CENTER);

        JPanel sessionCard = UIHelper.createCardPanel(14);
        sessionCard.setLayout(new BorderLayout(8, 8));
        UIHelper.styleTable(sessionTable);

        JPanel topSession = new JPanel(new BorderLayout());
        topSession.setOpaque(false);
        topSession.add(new JLabel("Charging Sessions (Simulated)"), BorderLayout.WEST);
        JButton stopChargeBtn = UIHelper.createSecondaryButton("Complete Selected Charging");
        stopChargeBtn.addActionListener(e -> completeSelectedCharging());
        topSession.add(stopChargeBtn, BorderLayout.EAST);

        JLabel simNotice = new JLabel("<html><i>Note: Charging status & kWh delivery are software-simulated without hardware OCPP control.</i></html>");
        simNotice.setForeground(ThemeManager.muted());

        sessionCard.add(topSession, BorderLayout.NORTH);
        sessionCard.add(new JScrollPane(sessionTable), BorderLayout.CENTER);
        sessionCard.add(simNotice, BorderLayout.SOUTH);

        tablesPanel.add(slotCard);
        tablesPanel.add(sessionCard);

        JPanel body = new JPanel(new BorderLayout(14, 14));
        body.setOpaque(false);
        body.add(statsRow, BorderLayout.NORTH);
        body.add(tablesPanel, BorderLayout.CENTER);
        add(body, BorderLayout.CENTER);
    }

    private void completeSelectedCharging() {
        int row = sessionTable.getSelectedRow();
        if (row < 0) {
            UIHelper.showError(this, "Selection", "Select an active CHARGING session first.");
            return;
        }
        int mRow = sessionTable.convertRowIndexToModel(row);
        long sessionId = Long.parseLong(String.valueOf(sessionModel.getValueAt(mRow, 0)));
        String status = String.valueOf(sessionModel.getValueAt(mRow, 7));
        if (!"CHARGING".equals(status)) {
            UIHelper.showInfo(this, "Info", "Selected session is already " + status + ".");
            return;
        }

        UIHelper.runAsync(this, () -> {
            EvChargingSession target = evChargingDAO.listAllSessions().stream()
                    .filter(s -> s.getSessionId() == sessionId).findFirst()
                    .orElseThrow(() -> new IllegalArgumentException("Session not found."));
            LocalDateTime now = LocalDateTime.now();
            long mins = Math.max(1L, Duration.between(target.getChargingStart(), now).toMinutes());
            BigDecimal rate = settingsDAO.getDecimal("ev_charging_hourly_rate", new BigDecimal("40.00"));
            BigDecimal kwh = feeCalculator.calculateSimulatedEnergyKwh(mins);
            BigDecimal fee = feeCalculator.calculateEvChargingFee(mins, rate);
            evChargingDAO.finishSessionById(sessionId, now, kwh, fee, ChargingStatus.COMPLETED);
            return null;
        }, ok -> refreshData(), err -> UIHelper.showError(this, err));
    }

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> {
            List<ParkingSlot> evSlots = slotDAO.findAllWithDetails().stream()
                    .filter(ParkingSlot::isEvSlot).toList();
            List<EvChargingSession> sessions = evChargingDAO.listAllSessions();
            BigDecimal rate = settingsDAO.getDecimal("ev_charging_hourly_rate", new BigDecimal("40.00"));
            return new Object[]{evSlots, sessions, rate};
        }, res -> {
            @SuppressWarnings("unchecked")
            List<ParkingSlot> evSlots = (List<ParkingSlot>) res[0];
            @SuppressWarnings("unchecked")
            List<EvChargingSession> sessions = (List<EvChargingSession>) res[1];
            BigDecimal rate = (BigDecimal) res[2];

            long avail = evSlots.stream().filter(s -> s.getSlotStatus() == SlotStatus.AVAILABLE).count();
            long activeCharging = sessions.stream().filter(s -> s.getChargingStatus() == ChargingStatus.CHARGING).count();

            totalEvLbl.setText(String.valueOf(evSlots.size()));
            availEvLbl.setText(String.valueOf(avail));
            activeSessionsLbl.setText(String.valueOf(activeCharging));
            evRateLbl.setText("₹" + rate.toPlainString() + " / hr");

            slotModel.setRowCount(0);
            for (ParkingSlot s : evSlots) {
                slotModel.addRow(new Object[]{
                        s.getSlotNumber(), s.getSlotStatus().getDisplayName(),
                        s.getActiveVehicleNumber() != null ? s.getActiveVehicleNumber() : "-",
                        s.getActiveOwnerName() != null ? s.getActiveOwnerName() : "-"
                });
            }

            sessionModel.setRowCount(0);
            for (EvChargingSession s : sessions) {
                sessionModel.addRow(new Object[]{
                        s.getSessionId(), s.getVehicleNumber(), s.getSlotNumber(),
                        s.getChargingStart().format(DT_FMT),
                        s.getChargingEnd() != null ? s.getChargingEnd().format(DT_FMT) : "In Progress",
                        s.getEnergyKwh().toPlainString(),
                        s.getChargingFee().toPlainString(),
                        s.getChargingStatus().name()
                });
            }
        }, err -> UIHelper.showError(this, err));
    }
}
