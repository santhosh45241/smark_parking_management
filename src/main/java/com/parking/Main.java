package com.parking;

import com.parking.dao.SettingsDAO;
import com.parking.database.DatabaseInitializer;
import com.parking.service.MessagingService.SmsProvider;
import com.parking.service.WhatsAppBridgeService;
import com.parking.ui.LoginFrame;
import com.parking.ui.ThemeManager;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;

/**
 * Application entry point for Smart Parking Lot Management System.
 */
public class Main {

    public static void main(String[] args) {
        ThemeManager.applyTheme(false);

        try {
            DatabaseInitializer.initialize();
            SettingsDAO settingsDAO = new SettingsDAO();
            String savedTheme = settingsDAO.getString("app_theme", "LIGHT");
            if ("DARK".equalsIgnoreCase(savedTheme)) {
                ThemeManager.applyTheme(true);
            }
            if (SmsProvider.LOCAL_WHATSAPP_BRIDGE.name().equalsIgnoreCase(settingsDAO.getString("sms_provider", ""))) {
                Thread bridgeStarter = new Thread(() -> {
                    try {
                        new WhatsAppBridgeService().ensureBridgeStarted();
                    } catch (Exception ignored) {
                    }
                }, "whatsapp-bridge-starter");
                bridgeStarter.setDaemon(true);
                bridgeStarter.start();
            }
        } catch (Exception ex) {
            SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                    null,
                    "Warning: Unable to initialize MySQL database automatically.\n"
                            + "Reason: " + ex.getMessage() + "\n\n"
                            + "Ensure MySQL 8+ is running and check src/main/resources/config.properties.",
                    "Database Connection Warning",
                    JOptionPane.WARNING_MESSAGE
            ));
        }

        SwingUtilities.invokeLater(() -> new
         LoginFrame().setVisible(true));
    }
}
