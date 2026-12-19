package com.parking.ui;

import com.parking.dao.SettingsDAO;
import com.parking.database.DatabaseConnection;
import com.parking.model.UserSession;
import com.parking.service.AuthenticationService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;

/**
 * Secure Smart City Login Screen supporting Administrator and Operator authentication.
 */
public class LoginFrame extends JFrame {

    private final AuthenticationService authService = new AuthenticationService();
    private final JTextField usernameField = new JTextField(20);
    private final JPasswordField passwordField = new JPasswordField(20);
    private final JLabel statusLabel = new JLabel(" ", SwingConstants.CENTER);
    private final JButton loginButton = UIHelper.createPrimaryButton("Sign In");
    private final JCheckBox showPasswordBox = new JCheckBox("Show password");

    public LoginFrame() {
        setTitle("Smart Parking Lot Management System - Sign In");
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setSize(880, 540);
        setMinimumSize(new Dimension(760, 480));
        setLocationRelativeTo(null);
        buildUi();
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(ThemeManager.bg());

        // Left Emerald Smart City Hero Panel
        JPanel hero = new JPanel(new GridBagLayout());
        hero.setPreferredSize(new Dimension(370, 540));
        hero.setBackground(ThemeManager.EMERALD_DEEP);
        hero.setBorder(BorderFactory.createEmptyBorder(32, 28, 32, 28));

        GridBagConstraints hgc = new GridBagConstraints();
        hgc.gridx = 0;
        hgc.gridy = 0;
        hgc.anchor = GridBagConstraints.WEST;
        hgc.insets = new Insets(0, 0, 16, 0);

        JLabel iconLbl = new JLabel(SmartIcons.of(SmartIcons.Kind.LOGO, 54, Color.WHITE));
        hero.add(iconLbl, hgc);

        hgc.gridy++;
        JLabel appTitle = new JLabel("<html><div style='color:white;font-size:21px;font-weight:bold;'>SMART PARKING<br>LOT MANAGEMENT</div></html>");
        hero.add(appTitle, hgc);

        hgc.gridy++;
        JLabel desc = new JLabel("<html><div style='color:#D1FAE5;font-size:11px;line-height:1.5;'>"
                + "Automated Smart City Parking Operations<br><br>"
                + "&#8226; Intelligent Slot Allocation &amp; Live Grid<br>"
                + "&#8226; ZXing QR Digital Tickets &amp; Receipts<br>"
                + "&#8226; Advance Reservations &amp; EV Charging<br>"
                + "&#8226; Real-Time Analytics &amp; Reports"
                + "</div></html>");
        hero.add(desc, hgc);

        hgc.gridy++;
        hgc.insets = new Insets(24, 0, 0, 0);
        JLabel guideLbl = new JLabel("<html><div style='color:#A7F3D0;font-size:10px;'>"
                + "Faculty Guide: Mr. R.P. Ram Vignesh<br>"
                + "B.Tech Smart City OOP Project"
                + "</div></html>");
        hero.add(guideLbl, hgc);

        // Right Login Form Card
        JPanel rightWrapper = new JPanel(new GridBagLayout());
        rightWrapper.setBackground(ThemeManager.bg());

        JPanel formCard = UIHelper.createCardPanel(28);
        formCard.setLayout(new GridBagLayout());
        formCard.setPreferredSize(new Dimension(390, 390));

        GridBagConstraints gc = new GridBagConstraints();
        gc.gridx = 0;
        gc.gridy = 0;
        gc.gridwidth = 2;
        gc.fill = GridBagConstraints.HORIZONTAL;
        gc.insets = new Insets(0, 0, 4, 0);

        JLabel heading = new JLabel("Welcome Back");
        heading.setFont(new Font("Segoe UI", Font.BOLD, 22));
        heading.setForeground(ThemeManager.text());
        formCard.add(heading, gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, 18, 0);
        JLabel sub = new JLabel("Sign in with your Administrator or Operator credentials");
        sub.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        sub.setForeground(ThemeManager.muted());
        formCard.add(sub, gc);

        gc.gridy++;
        gc.insets = new Insets(4, 0, 4, 0);
        JLabel userLbl = new JLabel("Username");
        userLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        formCard.add(userLbl, gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, 12, 0);
        usernameField.putClientProperty("JTextField.placeholderText", "e.g. admin or operator");
        usernameField.setPreferredSize(new Dimension(300, 36));
        formCard.add(usernameField, gc);

        gc.gridy++;
        gc.insets = new Insets(4, 0, 4, 0);
        JLabel passLbl = new JLabel("Password");
        passLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        formCard.add(passLbl, gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, 6, 0);
        passwordField.putClientProperty("JTextField.placeholderText", "Enter password");
        passwordField.setPreferredSize(new Dimension(300, 36));
        formCard.add(passwordField, gc);

        gc.gridy++;
        gc.insets = new Insets(0, 0, 12, 0);
        showPasswordBox.setOpaque(false);
        char defaultEcho = passwordField.getEchoChar();
        showPasswordBox.addActionListener(e ->
                passwordField.setEchoChar(showPasswordBox.isSelected() ? (char) 0 : defaultEcho));
        formCard.add(showPasswordBox, gc);

        gc.gridy++;
        gc.insets = new Insets(2, 0, 10, 0);
        loginButton.setPreferredSize(new Dimension(300, 40));
        formCard.add(loginButton, gc);

        gc.gridy++;
        gc.insets = new Insets(2, 0, 6, 0);
        statusLabel.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        statusLabel.setForeground(ThemeManager.OCCUPIED_RED);
        formCard.add(statusLabel, gc);

        gc.gridy++;
        JLabel dbStatus = new JLabel(DatabaseConnection.testConnection()
                ? "Database Connected (MySQL)" : "Database Offline - Check Settings", SwingConstants.CENTER);
        dbStatus.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        dbStatus.setForeground(DatabaseConnection.testConnection() ? ThemeManager.EMERALD : ThemeManager.RESERVED_ORANGE);
        formCard.add(dbStatus, gc);

        rightWrapper.add(formCard);

        root.add(hero, BorderLayout.WEST);
        root.add(rightWrapper, BorderLayout.CENTER);
        setContentPane(root);

        loginButton.addActionListener(e -> performLogin());
        getRootPane().setDefaultButton(loginButton);
    }

    private void performLogin() {
        String user = usernameField.getText().trim();
        String pass = new String(passwordField.getPassword());
        if (user.isEmpty() || pass.isEmpty()) {
            statusLabel.setText("Please enter both username and password.");
            return;
        }

        loginButton.setEnabled(false);
        statusLabel.setForeground(ThemeManager.muted());
        statusLabel.setText("Authenticating...");

        UIHelper.runAsync(
                getRootPane(),
                () -> authService.login(user, pass),
                session -> {
                    loginButton.setEnabled(true);
                    openMainDashboard(session);
                },
                err -> {
                    loginButton.setEnabled(true);
                    statusLabel.setForeground(ThemeManager.OCCUPIED_RED);
                    statusLabel.setText(err.getMessage());
                }
        );
    }

    private void openMainDashboard(UserSession session) {
        String theme = new SettingsDAO().getString("app_theme", "LIGHT");
        ThemeManager.applyTheme("DARK".equalsIgnoreCase(theme));
        SwingUtilities.invokeLater(() -> {
            MainDashboard dashboard = new MainDashboard(session);
            dashboard.setVisible(true);
            dispose();
        });
    }
}
