package com.parking.ui;

import com.parking.dao.EmployeeDAO;
import com.parking.dao.SettingsDAO;
import com.parking.dao.TransactionDAO;
import com.parking.database.DatabaseConnection;
import com.parking.model.ParkingRate;
import com.parking.model.ParkingTicket;
import com.parking.model.VehicleType;
import com.parking.service.AuthenticationService;
import com.parking.service.MessagingService;
import com.parking.service.MessagingService.SmsProvider;
import com.parking.service.QRCodeService;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import java.awt.BorderLayout;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.Insets;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Persistent System Configuration, Parking Tariff Rates, Theme, Alerts, and Database Settings Panel.
 */
public class SettingsPanel extends JPanel implements RefreshablePanel {

    private final SettingsDAO settingsDAO = new SettingsDAO();
    private final TransactionDAO transactionDAO = new TransactionDAO();
    private final EmployeeDAO employeeDAO = new EmployeeDAO();
    private final boolean isAdmin;
    private final Runnable onThemeChanged;

    private final JTextField capacityField = new JTextField(10);
    private final JTextField graceField = new JTextField(10);
    private final JTextField maxHoursField = new JTextField(10);
    private final JTextField evRateField = new JTextField(10);
    private final JTextField lostFeeField = new JTextField(10);
    private final JTextField occThresholdField = new JTextField(10);
    private final JTextField qrPortalUrlField = new JTextField(16);
    private final JComboBox<SmsProvider> smsProviderBox = new JComboBox<>(SmsProvider.values());
    private final JTextField smsSenderField = new JTextField(16);
    private final JTextField smsAccountIdField = new JTextField(16);
    private final JPasswordField smsApiTokenField = new JPasswordField(16);
    private final JTextField smsWebhookField = new JTextField(16);
    private final JTextField upiVpaField = new JTextField(16);
    private final JTextField upiPayeeField = new JTextField(16);
    private final JCheckBox alertsEnabledBox = new JCheckBox("Enable Smart Alerts & Notifications");
    private final JComboBox<String> themeBox = new JComboBox<>(new String[]{"LIGHT", "DARK"});

    private final Map<VehicleType, JTextField> blockMinutesFields = new EnumMap<>(VehicleType.class);
    private final Map<VehicleType, JTextField> firstHourFields = new EnumMap<>(VehicleType.class);
    private final Map<VehicleType, JTextField> addHourFields = new EnumMap<>(VehicleType.class);

    private final JTextField dbHostField = new JTextField(16);
    private final JTextField dbPortField = new JTextField(8);
    private final JTextField dbNameField = new JTextField(16);
    private final JTextField dbUserField = new JTextField(16);
    private final JPasswordField dbPassField = new JPasswordField(16);

    public SettingsPanel(boolean isAdmin, Runnable onThemeChanged) {
        this.isAdmin = isAdmin;
        this.onThemeChanged = onThemeChanged;
        setLayout(new BorderLayout(16, 16));
        setOpaque(false);
        setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        buildUi();
    }

    private void buildUi() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UIHelper.createPageTitle("System Settings & Tariff Configuration",
                "Manage parking tariffs, reservation grace period, EV rates, lost-ticket fee, theme, and MySQL config"), BorderLayout.WEST);
        add(header, BorderLayout.NORTH);

        JPanel grid = new JPanel(new GridLayout(1, 2, 16, 16));
        grid.setOpaque(false);

        // Left: Operational Rules & Theme
        JPanel opsCard = UIHelper.createCardPanel(18);
        opsCard.setLayout(new GridBagLayout());
        GridBagConstraints gc = new GridBagConstraints();
        gc.insets = new Insets(6, 6, 6, 6);
        gc.fill = GridBagConstraints.HORIZONTAL;

        int r = 0;
        addRow(opsCard, gc, r++, "Parking Capacity:", capacityField);
        addRow(opsCard, gc, r++, "Reservation Grace Period (min):", graceField);
        addRow(opsCard, gc, r++, "Max Parking Duration (hrs):", maxHoursField);
        addRow(opsCard, gc, r++, "EV Charging Rate (INR/hr):", evRateField);
        addRow(opsCard, gc, r++, "Lost-Ticket Fee (INR):", lostFeeField);
        addRow(opsCard, gc, r++, "Occupancy Alert Threshold (%):", occThresholdField);
        addRow(opsCard, gc, r++, "Online QR Portal URL:", qrPortalUrlField);
        addRow(opsCard, gc, r++, "Mobile Gateway Provider:", smsProviderBox);
        addRow(opsCard, gc, r++, "Sender Number / Phone ID:", smsSenderField);
        smsSenderField.putClientProperty("JTextField.placeholderText", "e.g. +919876543210 or Phone ID");
        addRow(opsCard, gc, r++, "Account SID (Twilio only):", smsAccountIdField);
        addRow(opsCard, gc, r++, "API Key / Auth Token:", smsApiTokenField);
        addRow(opsCard, gc, r++, "Custom Webhook URL:", smsWebhookField);
        addRow(opsCard, gc, r++, "Merchant UPI ID (VPA):", upiVpaField);
        upiVpaField.putClientProperty("JTextField.placeholderText", "e.g. yourname@okaxis");
        addRow(opsCard, gc, r++, "UPI Payee Name:", upiPayeeField);
        addRow(opsCard, gc, r++, "Application Theme:", themeBox);

        gc.gridx = 0; gc.gridy = r++; gc.gridwidth = 2;
        alertsEnabledBox.setOpaque(false);
        opsCard.add(alertsEnabledBox, gc);

        JPanel opsBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        opsBtns.setOpaque(false);
        JButton linkWaBtn = UIHelper.createSecondaryButton("Link Personal WhatsApp (QR)");
        linkWaBtn.setEnabled(isAdmin);
        linkWaBtn.addActionListener(e -> WhatsAppLinkDialog.showDialog(this, this::refreshData));
        JButton testSmsBtn = UIHelper.createSecondaryButton("Test Mobile Dispatch");
        testSmsBtn.setEnabled(isAdmin);
        testSmsBtn.addActionListener(e -> testMobileDispatch());
        JButton saveOpsBtn = UIHelper.createPrimaryButton("Save System Settings");
        saveOpsBtn.addActionListener(e -> saveSystemSettings());
        opsBtns.add(linkWaBtn);
        opsBtns.add(testSmsBtn);
        opsBtns.add(saveOpsBtn);
        gc.gridy = r++;
        opsCard.add(opsBtns, gc);

        if (!isAdmin) {
            capacityField.setEditable(false);
            graceField.setEditable(false);
            maxHoursField.setEditable(false);
            evRateField.setEditable(false);
            lostFeeField.setEditable(false);
            occThresholdField.setEditable(false);
            qrPortalUrlField.setEditable(false);
            smsProviderBox.setEnabled(false);
            smsSenderField.setEditable(false);
            smsAccountIdField.setEditable(false);
            smsApiTokenField.setEditable(false);
            smsWebhookField.setEditable(false);
            upiVpaField.setEditable(false);
            upiPayeeField.setEditable(false);
            alertsEnabledBox.setEnabled(false);
            saveOpsBtn.setText("Apply Theme Preference");
        }

        // Right: Tariff Rates + Database Settings
        JPanel rightCol = new JPanel(new GridLayout(2, 1, 14, 14));
        rightCol.setOpaque(false);

        JPanel rateCard = UIHelper.createCardPanel(16);
        rateCard.setLayout(new BorderLayout(8, 8));
        JLabel rTitle = new JLabel("Parking Tariff Rates & Time Block (INR)");
        rTitle.setFont(new Font("Segoe UI", Font.BOLD, 14));
        JPanel rateGrid = new JPanel(new GridLayout(VehicleType.values().length + 1, 4, 8, 6));
        rateGrid.setOpaque(false);
        rateGrid.add(bold("Vehicle Category"));
        rateGrid.add(bold("Time Block (Mins)"));
        rateGrid.add(bold("First Block (INR)"));
        rateGrid.add(bold("Extra Block (INR)"));

        for (VehicleType vt : VehicleType.values()) {
            JTextField bm = new JTextField("60", 5);
            JTextField f1 = new JTextField(7);
            JTextField f2 = new JTextField(7);
            bm.setEditable(isAdmin);
            f1.setEditable(isAdmin);
            f2.setEditable(isAdmin);
            blockMinutesFields.put(vt, bm);
            firstHourFields.put(vt, f1);
            addHourFields.put(vt, f2);
            rateGrid.add(new JLabel(vt.getDisplayName()));
            rateGrid.add(bm);
            rateGrid.add(f1);
            rateGrid.add(f2);
        }

        JButton saveRatesBtn = UIHelper.createPrimaryButton("Update Parking Rates");
        saveRatesBtn.setEnabled(isAdmin);
        saveRatesBtn.addActionListener(e -> saveRates());
        JPanel rateBtnRow = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        rateBtnRow.setOpaque(false);
        rateBtnRow.add(saveRatesBtn);

        rateCard.add(rTitle, BorderLayout.NORTH);
        rateCard.add(rateGrid, BorderLayout.CENTER);
        rateCard.add(rateBtnRow, BorderLayout.SOUTH);

        JPanel dbCard = UIHelper.createCardPanel(16);
        dbCard.setLayout(new GridBagLayout());
        GridBagConstraints dgc = new GridBagConstraints();
        dgc.insets = new Insets(4, 6, 4, 6);
        dgc.fill = GridBagConstraints.HORIZONTAL;
        int dr = 0;
        addRow(dbCard, dgc, dr++, "MySQL Host:", dbHostField);
        addRow(dbCard, dgc, dr++, "MySQL Port:", dbPortField);
        addRow(dbCard, dgc, dr++, "Database Name:", dbNameField);
        addRow(dbCard, dgc, dr++, "DB Username:", dbUserField);
        addRow(dbCard, dgc, dr++, "DB Password:", dbPassField);

        JPanel dbBtns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        dbBtns.setOpaque(false);
        JButton testDbBtn = UIHelper.createSecondaryButton("Test Connection");
        JButton saveDbBtn = UIHelper.createPrimaryButton("Save DB Settings");
        saveDbBtn.setEnabled(isAdmin);
        testDbBtn.addActionListener(e -> testDbConnection());
        saveDbBtn.addActionListener(e -> saveDbSettings());
        dbBtns.add(testDbBtn);
        dbBtns.add(saveDbBtn);

        dgc.gridx = 0; dgc.gridy = dr; dgc.gridwidth = 2;
        dbCard.add(dbBtns, dgc);

        rightCol.add(rateCard);
        rightCol.add(dbCard);

        grid.add(opsCard);
        grid.add(rightCol);
        add(new JScrollPane(grid), BorderLayout.CENTER);
    }

    private void addRow(JPanel panel, GridBagConstraints gc, int row, String label, java.awt.Component comp) {
        gc.gridwidth = 1;
        gc.gridy = row;
        gc.gridx = 0;
        gc.weightx = 0.45;
        JLabel l = new JLabel(label);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        panel.add(l, gc);
        gc.gridx = 1;
        gc.weightx = 0.55;
        panel.add(comp, gc);
    }

    private JLabel bold(String s) {
        JLabel l = new JLabel(s);
        l.setFont(new Font("Segoe UI", Font.BOLD, 12));
        return l;
    }

    private void testMobileDispatch() {
        String testNumber = JOptionPane.showInputDialog(this,
                "Enter recipient mobile number to test background QR & greeting dispatch (save settings first):",
                smsSenderField.getText().trim());
        if (testNumber == null || testNumber.isBlank()) {
            return;
        }
        UIHelper.runAsync(this, () -> {
            QRCodeService qr = new QRCodeService();
            ParkingTicket t = new ParkingTicket();
            t.setTicketId("TKT-TEST-0001");
            t.setVehicleNumber("TN01TEST01");
            t.setVehicleType(VehicleType.CAR);
            t.setSlotNumber("CAR-01");
            t.setEntryTime(LocalDateTime.now());
            t.setQrPayload(qr.buildSafePayload(t.getTicketId(), t.getVehicleNumber(), t.getSlotNumber()));
            t.setQrImage(qr.generateQrImage(t.getQrPayload(), 180));
            return new MessagingService().dispatchEntryGreetingAndQr(t, "Test Driver", testNumber);
        }, res -> UIHelper.showInfo(this, "Mobile Dispatch Test Result",
                "Channel: " + res.getLog().getDeliveryChannel()
                        + "\nStatus: " + res.getLog().getDeliveryStatus()
                        + "\nRecipient: " + res.getLog().getMobileNumber()),
                err -> UIHelper.showError(this, err));
    }

    private void saveSystemSettings() {
        String selectedTheme = (String) themeBox.getSelectedItem();
        if (!isAdmin) {
            ThemeManager.applyTheme("DARK".equalsIgnoreCase(selectedTheme));
            if (onThemeChanged != null) onThemeChanged.run();
            return;
        }
        try {
            int cap = Integer.parseInt(capacityField.getText().trim());
            int grace = Integer.parseInt(graceField.getText().trim());
            int maxHrs = Integer.parseInt(maxHoursField.getText().trim());
            BigDecimal evRate = new BigDecimal(evRateField.getText().trim());
            BigDecimal lostFee = new BigDecimal(lostFeeField.getText().trim());
            int threshold = Integer.parseInt(occThresholdField.getText().trim());
            if (cap <= 0 || grace < 0 || maxHrs <= 0 || evRate.signum() < 0 || lostFee.signum() < 0 || threshold <= 0) {
                throw new IllegalArgumentException("Numeric settings must be positive.");
            }

            Map<String, String> map = new LinkedHashMap<>();
            map.put("parking_capacity", String.valueOf(cap));
            map.put("reservation_grace_minutes", String.valueOf(grace));
            map.put("max_parking_hours", String.valueOf(maxHrs));
            map.put("ev_charging_hourly_rate", evRate.toPlainString());
            map.put("lost_ticket_fee", lostFee.toPlainString());
            SmsProvider selectedProvider = (SmsProvider) smsProviderBox.getSelectedItem();
            map.put("occupancy_alert_threshold", String.valueOf(threshold));
            map.put("qr_portal_base_url", qrPortalUrlField.getText().trim());
            map.put("sms_provider", selectedProvider != null ? selectedProvider.name() : "NONE_DEMO");
            map.put("sms_sender_number", smsSenderField.getText().trim());
            map.put("sms_account_id", smsAccountIdField.getText().trim());
            map.put("sms_webhook_url", smsWebhookField.getText().trim());
            map.put("upi_vpa", upiVpaField.getText().trim());
            map.put("upi_payee_name", upiPayeeField.getText().trim());
            map.put("alerts_enabled", String.valueOf(alertsEnabledBox.isSelected()));
            map.put("app_theme", selectedTheme);
            String apiToken = new String(smsApiTokenField.getPassword()).trim();

            UIHelper.runAsync(this, () -> {
                AuthenticationService.requireAdmin();
                settingsDAO.saveAll(map);
                DatabaseConnection.saveUserProperty("sms.api.token", apiToken);
                employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                        AuthenticationService.currentActorUsername(),
                        "SETTINGS_UPDATE", "Updated system settings");
                return null;
            }, ok -> {
                ThemeManager.applyTheme("DARK".equalsIgnoreCase(selectedTheme));
                if (onThemeChanged != null) onThemeChanged.run();
                UIHelper.showInfo(this, "Saved", "System settings saved persistently.");
            }, err -> UIHelper.showError(this, err));
        } catch (Exception ex) {
            UIHelper.showError(this, "Invalid Input", "Check numeric settings values: " + ex.getMessage());
        }
    }

    private void saveRates() {
        try {
            Map<VehicleType, Object[]> updated = new EnumMap<>(VehicleType.class);
            for (VehicleType vt : VehicleType.values()) {
                int mins = Integer.parseInt(blockMinutesFields.get(vt).getText().trim());
                BigDecimal r1 = new BigDecimal(firstHourFields.get(vt).getText().trim());
                BigDecimal r2 = new BigDecimal(addHourFields.get(vt).getText().trim());
                if (mins <= 0 || r1.signum() < 0 || r2.signum() < 0) {
                    throw new IllegalArgumentException("Time block must be > 0 and rates >= 0.");
                }
                updated.put(vt, new Object[]{mins, r1, r2});
            }
            UIHelper.runAsync(this, () -> {
                AuthenticationService.requireAdmin();
                for (Map.Entry<VehicleType, Object[]> e : updated.entrySet()) {
                    transactionDAO.updateRate(
                            e.getKey(),
                            (Integer) e.getValue()[0],
                            (BigDecimal) e.getValue()[1],
                            (BigDecimal) e.getValue()[2]);
                }
                employeeDAO.insertAuditLog(AuthenticationService.currentEmployeeId(),
                        AuthenticationService.currentActorUsername(),
                        "RATES_UPDATE", "Updated parking tariff rates and time blocks");
                return null;
            }, ok -> UIHelper.showInfo(this, "Rates Updated", "Parking tariff rates & time blocks saved to MySQL."),
                    err -> UIHelper.showError(this, err));
        } catch (Exception ex) {
            UIHelper.showError(this, "Invalid Rate", "Enter valid time block minutes and decimal amounts: " + ex.getMessage());
        }
    }

    private void testDbConnection() {
        UIHelper.runAsync(this, DatabaseConnection::testConnection,
                ok -> {
                    if (ok) {
                        UIHelper.showInfo(this, "Database OK", "Successfully connected to MySQL database.");
                    } else {
                        UIHelper.showError(this, "Connection Failed", "Could not connect to MySQL with current settings.");
                    }
                }, err -> UIHelper.showError(this, err));
    }

    private void saveDbSettings() {
        UIHelper.runAsync(this, () -> {
            AuthenticationService.requireAdmin();
            DatabaseConnection.saveUserDbConfig(
                    dbHostField.getText(), dbPortField.getText(), dbNameField.getText(),
                    dbUserField.getText(), new String(dbPassField.getPassword()));
            return DatabaseConnection.testConnection();
        }, connected -> UIHelper.showInfo(this, "Database Config Saved",
                connected ? "Database settings saved and verified."
                        : "Settings saved, but connection failed. Verify MySQL credentials."),
                err -> UIHelper.showError(this, err));
    }

    @Override
    public void refreshData() {
        UIHelper.runAsync(this, () -> new Object[]{
                        settingsDAO.getAllSettings(),
                        transactionDAO.getAllRates()
                },
                res -> {
                    @SuppressWarnings("unchecked")
                    Map<String, String> settings = (Map<String, String>) res[0];
                    @SuppressWarnings("unchecked")
                    List<ParkingRate> rates = (List<ParkingRate>) res[1];

                    capacityField.setText(settings.getOrDefault("parking_capacity", "36"));
                    graceField.setText(settings.getOrDefault("reservation_grace_minutes", "30"));
                    maxHoursField.setText(settings.getOrDefault("max_parking_hours", "24"));
                    evRateField.setText(settings.getOrDefault("ev_charging_hourly_rate", "40.00"));
                    lostFeeField.setText(settings.getOrDefault("lost_ticket_fee", "100.00"));
                    occThresholdField.setText(settings.getOrDefault("occupancy_alert_threshold", "80"));
                    qrPortalUrlField.setText(settings.getOrDefault("qr_portal_base_url", "https://smark-parking-management.vercel.app/ticket"));
                    smsProviderBox.setSelectedItem(SmsProvider.fromString(settings.getOrDefault("sms_provider", "NONE_DEMO")));
                    smsSenderField.setText(settings.getOrDefault("sms_sender_number", ""));
                    smsAccountIdField.setText(settings.getOrDefault("sms_account_id", ""));
                    smsApiTokenField.setText(DatabaseConnection.getUserProperty("sms.api.token", ""));
                    smsWebhookField.setText(settings.getOrDefault("sms_webhook_url", ""));
                    upiVpaField.setText(settings.getOrDefault("upi_vpa", "smartparking@upi"));
                    upiPayeeField.setText(settings.getOrDefault("upi_payee_name", "Smart City Parking"));
                    alertsEnabledBox.setSelected(Boolean.parseBoolean(settings.getOrDefault("alerts_enabled", "true")));
                    themeBox.setSelectedItem(settings.getOrDefault("app_theme", "LIGHT"));

                    for (ParkingRate pr : rates) {
                        JTextField bm = blockMinutesFields.get(pr.getVehicleType());
                        JTextField f1 = firstHourFields.get(pr.getVehicleType());
                        JTextField f2 = addHourFields.get(pr.getVehicleType());
                        if (bm != null) bm.setText(String.valueOf(pr.getBlockMinutes()));
                        if (f1 != null) f1.setText(pr.getFirstHourRate().toPlainString());
                        if (f2 != null) f2.setText(pr.getAdditionalHourRate().toPlainString());
                    }

                    dbHostField.setText(DatabaseConnection.getHost());
                    dbPortField.setText(DatabaseConnection.getPort());
                    dbNameField.setText(DatabaseConnection.getDatabaseName());
                    dbUserField.setText(DatabaseConnection.getUser());
                    dbPassField.setText(DatabaseConnection.getPassword());
                }, err -> UIHelper.showError(this, err));
    }
}
