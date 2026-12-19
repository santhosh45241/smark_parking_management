package com.parking.ui;

import com.parking.dao.TransactionDAO;
import com.parking.model.DashboardStats;
import com.parking.model.VehicleType;
import com.parking.service.ParkingFeeCalculator;
import com.parking.service.ReportService;
import com.parking.service.ReportService.ReportData;
import com.parking.service.ReportService.ReportType;
import org.jfree.chart.ChartFactory;
import org.jfree.chart.ChartPanel;
import org.jfree.chart.JFreeChart;
import org.jfree.chart.plot.CategoryPlot;
import org.jfree.chart.plot.PiePlot;
import org.jfree.chart.plot.PlotOrientation;
import org.jfree.chart.renderer.category.BarRenderer;
import org.jfree.chart.renderer.category.LineAndShapeRenderer;
import org.jfree.data.category.DefaultCategoryDataset;
import org.jfree.data.general.DefaultPieDataset;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.table.DefaultTableModel;
import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.io.File;
import java.math.BigDecimal;
import java.util.Map;

/**
 * Smart Analytics Charts (JFreeChart) and Multi-Format Report Generator (CSV, Excel, PDF, Print).
 */
public class ReportsPanel extends JPanel implements RefreshablePanel {

    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final ReportService reportService = new ReportService();

    private final JLabel dailyRevLbl = new JLabel("₹0.00");
    private final JLabel weeklyRevLbl = new JLabel("₹0.00");
    private final JLabel monthlyRevLbl = new JLabel("₹0.00");
    private final JLabel yearlyRevLbl = new JLabel("₹0.00");
    private final JLabel avgDurationLbl = new JLabel("0h 0m");
    private final JLabel peakHourLbl = new JLabel("-");

    private final JPanel revBarHolder = new JPanel(new BorderLayout());
    private final JPanel catPieHolder = new JPanel(new BorderLayout());
    private final JPanel occupancyChartHolder = new JPanel(new BorderLayout());
    private final JPanel dailyLineHolder = new JPanel(new BorderLayout());

    private final JComboBox<ReportType> reportTypeBox = new JComboBox<>(ReportType.values());
    private final DefaultTableModel reportModel = new DefaultTableModel();
    private final JTable reportTable = new JTable(reportModel);
    private ReportData currentReport;

    public ReportsPanel() {
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("Smart Analytics & Reports",
                "Real-time revenue/occupancy charts and exportable CSV, Excel, PDF & printable reports"), BorderLayout.WEST);
        JButton refreshBtn = UIHelper.createSecondaryButton("Refresh Analytics");
        refreshBtn.addActionListener(e -> refreshData());
        header.add(refreshBtn, BorderLayout.EAST);
        add(header, BorderLayout.NORTH);

        JTabbedPane tabs = new JTabbedPane();

        // Tab 1: JFreeChart Analytics
        JPanel analyticsTab = new JPanel(new BorderLayout(12, 12));
        analyticsTab.setOpaque(false);

        JPanel kpiRow = new JPanel(new GridLayout(1, 6, 10, 10));
        kpiRow.setOpaque(false);
        kpiRow.add(UIHelper.createStatCard("Daily Revenue", dailyRevLbl, new JLabel("Today"), ThemeManager.EMERALD));
        kpiRow.add(UIHelper.createStatCard("Weekly Revenue", weeklyRevLbl, new JLabel("This week"), ThemeManager.EMERALD_DARK));
        kpiRow.add(UIHelper.createStatCard("Monthly Revenue", monthlyRevLbl, new JLabel("This month"), ThemeManager.AVAILABLE_GREEN));
        kpiRow.add(UIHelper.createStatCard("Yearly Revenue", yearlyRevLbl, new JLabel("This year"), ThemeManager.EMERALD));
        kpiRow.add(UIHelper.createStatCard("Avg Duration", avgDurationLbl, new JLabel("Completed stays"), ThemeManager.RESERVED_ORANGE));
        kpiRow.add(UIHelper.createStatCard("Peak Hour", peakHourLbl, new JLabel("Highest arrivals"), ThemeManager.OCCUPIED_RED));

        JPanel chartsGrid = new JPanel(new GridLayout(2, 2, 12, 12));
        chartsGrid.setOpaque(false);
        chartsGrid.add(wrapChartCard(revBarHolder));
        chartsGrid.add(wrapChartCard(catPieHolder));
        chartsGrid.add(wrapChartCard(occupancyChartHolder));
        chartsGrid.add(wrapChartCard(dailyLineHolder));

        analyticsTab.add(kpiRow, BorderLayout.NORTH);
        analyticsTab.add(chartsGrid, BorderLayout.CENTER);

        // Tab 2: Reports & Export
        JPanel reportsTab = new JPanel(new BorderLayout(12, 12));
        reportsTab.setOpaque(false);

        JPanel toolbar = UIHelper.createCardPanel(12);
        toolbar.setLayout(new FlowLayout(FlowLayout.LEFT, 10, 4));
        JButton genBtn = UIHelper.createPrimaryButton("Generate Report");
        JButton csvBtn = UIHelper.createSecondaryButton("Export CSV");
        JButton xlsxBtn = UIHelper.createSecondaryButton("Export Excel (.xlsx)");
        JButton pdfBtn = UIHelper.createSecondaryButton("Export PDF");
        JButton printBtn = UIHelper.createSecondaryButton("Print Report");

        genBtn.addActionListener(e -> loadSelectedReport());
        csvBtn.addActionListener(e -> exportReport("csv"));
        xlsxBtn.addActionListener(e -> exportReport("xlsx"));
        pdfBtn.addActionListener(e -> exportReport("pdf"));
        printBtn.addActionListener(e -> {
            if (currentReport != null) {
                UIHelper.printTable(this, reportTable, currentReport.getTitle());
            }
        });

        toolbar.add(new JLabel("Report Type:"));
        toolbar.add(reportTypeBox);
        toolbar.add(genBtn);
        toolbar.add(csvBtn);
        toolbar.add(xlsxBtn);
        toolbar.add(pdfBtn);
        toolbar.add(printBtn);

        JPanel reportCard = UIHelper.createCardPanel(14);
        reportCard.setLayout(new BorderLayout());
        UIHelper.styleTable(reportTable);
        reportCard.add(new JScrollPane(reportTable), BorderLayout.CENTER);

        reportsTab.add(toolbar, BorderLayout.NORTH);
        reportsTab.add(reportCard, BorderLayout.CENTER);

        tabs.addTab("Visual Analytics (JFreeChart)", analyticsTab);
        tabs.addTab("Report Generator & Export", reportsTab);
        add(tabs, BorderLayout.CENTER);
    }

    private JPanel wrapChartCard(JPanel holder) {
        JPanel card = UIHelper.createCardPanel(10);
        card.setLayout(new BorderLayout());
        card.setPreferredSize(new Dimension(380, 230));
        holder.setOpaque(false);
        card.add(holder, BorderLayout.CENTER);
        return card;
    }

    private record AnalyticsBundle(
            Map<String, BigDecimal> periodSummary,
            Map<String, BigDecimal> daily30,
            Map<VehicleType, Integer> catCounts,
            DashboardStats stats,
            Map<String, Integer> peakHours,
            double avgDurationMinutes
    ) {}

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> new AnalyticsBundle(
                        transactionDAO.getRevenuePeriodSummary(),
                        transactionDAO.getDailyRevenueLastNDays(14),
                        transactionDAO.getVehicleCategoryCounts(),
                        transactionDAO.getDashboardStats(),
                        transactionDAO.getPeakHoursDistribution(),
                        transactionDAO.getAverageParkingDurationMinutes()
                ),
                this::renderAnalytics,
                err -> UIHelper.showError(this, err));
        loadSelectedReport();
    }

    private void renderAnalytics(AnalyticsBundle b) {
        dailyRevLbl.setText("₹" + b.periodSummary().getOrDefault("Daily", BigDecimal.ZERO).toPlainString());
        weeklyRevLbl.setText("₹" + b.periodSummary().getOrDefault("Weekly", BigDecimal.ZERO).toPlainString());
        monthlyRevLbl.setText("₹" + b.periodSummary().getOrDefault("Monthly", BigDecimal.ZERO).toPlainString());
        yearlyRevLbl.setText("₹" + b.periodSummary().getOrDefault("Yearly", BigDecimal.ZERO).toPlainString());
        avgDurationLbl.setText(ParkingFeeCalculator.formatDuration(Math.round(b.avgDurationMinutes())));

        String peak = b.peakHours().entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(e -> e.getKey() + " (" + e.getValue() + ")")
                .orElse("-");
        peakHourLbl.setText(peak);

        // 1. Revenue Bar Chart
        DefaultCategoryDataset barDs = new DefaultCategoryDataset();
        b.periodSummary().forEach((period, amt) -> barDs.addValue(amt, "Revenue", period));
        JFreeChart revBar = ChartFactory.createBarChart("Revenue Summary", "Period", "INR",
                barDs, PlotOrientation.VERTICAL, false, true, false);
        styleCategoryChart(revBar);
        ((BarRenderer) revBar.getCategoryPlot().getRenderer()).setSeriesPaint(0, ThemeManager.EMERALD);
        setChart(revBarHolder, revBar);

        // 2. Vehicle Category Pie Chart
        DefaultPieDataset<String> pieDs = new DefaultPieDataset<>();
        int totalCats = b.catCounts().values().stream().mapToInt(Integer::intValue).sum();
        if (totalCats == 0) {
            pieDs.setValue("No Records", 1);
        } else {
            b.catCounts().forEach((k, v) -> {
                if (v > 0) pieDs.setValue(k.getDisplayName() + " (" + v + ")", v);
            });
        }
        JFreeChart catPie = ChartFactory.createPieChart("Vehicle Category Distribution", pieDs, true, true, false);
        catPie.setBackgroundPaint(ThemeManager.card());
        catPie.getTitle().setPaint(ThemeManager.text());
        catPie.getTitle().setFont(new Font("Segoe UI", Font.BOLD, 13));
        @SuppressWarnings("unchecked")
        PiePlot<String> piePlot = (PiePlot<String>) catPie.getPlot();
        piePlot.setBackgroundPaint(ThemeManager.card());
        piePlot.setOutlineVisible(false);
        piePlot.setSectionPaint("No Records", ThemeManager.DISABLED_GREY);
        setChart(catPieHolder, catPie);

        // 3. Parking Occupancy Chart
        DefaultCategoryDataset occDs = new DefaultCategoryDataset();
        occDs.addValue(b.stats().getAvailableSlots(), "Slots", "Available");
        occDs.addValue(b.stats().getOccupiedSlots(), "Slots", "Occupied");
        occDs.addValue(b.stats().getReservedSlots(), "Slots", "Reserved");
        occDs.addValue(b.stats().getDisabledSlots(), "Slots", "Disabled");
        JFreeChart occChart = ChartFactory.createBarChart("Parking Occupancy Status", "Status", "Count",
                occDs, PlotOrientation.VERTICAL, false, true, false);
        styleCategoryChart(occChart);
        ((BarRenderer) occChart.getCategoryPlot().getRenderer()).setSeriesPaint(0, ThemeManager.EMERALD_DARK);
        setChart(occupancyChartHolder, occChart);

        // 4. Daily Revenue Line Chart
        DefaultCategoryDataset lineDs = new DefaultCategoryDataset();
        if (b.daily30().isEmpty()) {
            lineDs.addValue(0, "Daily Revenue", "Today");
        } else {
            b.daily30().forEach((d, amt) -> lineDs.addValue(amt, "Daily Revenue", d.substring(5)));
        }
        JFreeChart lineChart = ChartFactory.createLineChart("Daily Revenue Trend (14 Days)", "Date", "INR",
                lineDs, PlotOrientation.VERTICAL, false, true, false);
        styleCategoryChart(lineChart);
        ((LineAndShapeRenderer) lineChart.getCategoryPlot().getRenderer()).setSeriesPaint(0, ThemeManager.EMERALD);
        setChart(dailyLineHolder, lineChart);
    }

    private void styleCategoryChart(JFreeChart chart) {
        chart.setBackgroundPaint(ThemeManager.card());
        chart.getTitle().setPaint(ThemeManager.text());
        chart.getTitle().setFont(new Font("Segoe UI", Font.BOLD, 13));
        CategoryPlot plot = chart.getCategoryPlot();
        plot.setBackgroundPaint(ThemeManager.card());
        plot.setRangeGridlinePaint(ThemeManager.border());
        if (plot.getRangeAxis() instanceof org.jfree.chart.axis.NumberAxis na) {
            na.setAutoRangeMinimumSize(10.0);
            na.setAutoRangeIncludesZero(true);
            na.setStandardTickUnits(org.jfree.chart.axis.NumberAxis.createIntegerTickUnits());
        }
    }

    private void setChart(JPanel holder, JFreeChart chart) {
        holder.removeAll();
        holder.add(new ChartPanel(chart), BorderLayout.CENTER);
        holder.revalidate();
        holder.repaint();
    }

    private void loadSelectedReport() {
        ReportType type = (ReportType) reportTypeBox.getSelectedItem();
        if (type == null) return;
        UIHelper.runAsync(this, () -> reportService.generateReport(type),
                data -> {
                    this.currentReport = data;
                    reportModel.setColumnIdentifiers(data.getHeaders().toArray());
                    reportModel.setRowCount(0);
                    for (var row : data.getRows()) {
                        reportModel.addRow(row.toArray());
                    }
                }, err -> UIHelper.showError(this, err));
    }

    private void exportReport(String ext) {
        if (currentReport == null) {
            UIHelper.showError(this, "No Report", "Generate a report first.");
            return;
        }
        JFileChooser fc = new JFileChooser();
        String baseName = currentReport.getTitle().toLowerCase().replaceAll("[^a-z0-9]+", "_");
        fc.setSelectedFile(new File(baseName + "." + ext));
        if (fc.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File target = fc.getSelectedFile();
        UIHelper.runAsync(this, () -> {
            switch (ext) {
                case "csv" -> reportService.exportCsv(currentReport, target);
                case "xlsx" -> reportService.exportExcel(currentReport, target);
                case "pdf" -> reportService.exportPdf(currentReport, target);
                default -> throw new IllegalArgumentException("Unsupported format");
            }
            return target.getAbsolutePath();
        }, path -> UIHelper.showInfo(this, "Export Complete", "Report exported to:\n" + path),
                err -> UIHelper.showError(this, err));
    }
}
