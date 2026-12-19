package com.parking.ui;

import com.parking.dao.SettingsDAO;
import com.parking.service.MessagingService.SmsProvider;
import com.parking.service.WhatsAppBridgeService;
import com.parking.service.WhatsAppBridgeService.BridgeStatus;

import javax.swing.BorderFactory;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.SwingConstants;
import javax.swing.Timer;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.sql.SQLException;

/**
 * Modal dialog that launches the local WhatsApp Web bridge and displays the one-time QR
 * code for linking the user's personal WhatsApp number.
 */
public class WhatsAppLinkDialog extends JDialog {

    private final WhatsAppBridgeService bridgeService = new WhatsAppBridgeService();
    private final SettingsDAO settingsDAO = new SettingsDAO();
    private final Runnable onLinkedCallback;

    private final JLabel statusLbl = new JLabel("Starting local WhatsApp bridge...", SwingConstants.CENTER);
    private final JLabel qrLbl = new JLabel("Preparing WhatsApp QR...", SwingConstants.CENTER);
    private final JButton disconnectBtn = UIHelper.createDangerButton("Unlink WhatsApp");
    private Timer pollTimer;
    private boolean savedOnLink = false;

    public WhatsAppLinkDialog(Window owner, Runnable onLinkedCallback) {
        super(owner, "Link Your Personal WhatsApp (One-Time QR Scan)", ModalityType.APPLICATION_MODAL);
        this.onLinkedCallback = onLinkedCallback;
        setSize(470, 480);
        setLocationRelativeTo(owner);
        buildUi();
        startBridgeAndPoll();
    }

    private void buildUi() {
        JPanel root = new JPanel(new BorderLayout(12, 12));
        root.setBorder(BorderFactory.createEmptyBorder(18, 18, 18, 18));

        JLabel title = new JLabel("<html><center><b>Automate WhatsApp QR &amp; Greeting Dispatch</b><br>"
                + "<span style='color:gray;font-size:10px;'>Open WhatsApp on your phone &rarr; Linked Devices &rarr; Link a Device</span></center></html>",
                SwingConstants.CENTER);
        title.setFont(new Font("Segoe UI", Font.PLAIN, 13));
        root.add(title, BorderLayout.NORTH);

        JPanel center = new JPanel(new BorderLayout(10, 10));
        qrLbl.setPreferredSize(new Dimension(290, 290));
        qrLbl.setBorder(BorderFactory.createLineBorder(ThemeManager.border()));
        statusLbl.setFont(new Font("Segoe UI", Font.BOLD, 12));
        statusLbl.setForeground(ThemeManager.EMERALD_DARK);

        center.add(qrLbl, BorderLayout.CENTER);
        center.add(statusLbl, BorderLayout.SOUTH);
        root.add(center, BorderLayout.CENTER);

        JPanel btns = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        disconnectBtn.setEnabled(false);
        disconnectBtn.addActionListener(e -> unlinkWhatsApp());
        JButton closeBtn = UIHelper.createSecondaryButton("Close");
        closeBtn.addActionListener(e -> dispose());
        btns.add(disconnectBtn);
        btns.add(closeBtn);
        root.add(btns, BorderLayout.SOUTH);

        setContentPane(root);
    }

    private void startBridgeAndPoll() {
        UIHelper.runAsync(getRootPane(), () -> {
            bridgeService.ensureBridgeStarted();
            return null;
        }, ok -> {
            pollTimer = new Timer(1500, e -> refreshStatus());
            pollTimer.setInitialDelay(300);
            pollTimer.start();
        }, err -> statusLbl.setText("Error starting bridge: "
                + (err.getMessage() != null ? err.getMessage() : err.getClass().getSimpleName())));
    }

    private void refreshStatus() {
        UIHelper.runAsync(null, bridgeService::getStatus,
                this::applyStatus,
                err -> statusLbl.setText("Waiting for bridge..."));
    }

    private void applyStatus(BridgeStatus st) {
        statusLbl.setText(st.getStatusText());
        if (st.isReady()) {
            disconnectBtn.setEnabled(true);
            qrLbl.setIcon(null);
            String phoneDisplay = st.getPhoneNumber() != null ? "+" + st.getPhoneNumber() : "Linked Account";
            qrLbl.setText("<html><center><div style='color:#10B981;font-size:16px;font-weight:bold;'>CONNECTED</div><br>"
                    + "<b>Sender Number:</b> " + phoneDisplay + "<br><br>"
                    + "Every Vehicle Entry with a mobile number will now<br>"
                    + "automatically send the Digital QR Pass &amp; greeting<br>"
                    + "from your WhatsApp in the background!</center></html>");
            if (!savedOnLink) {
                savedOnLink = true;
                persistLinkedProvider(phoneDisplay);
            }
        } else if (st.getQrImage() != null) {
            disconnectBtn.setEnabled(false);
            qrLbl.setText(null);
            qrLbl.setIcon(new ImageIcon(st.getQrImage()));
        } else {
            disconnectBtn.setEnabled(false);
            qrLbl.setIcon(null);
            qrLbl.setText("<html><center>" + st.getStatusText() + "</center></html>");
        }
    }

    private void persistLinkedProvider(String phoneDisplay) {
        UIHelper.runAsync(getRootPane(), () -> {
            settingsDAO.saveSetting("sms_provider", SmsProvider.LOCAL_WHATSAPP_BRIDGE.name());
            if (phoneDisplay != null && phoneDisplay.startsWith("+")) {
                settingsDAO.saveSetting("sms_sender_number", phoneDisplay);
            }
            return null;
        }, ok -> {
            if (onLinkedCallback != null) {
                onLinkedCallback.run();
            }
        }, err -> {
            if (err instanceof SQLException) {
                UIHelper.showError(this, err);
            }
        });
    }

    private void unlinkWhatsApp() {
        UIHelper.runAsync(getRootPane(), () -> {
            bridgeService.logout();
            savedOnLink = false;
            return null;
        }, ok -> refreshStatus(), err -> UIHelper.showError(this, err));
    }

    @Override
    public void dispose() {
        if (pollTimer != null) {
            pollTimer.stop();
        }
        super.dispose();
    }

    public static void showDialog(Component parent, Runnable onLinkedCallback) {
        Window win = javax.swing.SwingUtilities.getWindowAncestor(parent);
        new WhatsAppLinkDialog(win, onLinkedCallback).setVisible(true);
    }
}
