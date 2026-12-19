package com.parking.ui;

import com.parking.model.UserSession;
import com.parking.service.AuthenticationService;
import com.parking.ui.SmartIcons.Kind;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Main Application Frame featuring the 13-item Smart City sidebar navigation and live panels.
 */
public class MainDashboard extends JFrame {

    private final UserSession session;
    private final AuthenticationService authService = new AuthenticationService();

    private final CardLayout cardLayout = new CardLayout();
    private final JPanel contentHost = new JPanel(cardLayout);
    private final Map<String, RefreshablePanel> panels = new LinkedHashMap<>();
    private final Map<String, JButton> navButtons = new LinkedHashMap<>();

    private final JButton themeToggleBtn = UIHelper.createSecondaryButton("Dark Mode");
    private String activeKey = "DASHBOARD";

    public MainDashboard(UserSession session) {
        this.session = session;
        setTitle("Smart Parking Lot Management System - " + session.getDisplayName() + " [" + session.getRole() + "]");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(1340, 840);
        setMinimumSize(new Dimension(1120, 700));
        setLocationRelativeTo(null);
        buildUi();
        navigateTo("DASHBOARD");
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(ThemeManager.bg());

        // Sidebar
        JPanel sidebar = new JPanel(new BorderLayout());
        sidebar.setPreferredSize(new Dimension(240, 800));
        sidebar.setBackground(ThemeManager.EMERALD_DEEP);
        sidebar.setBorder(BorderFactory.createEmptyBorder(16, 12, 16, 12));

        JPanel brand = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 4));
        brand.setOpaque(false);
        brand.add(new JLabel(SmartIcons.of(Kind.LOGO, 34, Color.WHITE)));
        JLabel brandTitle = new JLabel("<html><div style='color:white;font-weight:bold;font-size:13px;'>SMART PARKING</div>"
                + "<div style='color:#A7F3D0;font-size:9px;'>Smart City Edition</div></html>");
        brand.add(brandTitle);
        sidebar.add(brand, BorderLayout.NORTH);

        JPanel navList = new JPanel();
        navList.setOpaque(false);
        navList.setLayout(new BoxLayout(navList, BoxLayout.Y_AXIS));
        navList.setBorder(BorderFactory.createEmptyBorder(16, 0, 8, 0));

        Runnable onGlobalChange = () -> {
            RefreshablePanel dash = panels.get("DASHBOARD");
            if (dash != null) {
                dash.refreshData();
            }
        };

        registerPanel("DASHBOARD", "Dashboard", Kind.DASHBOARD, new DashboardPanel(), navList);
        registerPanel("ENTRY", "Vehicle Entry", Kind.ENTRY, new VehicleEntryPanel(onGlobalChange), navList);
        registerPanel("EXIT", "Vehicle Exit", Kind.EXIT, new VehicleExitPanel(onGlobalChange), navList);
        registerPanel("SLOTS", "Parking Slots", Kind.SLOTS, new ParkingSlotPanel(session.isAdmin(), onGlobalChange), navList);
        registerPanel("RESERVATIONS", "Reservations", Kind.RESERVATION, new ReservationPanel(onGlobalChange), navList);
        registerPanel("QR", "QR Tickets", Kind.QR, new QRCodePanel(), navList);
        registerPanel("EV", "EV Parking", Kind.EV, new EVParkingPanel(), navList);
        registerPanel("HISTORY", "Parking History", Kind.HISTORY, new HistoryPanel(), navList);
        registerPanel("PAYMENTS", "Payments", Kind.PAYMENT, new PaymentPanel(), navList);
        registerPanel("ANALYTICS", "Analytics & Reports", Kind.ANALYTICS, new ReportsPanel(), navList);
        registerPanel("EMPLOYEES", "Employee Management", Kind.EMPLOYEES, new EmployeePanel(session.isAdmin()), navList);
        registerPanel("SETTINGS", "Settings", Kind.SETTINGS, new SettingsPanel(session.isAdmin(), this::syncThemeButton), navList);

        navList.add(Box.createVerticalGlue());
        JButton logoutBtn = createNavButton("Logout", Kind.LOGOUT);
        logoutBtn.addActionListener(e -> performLogout());
        navList.add(logoutBtn);

        sidebar.add(navList, BorderLayout.CENTER);

        // Top Bar
        JPanel topBar = new JPanel(new BorderLayout());
        topBar.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, ThemeManager.border()),
                BorderFactory.createEmptyBorder(10, 18, 10, 18)
        ));
        topBar.setOpaque(false);

        JLabel welcomeLbl = new JLabel("Signed in as: " + session.getDisplayName()
                + "   |   Role: " + session.getRole()
                + "   |   Guide: Mr. R.P. Ram Vignesh");
        welcomeLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));

        JPanel rightTop = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        rightTop.setOpaque(false);
        syncThemeButton();
        themeToggleBtn.addActionListener(e -> {
            ThemeManager.applyTheme(!ThemeManager.isDarkMode());
            syncThemeButton();
            navigateTo(activeKey);
        });
        rightTop.add(themeToggleBtn);

        topBar.add(welcomeLbl, BorderLayout.WEST);
        topBar.add(rightTop, BorderLayout.EAST);

        JPanel mainArea = new JPanel(new BorderLayout());
        mainArea.setOpaque(false);
        mainArea.add(topBar, BorderLayout.NORTH);
        contentHost.setOpaque(false);
        mainArea.add(contentHost, BorderLayout.CENTER);

        root.add(sidebar, BorderLayout.WEST);
        root.add(mainArea, BorderLayout.CENTER);
        setContentPane(root);
    }

    private void registerPanel(String key, String label, Kind iconKind, RefreshablePanel panel, JPanel navList) {
        panels.put(key, panel);
        contentHost.add((JPanel) panel, key);

        JButton btn = createNavButton(label, iconKind);
        btn.addActionListener(e -> navigateTo(key));
        navButtons.put(key, btn);
        navList.add(btn);
        navList.add(Box.createVerticalStrut(4));
    }

    private JButton createNavButton(String text, Kind iconKind) {
        JButton btn = new JButton(text, SmartIcons.of(iconKind, 18, Color.WHITE));
        btn.setHorizontalAlignment(SwingConstants.LEFT);
        btn.setIconTextGap(12);
        btn.setMaximumSize(new Dimension(216, 38));
        btn.setPreferredSize(new Dimension(216, 38));
        btn.setForeground(Color.WHITE);
        btn.setBackground(ThemeManager.EMERALD_DEEP);
        btn.setFocusPainted(false);
        btn.setBorderPainted(false);
        btn.setFont(new Font("Segoe UI", Font.BOLD, 13));
        btn.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return btn;
    }

    public void navigateTo(String key) {
        this.activeKey = key;
        cardLayout.show(contentHost, key);
        for (Map.Entry<String, JButton> entry : navButtons.entrySet()) {
            boolean selected = entry.getKey().equals(key);
            entry.getValue().setBackground(selected ? ThemeManager.EMERALD : ThemeManager.EMERALD_DEEP);
        }
        RefreshablePanel target = panels.get(key);
        if (target != null) {
            target.refreshData();
        }
    }

    private void syncThemeButton() {
        themeToggleBtn.setText(ThemeManager.isDarkMode() ? "Light Mode" : "Dark Mode");
    }

    private void performLogout() {
        if (!UIHelper.confirm(this, "Logout", "Sign out from Smart Parking Lot Management System?")) {
            return;
        }
        authService.logout();
        SwingUtilities.invokeLater(() -> {
            new LoginFrame().setVisible(true);
            dispose();
        });
    }
}
