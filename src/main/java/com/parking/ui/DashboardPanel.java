package com.parking.ui;

import com.parking.dao.PaymentDAO;
import com.parking.dao.TransactionDAO;
import com.parking.model.DashboardStats;
import com.parking.model.DomainEnums.NotificationType;
import com.parking.model.NotificationItem;
import com.parking.model.ParkingRecord;
import com.parking.model.Payment;
import com.parking.model.VehicleType;
import com.parking.service.NotificationService;
import com.parking.service.ParkingFeeCalculator;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PiePlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.data.general.DefaultPieDataset;

import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JProgressBar;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridLayout;
import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;

/**
 * Interactive real-time Smart City Parking Dashboard backed entirely by MySQL queries.
 */
public class DashboardPanel extends JPanel implements RefreshablePanel {

    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("dd-MMM HH:mm");

    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final PaymentDAO paymentDAO = new PaymentDAO();
    private final NotificationService notificationService = new NotificationService();

    private final JLabel totalSlotsLbl = new JLabel("0");
    private final JLabel availableSlotsLbl = new JLabel("0");
    private final JLabel occupiedSlotsLbl = new JLabel("0");
    private final JLabel reservedDisabledLbl = new JLabel("0 / 0");
    private final JLabel parkedNowLbl = new JLabel("0");
    private final JLabel todayEntriesExitsLbl = new JLabel("0 / 0");
    private final JLabel todayRevenueLbl = new JLabel("₹0.00");
    private final JLabel monthlyRevenueLbl = new JLabel("₹0.00");
    private final JLabel occupancyPctLbl = new JLabel("0.0%");

    private final JProgressBar occupancyBar = new JProgressBar(0, 100);
    private final JPanel revenueChartHolder = new JPanel(new BorderLayout());
    private final JPanel categoryChartHolder = new JPanel(new BorderLayout());

    private final DefaultTableModel entriesModel = new DefaultTableModel(
            new Object[]{"Ticket ID", "Vehicle No", "Type", "Slot", "Entry Time", "Status"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel exitsModel = new DefaultTableModel(
            new Object[]{"Vehicle No", "Slot", "Exit Time", "Duration", "Fee (INR)"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultTableModel txModel = new DefaultTableModel(
            new Object[]{"Receipt No", "Vehicle No", "Method", "Status", "Amount (INR)", "Time"}, 0) {
        @Override public boolean isCellEditable(int r, int c) { return false; }
    };
    private final DefaultListModel<String> alertListModel = new DefaultListModel<>();

    public DashboardPanel() {
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        // Header row
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Smart City Parking Dashboard",
                "Live slot availability, revenue metrics, vehicle activity, and smart alerts"), BorderLayout.WEST);

        JButton refreshBtn = UIHelper.createSecondaryButton("Refresh Live Data");
        refreshBtn.addActionListener(e -> refreshData());
        header.add(refreshBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        // Main scrollable content container
        JPanel content = new JPanel(new BorderLayout(14, 14));
        content.setOpaque(false);

        // Top KPI Grid (8 compact cards covering all 11 stats cleanly)
        JPanel kpiGrid = new JPanel(new GridLayout(2, 4, 12, 12));
        kpiGrid.setOpaque(false);
        kpiGrid.add(UIHelper.createStatCard("Total Slots", totalSlotsLbl, new JLabel("Configured facility capacity"), ThemeManager.EMERALD_DARK));
        kpiGrid.add(UIHelper.createStatCard("Available Slots", availableSlotsLbl, new JLabel("Ready for immediate entry"), ThemeManager.AVAILABLE_GREEN));
        kpiGrid.add(UIHelper.createStatCard("Occupied Slots", occupiedSlotsLbl, new JLabel("Active parked bays"), ThemeManager.OCCUPIED_RED));
        kpiGrid.add(UIHelper.createStatCard("Reserved / Disabled", reservedDisabledLbl, new JLabel("Advance booked / offline"), ThemeManager.RESERVED_ORANGE));
        kpiGrid.add(UIHelper.createStatCard("Vehicles Parked Now", parkedNowLbl, new JLabel("Active records in lot"), ThemeManager.EMERALD));
        kpiGrid.add(UIHelper.createStatCard("Today Entries / Exits", todayEntriesExitsLbl, new JLabel("Gate movements today"), ThemeManager.EMERALD_DARK));
        kpiGrid.add(UIHelper.createStatCard("Today's Revenue", todayRevenueLbl, new JLabel("Successful payments today"), ThemeManager.AVAILABLE_GREEN));
        kpiGrid.add(UIHelper.createStatCard("Monthly Revenue", monthlyRevenueLbl, new JLabel("Current month collections"), ThemeManager.EMERALD));

        // Occupancy Progress Bar Card
        JPanel occupancyCard = UIHelper.createCardPanel(12);
        occupancyCard.setLayout(new BorderLayout(12, 6));
        JPanel occTop = new JPanel(new BorderLayout());
        occTop.setOpaque(false);
        JLabel occTitle = new JLabel("Real-Time Parking Occupancy");
        occTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        occupancyPctLbl.setFont(new Font("Segoe UI", Font.BOLD, 14));
        occupancyPctLbl.setForeground(ThemeManager.EMERALD_DARK);
        occTop.add(occTitle, BorderLayout.WEST);
        occTop.add(occupancyPctLbl, BorderLayout.EAST);

        occupancyBar.setStringPainted(true);
        occupancyBar.setPreferredSize(new Dimension(100, 20));
        occupancyBar.setForeground(ThemeManager.EMERALD);
        occupancyCard.add(occTop, BorderLayout.NORTH);
        occupancyCard.add(occupancyBar, BorderLayout.CENTER);

        JPanel topSection = new JPanel(new BorderLayout(12, 12));
        topSection.setOpaque(false);
        topSection.add(kpiGrid, BorderLayout.CENTER);
        topSection.add(occupancyCard, BorderLayout.SOUTH);
        content.add(topSection, BorderLayout.NORTH);

        // Middle Charts Row
        JPanel chartsRow = new JPanel(new GridLayout(1, 2, 12, 12));
        chartsRow.setOpaque(false);
        chartsRow.setPreferredSize(new Dimension(800, 250));

        JPanel revCard = UIHelper.createCardPanel(10);
        revCard.setLayout(new BorderLayout());
        revenueChartHolder.setOpaque(false);
        revCard.add(revenueChartHolder, BorderLayout.CENTER);

        JPanel catCard = UIHelper.createCardPanel(10);
        catCard.setLayout(new BorderLayout());
        categoryChartHolder.setOpaque(false);
        catCard.add(categoryChartHolder, BorderLayout.CENTER);

        chartsRow.add(revCard);
        chartsRow.add(catCard);
        content.add(chartsRow, BorderLayout.CENTER);

        // Bottom Split: Recent Activity Tabs + Important Alerts
        JPanel bottomRow = new JPanel(new GridLayout(1, 2, 12, 12));
        bottomRow.setOpaque(false);
        bottomRow.setPreferredSize(new Dimension(800, 230));

        JPanel activityCard = UIHelper.createCardPanel(10);
        activityCard.setLayout(new BorderLayout());
        JTabbedPane activityTabs = new JTabbedPane();

        JTable entriesTable = new JTable(entriesModel);
        UIHelper.styleTable(entriesTable);
        JTable exitsTable = new JTable(exitsModel);
        UIHelper.styleTable(exitsTable);
        JTable txTable = new JTable(txModel);
        UIHelper.styleTable(txTable);

        activityTabs.addTab("Recent Entries", new JScrollPane(entriesTable));
        activityTabs.addTab("Recent Exits", new JScrollPane(exitsTable));
        activityTabs.addTab("Recent Transactions", new JScrollPane(txTable));
        activityCard.add(activityTabs, BorderLayout.CENTER);

        JPanel alertsCard = UIHelper.createCardPanel(12);
        alertsCard.setLayout(new BorderLayout(0, 8));
        JPanel alertHdr = new JPanel(new BorderLayout());
        alertHdr.setOpaque(false);
        JLabel alertTitle = new JLabel("Smart Alerts & Notifications");
        alertTitle.setFont(new Font("Segoe UI", Font.BOLD, 13));
        JButton markReadBtn = UIHelper.createSecondaryButton("Mark All Read");
        markReadBtn.addActionListener(e -> UIHelper.runAsync(this, () -> {
            notificationService.markAllAsRead();
            return null;
        }, ok -> refreshData(), err -> UIHelper.showError(this, err)));
        alertHdr.add(alertTitle, BorderLayout.WEST);
        alertHdr.add(markReadBtn, BorderLayout.EAST);

        JList<String> alertList = new JList<>(alertListModel);
        alertList.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        alertsCard.add(alertHdr, BorderLayout.NORTH);
        alertsCard.add(new JScrollPane(alertList), BorderLayout.CENTER);

        bottomRow.add(activityCard);
        bottomRow.add(alertsCard);
        content.add(bottomRow, BorderLayout.SOUTH);

        JScrollPane scroll = new JScrollPane(content);
        scroll.setBorder(null);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        add(scroll, BorderLayout.CENTER);
    }

    private record DashboardBundle(
            DashboardStats stats,
            Map<String, BigDecimal> dailyRev,
            Map<VehicleType, Integer> catCounts,
            List<ParkingRecord> recentEntries,
            List<ParkingRecord> recentExits,
            List<Payment> recentPayments,
            List<NotificationItem> notifications
    ) {}

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> {
            notificationService.evaluateSmartAlerts();
            return new DashboardBundle(
                    transactionDAO.getDashboardStats(),
                    transactionDAO.getDailyRevenueLastNDays(7),
                    transactionDAO.getVehicleCategoryCounts(),
                    transactionDAO.listRecentEntries(10),
                    transactionDAO.listRecentExits(10),
                    paymentDAO.listRecentPayments(10),
                    notificationService.getRecentNotifications(20)
            );
        }, this::renderBundle, err -> {
            notificationService.recordSystemAlert("Dashboard load error: " + err.getMessage(),
                    NotificationType.CRITICAL, "DB_CONN_ERR");
        });
    }

    private void renderBundle(DashboardBundle b) {
        DashboardStats s = b.stats();
        totalSlotsLbl.setText(String.valueOf(s.getTotalSlots()));
        availableSlotsLbl.setText(String.valueOf(s.getAvailableSlots()));
        occupiedSlotsLbl.setText(String.valueOf(s.getOccupiedSlots()));
        reservedDisabledLbl.setText(s.getReservedSlots() + " / " + s.getDisabledSlots());
        parkedNowLbl.setText(String.valueOf(s.getTotalVehiclesParked()));
        todayEntriesExitsLbl.setText(s.getTodayEntries() + " / " + s.getTodayExits());
        todayRevenueLbl.setText("₹" + s.getTodayRevenue().toPlainString());
        monthlyRevenueLbl.setText("₹" + s.getMonthlyRevenue().toPlainString());

        int pctInt = (int) Math.round(s.getOccupancyPercentage());
        occupancyPctLbl.setText(String.format("%.1f%% (%d / %d active slots)",
                s.getOccupancyPercentage(), s.getOccupiedSlots(), Math.max(0, s.getTotalSlots() - s.getDisabledSlots())));
        occupancyBar.setValue(Math.min(100, Math.max(0, pctInt)));
        occupancyBar.setString(String.format("%.1f%% Occupied", s.getOccupancyPercentage()));
        if (pctInt >= 90) {
            occupancyBar.setForeground(ThemeManager.OCCUPIED_RED);
        } else if (pctInt >= 75) {
            occupancyBar.setForeground(ThemeManager.RESERVED_ORANGE);
        } else {
            occupancyBar.setForeground(ThemeManager.EMERALD);
        }

        renderRevenueChart(b.dailyRev());
        renderCategoryChart(b.catCounts());

        entriesModel.setRowCount(0);
        for (ParkingRecord r : b.recentEntries()) {
            entriesModel.addRow(new Object[]{
                    r.getTicketId(), r.getVehicleNumber(), r.getVehicleType().getDisplayName(),
                    r.getSlotNumber(), r.getEntryTime().format(TIME_FMT), r.getRecordStatus().name()
            });
        }

        exitsModel.setRowCount(0);
        for (ParkingRecord r : b.recentExits()) {
            exitsModel.addRow(new Object[]{
                    r.getVehicleNumber(), r.getSlotNumber(),
                    r.getExitTime() != null ? r.getExitTime().format(TIME_FMT) : "-",
                    ParkingFeeCalculator.formatDuration(r.getParkingDurationMinutes()),
                    r.getParkingFee().toPlainString()
            });
        }

        txModel.setRowCount(0);
        for (Payment p : b.recentPayments()) {
            txModel.addRow(new Object[]{
                    p.getReceiptNumber(), p.getVehicleNumber(), p.getPaymentMethod().getDisplayName(),
                    p.getPaymentStatus().name(), p.getAmount().toPlainString(),
                    p.getPaymentTime() != null ? p.getPaymentTime().format(TIME_FMT) : "-"
            });
        }

        alertListModel.clear();
        if (b.notifications().isEmpty()) {
            alertListModel.addElement("No active system alerts. Parking operations normal.");
        } else {
            for (NotificationItem n : b.notifications()) {
                String prefix = n.getStatus().name().equals("UNREAD") ? "[NEW] " : "";
                String time = n.getCreatedAt() != null ? n.getCreatedAt().format(TIME_FMT) : "";
                alertListModel.addElement(prefix + "[" + n.getType() + "] " + n.getMessage() + " (" + time + ")");
            }
        }
    }

    private void renderRevenueChart(Map<String, BigDecimal> dailyRev) {
        DefaultCategoryDataset dataset = new DefaultCategoryDataset();
        if (dailyRev.isEmpty()) {
            dataset.addValue(0, "Revenue", "Today");
        } else {
            dailyRev.forEach((date, amt) -> dataset.addValue(amt, "Revenue", date.substring(5)));
        }
        JFreeChart chart = ChartFactory.createBarChart(
                "Daily Revenue (Last 7 Days)", "Date", "INR",
                dataset, PlotOrientation.VERTICAL, false, true, false);
        styleChart(chart);
        CategoryPlot plot = chart.getCategoryPlot();
        plot.setBackgroundPaint(ThemeManager.card());
        plot.setRangeGridlinePaint(ThemeManager.border());
        if (plot.getRangeAxis() instanceof org.jfree.chart.axis.NumberAxis na) {
            na.setAutoRangeMinimumSize(10.0);
            na.setAutoRangeIncludesZero(true);
            na.setStandardTickUnits(org.jfree.chart.axis.NumberAxis.createIntegerTickUnits());
        }
        BarRenderer renderer = (BarRenderer) plot.getRenderer();
        renderer.setSeriesPaint(0, ThemeManager.EMERALD);

        revenueChartHolder.removeAll();
        revenueChartHolder.add(new ChartPanel(chart), BorderLayout.CENTER);
        revenueChartHolder.revalidate();
        revenueChartHolder.repaint();
    }

    private void renderCategoryChart(Map<VehicleType, Integer> catCounts) {
        DefaultPieDataset<String> dataset = new DefaultPieDataset<>();
        int total = catCounts.values().stream().mapToInt(Integer::intValue).sum();
        if (total == 0) {
            dataset.setValue("No Vehicles Yet", 1);
        } else {
            catCounts.forEach((type, cnt) -> {
                if (cnt > 0) {
                    dataset.setValue(type.getDisplayName() + " (" + cnt + ")", cnt);
                }
            });
        }
        JFreeChart chart = ChartFactory.createPieChart("Vehicle Category Share", dataset, true, true, false);
        styleChart(chart);
        @SuppressWarnings("unchecked")
        PiePlot<String> plot = (PiePlot<String>) chart.getPlot();
        plot.setBackgroundPaint(ThemeManager.card());
        plot.setOutlineVisible(false);
        plot.setSectionPaint("No Vehicles Yet", ThemeManager.DISABLED_GREY);

        categoryChartHolder.removeAll();
        categoryChartHolder.add(new ChartPanel(chart), BorderLayout.CENTER);
        categoryChartHolder.revalidate();
        categoryChartHolder.repaint();
    }

    private void styleChart(JFreeChart chart) {
        chart.setBackgroundPaint(ThemeManager.card());
        if (chart.getTitle() != null) {
            chart.getTitle().setPaint(ThemeManager.text());
            chart.getTitle().setFont(new Font("Segoe UI", Font.BOLD, 13));
        }
    }
}
