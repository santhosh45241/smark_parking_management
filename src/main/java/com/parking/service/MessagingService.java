package com.parking.service;

import com.parking.dao.MessageLogDAO;
import com.parking.dao.NotificationDAO;
import com.parking.dao.SettingsDAO;
import com.parking.database.DatabaseConnection;
import com.parking.model.DomainEnums.NotificationType;
import com.parking.model.MessageLog;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingTicket;
import com.parking.service.ParkingManager.ExitBreakdown;
import com.parking.util.ValidationUtil;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Base64;

/**
 * Generates personalized greeting messages, online QR pass URLs/cards, and dispatches
 * mobile notifications automatically in the background via configured SMS/WhatsApp APIs
 * (Fast2SMS, Twilio SMS/WhatsApp, WhatsApp Cloud API, CallMeBot, Custom Webhook, or Demo log).
 */
public class MessagingService {

    public enum SmsProvider {
        NONE_DEMO("Demo Mode (Log + WhatsApp Link)"),
        LOCAL_WHATSAPP_BRIDGE("Personal WhatsApp (Local QR Bridge)"),
        FAST2SMS("Fast2SMS (Indian SMS API)"),
        TWILIO_SMS("Twilio Programmable SMS"),
        TWILIO_WHATSAPP("Twilio WhatsApp API"),
        WHATSAPP_CLOUD_API("Meta WhatsApp Cloud API"),
        CALLMEBOT_WHATSAPP("CallMeBot WhatsApp API"),
        CUSTOM_WEBHOOK("Custom HTTP JSON Webhook");

        private final String displayName;

        SmsProvider(String displayName) {
            this.displayName = displayName;
        }

        public String getDisplayName() {
            return displayName;
        }

        @Override
        public String toString() {
            return displayName;
        }

        public static SmsProvider fromString(String value) {
            if (value == null || value.isBlank()) {
                return NONE_DEMO;
            }
            for (SmsProvider p : values()) {
                if (p.name().equalsIgnoreCase(value.trim())) {
                    return p;
                }
            }
            return NONE_DEMO;
        }
    }

    public static class DispatchResult {
        private final MessageLog log;
        private final BufferedImage passCardImage;
        private final URI whatsAppUri;

        public DispatchResult(MessageLog log, BufferedImage passCardImage, URI whatsAppUri) {
            this.log = log;
            this.passCardImage = passCardImage;
            this.whatsAppUri = whatsAppUri;
        }

        public MessageLog getLog() { return log; }
        public BufferedImage getPassCardImage() { return passCardImage; }
        public URI getWhatsAppUri() { return whatsAppUri; }
    }

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");

    private final SettingsDAO settingsDAO;
    private final MessageLogDAO messageLogDAO;
    private final NotificationDAO notificationDAO;
    private final QRCodeService qrCodeService;
    private final HttpClient httpClient;

    public MessagingService() {
        this(new SettingsDAO(), new MessageLogDAO(), new NotificationDAO(), new QRCodeService());
    }

    public MessagingService(SettingsDAO settingsDAO, MessageLogDAO messageLogDAO,
                            NotificationDAO notificationDAO, QRCodeService qrCodeService) {
        this.settingsDAO = settingsDAO;
        this.messageLogDAO = messageLogDAO;
        this.notificationDAO = notificationDAO;
        this.qrCodeService = qrCodeService;
        this.httpClient = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build();
    }

    public String buildOnlineQrLink(ParkingTicket ticket) {
        String baseUrl = settingsDAO.getString("qr_portal_base_url", "https://smark-parking-management.vercel.app/ticket").trim();
        String sep = baseUrl.contains("?") ? "&" : "?";
        return baseUrl + sep
                + "ticket=" + urlEncode(ticket.getTicketId())
                + "&vehicle=" + urlEncode(ticket.getVehicleNumber())
                + "&slot=" + urlEncode(ticket.getSlotNumber());
    }

    public String buildGreetingMessage(ParkingTicket ticket, String ownerName, String qrLink) {
        String safeOwner = (ownerName == null || ownerName.isBlank()) ? "Valued Guest" : ownerName.trim();
        return "Hello " + safeOwner + "! Welcome to Smart City Automated Parking.\n"
                + "Your vehicle (" + ticket.getVehicleNumber() + ") is safely checked in.\n"
                + "- Parking Slot: " + ticket.getSlotNumber() + "\n"
                + "- Ticket ID: " + ticket.getTicketId() + "\n"
                + "- Entry Time: " + ticket.getEntryTime().format(DT_FMT) + "\n"
                + "Online QR Ticket: " + qrLink + "\n"
                + "Please present this QR ticket at exit. Have a pleasant stay!";
    }

    /**
     * Normalizes a mobile number to E.164 digits (defaults 10-digit numbers to +91).
     */
    public String toE164Digits(String mobileNumber) {
        String digits = ValidationUtil.normalizeContactNumber(mobileNumber).replaceAll("[^0-9]", "");
        if (digits.length() == 10) {
            digits = "91" + digits;
        }
        if (digits.length() < 10) {
            throw new IllegalArgumentException("Valid mobile number is required.");
        }
        return digits;
    }

    public String toTenDigitLocal(String mobileNumber) {
        String digits = ValidationUtil.normalizeContactNumber(mobileNumber).replaceAll("[^0-9]", "");
        return digits.length() > 10 ? digits.substring(digits.length() - 10) : digits;
    }

    public URI buildWhatsAppUri(String mobileNumber, String message) {
        return URI.create("https://wa.me/" + toE164Digits(mobileNumber) + "?text=" + urlEncode(message));
    }

    public BufferedImage generateOnlineQrPassCard(ParkingTicket ticket, String ownerName) {
        int width = 560;
        int height = 270;
        BufferedImage card = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = card.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, width, height);

        g2.setColor(new Color(6, 78, 59));
        g2.fillRect(0, 0, width, 54);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 16));
        g2.drawString("SMART PARKING DIGITAL PASS", 20, 32);
        g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        g2.setColor(new Color(167, 243, 208));
        g2.drawString("Smart City Automated Parking Receipt & QR", 20, 47);

        String safeOwner = (ownerName == null || ownerName.isBlank()) ? "Guest" : ownerName.trim();
        g2.setColor(new Color(16, 185, 129));
        g2.setFont(new Font("Segoe UI", Font.BOLD, 13));
        g2.drawString("Welcome, " + safeOwner + "!", 20, 82);

        g2.setColor(new Color(71, 85, 105));
        g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        g2.drawString("Thank you for parking with Smart City Parking.", 20, 100);

        g2.setColor(new Color(30, 41, 59));
        g2.setFont(new Font("Segoe UI", Font.BOLD, 18));
        g2.drawString(ticket.getVehicleNumber(), 20, 136);

        g2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        g2.drawString("Slot: " + ticket.getSlotNumber() + "   |   Type: " + ticket.getVehicleType().getDisplayName(), 20, 162);
        g2.drawString("Ticket: " + ticket.getTicketId(), 20, 184);
        g2.drawString("Entry: " + ticket.getEntryTime().format(DT_FMT), 20, 206);

        g2.setColor(new Color(100, 116, 139));
        g2.setFont(new Font("Segoe UI", Font.ITALIC, 11));
        g2.drawString("Scan QR at exit gate for instant automated billing.", 20, 242);

        BufferedImage qr = ticket.getQrImage() != null
                ? ticket.getQrImage()
                : qrCodeService.generateQrImage(ticket.getQrPayload(), 180);
        g2.drawImage(qr, 365, 68, 175, 175, null);
        g2.setColor(new Color(226, 232, 240));
        g2.drawRect(0, 0, width - 1, height - 1);

        g2.dispose();
        return card;
    }

    /**
     * Dispatches greeting & online QR automatically via the configured background provider
     * to the driver's entered mobile number, and logs the result in MySQL.
     */
    public DispatchResult dispatchEntryGreetingAndQr(ParkingTicket ticket, String ownerName, String mobileNumber)
            throws SQLException {
        String normalizedMobile = ValidationUtil.normalizeContactNumber(mobileNumber);
        if (!ValidationUtil.isValidContactNumber(normalizedMobile)) {
            throw new IllegalArgumentException("Valid mobile number is required to send online QR & greeting.");
        }

        String qrLink = buildOnlineQrLink(ticket);
        String greeting = buildGreetingMessage(ticket, ownerName, qrLink);
        URI whatsAppUri = buildWhatsAppUri(normalizedMobile, greeting);
        BufferedImage passCard = generateOnlineQrPassCard(ticket, ownerName);

        SmsProvider provider = SmsProvider.fromString(settingsDAO.getString("sms_provider", "NONE_DEMO"));
        String senderNumber = settingsDAO.getString("sms_sender_number", "").trim();
        String accountId = settingsDAO.getString("sms_account_id", "").trim();
        String webhookUrl = settingsDAO.getString("sms_webhook_url", "").trim();
        String apiToken = DatabaseConnection.getUserProperty("sms.api.token", "").trim();

        String channel = provider == SmsProvider.NONE_DEMO ? "SMS_SIMULATED" : provider.name();
        String status = switch (provider) {
            case NONE_DEMO -> "QUEUED_DEMO_READY";
            case LOCAL_WHATSAPP_BRIDGE -> sendViaLocalWhatsAppBridge(normalizedMobile, ticket, greeting, qrLink, passCard);
            case FAST2SMS -> sendFast2Sms(normalizedMobile, greeting, apiToken);
            case TWILIO_SMS -> sendTwilio(accountId, apiToken, formatPlusE164(senderNumber), "+" + toE164Digits(normalizedMobile), greeting);
            case TWILIO_WHATSAPP -> sendTwilio(accountId, apiToken, "whatsapp:" + formatPlusE164(senderNumber), "whatsapp:+" + toE164Digits(normalizedMobile), greeting);
            case WHATSAPP_CLOUD_API -> sendWhatsAppCloud(senderNumber, apiToken, toE164Digits(normalizedMobile), greeting);
            case CALLMEBOT_WHATSAPP -> sendCallMeBot(toE164Digits(normalizedMobile), greeting, apiToken);
            case CUSTOM_WEBHOOK -> postWebhook(webhookUrl, apiToken, senderNumber, normalizedMobile, ticket, greeting, qrLink);
        };

        MessageLog log = new MessageLog();
        log.setVehicleNumber(ticket.getVehicleNumber());
        log.setMobileNumber(normalizedMobile);
        log.setTicketId(ticket.getTicketId());
        log.setGreetingMessage(greeting);
        log.setQrLink(qrLink);
        log.setDeliveryChannel(channel);
        log.setDeliveryStatus(status);
        messageLogDAO.insert(log);

        boolean failed = status.startsWith("FAILED") || status.startsWith("MISSING_CONFIG");
        notificationDAO.createIfNotDuplicate(
                "Mobile QR & greeting for " + normalizedMobile + " (" + ticket.getVehicleNumber()
                        + ", Slot " + ticket.getSlotNumber() + ") -> " + channel + " [" + status + "]",
                failed ? NotificationType.WARNING : NotificationType.INFO,
                "MSG_" + ticket.getTicketId(),
                5
        );

        return new DispatchResult(log, passCard, whatsAppUri);
    }

    /**
     * Builds an NPCI-standard UPI payment deep link (upi://pay?...).
     */
    public String buildUpiPaymentLink(BigDecimal amount, String vehicleNumber, String ticketId) {
        String upiId = settingsDAO.getString("upi_vpa", "smartparking@upi").trim();
        if (upiId.isEmpty()) {
            upiId = "smartparking@upi";
        }
        String payee = settingsDAO.getString("upi_payee_name", "Smart City Parking").trim();
        if (payee.isEmpty()) {
            payee = "Smart City Parking";
        }
        String amt = amount.setScale(2, RoundingMode.HALF_UP).toPlainString();
        String note = "Parking " + vehicleNumber + " " + ticketId;
        return "upi://pay?pa=" + urlEncode(upiId)
                + "&pn=" + urlEncode(payee)
                + "&am=" + urlEncode(amt)
                + "&cu=INR"
                + "&tn=" + urlEncode(note);
    }

    public String buildExitPaymentMessage(ParkingRecord record, LocalDateTime exitTime,
                                          ExitBreakdown breakdown, String upiLink) {
        String safeOwner = (record.getOwnerName() == null || record.getOwnerName().isBlank())
                ? "Valued Guest" : record.getOwnerName().trim();
        String upiId = settingsDAO.getString("upi_vpa", "smartparking@upi").trim();
        return "Hello " + safeOwner + "! Thank you for visiting Smart City Automated Parking.\n"
                + "Exit Billing Summary for " + record.getVehicleNumber() + ":\n"
                + "- Slot: " + record.getSlotNumber() + "\n"
                + "- Entry: " + record.getEntryTime().format(DT_FMT) + "\n"
                + "- Exit: " + exitTime.format(DT_FMT) + "\n"
                + "- Duration: " + ParkingFeeCalculator.formatDuration(breakdown.getDurationMinutes()) + "\n"
                + "- Total Amount Due: INR " + breakdown.getTotalPayable().toPlainString() + "\n\n"
                + "Pay via UPI (" + upiId + "):\n" + upiLink + "\n"
                + "Or scan the attached UPI QR code. Safe travels!";
    }

    public BufferedImage generateUpiPayCard(ParkingRecord record, ExitBreakdown breakdown, String upiLink) {
        int width = 560;
        int height = 270;
        BufferedImage card = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g2 = card.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);

        g2.setColor(Color.WHITE);
        g2.fillRect(0, 0, width, height);

        g2.setColor(new Color(6, 78, 59));
        g2.fillRect(0, 0, width, 54);
        g2.setColor(Color.WHITE);
        g2.setFont(new Font("Segoe UI", Font.BOLD, 16));
        g2.drawString("SMART PARKING - UPI PAYMENT REQUEST", 20, 32);
        g2.setFont(new Font("Segoe UI", Font.PLAIN, 11));
        g2.setColor(new Color(167, 243, 208));
        g2.drawString("Scan QR or tap UPI link to complete parking payment", 20, 47);

        String upiId = settingsDAO.getString("upi_vpa", "smartparking@upi").trim();
        g2.setColor(new Color(16, 185, 129));
        g2.setFont(new Font("Segoe UI", Font.BOLD, 22));
        g2.drawString("INR " + breakdown.getTotalPayable().toPlainString(), 20, 92);

        g2.setColor(new Color(30, 41, 59));
        g2.setFont(new Font("Segoe UI", Font.BOLD, 15));
        g2.drawString(record.getVehicleNumber() + "  (Slot " + record.getSlotNumber() + ")", 20, 126);

        g2.setFont(new Font("Segoe UI", Font.PLAIN, 12));
        g2.drawString("Duration: " + ParkingFeeCalculator.formatDuration(breakdown.getDurationMinutes()), 20, 152);
        g2.drawString("Ticket: " + record.getTicketId(), 20, 174);
        g2.drawString("UPI ID: " + upiId, 20, 196);

        g2.setColor(new Color(100, 116, 139));
        g2.setFont(new Font("Segoe UI", Font.ITALIC, 11));
        g2.drawString("Supports GPay, PhonePe, Paytm & all BHIM UPI apps.", 20, 238);

        BufferedImage upiQr = qrCodeService.generateQrImage(upiLink, 180);
        g2.drawImage(upiQr, 365, 68, 175, 175, null);
        g2.setColor(new Color(226, 232, 240));
        g2.drawRect(0, 0, width - 1, height - 1);

        g2.dispose();
        return card;
    }

    /**
     * Generates a UPI payment link + QR card and dispatches it via WhatsApp/configured gateway
     * to the vehicle owner's mobile number during exit.
     */
    public DispatchResult dispatchExitUpiPaymentRequest(ParkingRecord record, LocalDateTime exitTime,
                                                        ExitBreakdown breakdown) throws SQLException {
        String normalizedMobile = ValidationUtil.normalizeContactNumber(record.getContactNumber());
        if (!ValidationUtil.isValidContactNumber(normalizedMobile)) {
            throw new IllegalArgumentException("Valid customer mobile number is required to send UPI link.");
        }

        String upiLink = buildUpiPaymentLink(breakdown.getTotalPayable(), record.getVehicleNumber(), record.getTicketId());
        String message = buildExitPaymentMessage(record, exitTime, breakdown, upiLink);
        URI whatsAppUri = buildWhatsAppUri(normalizedMobile, message);
        BufferedImage upiCard = generateUpiPayCard(record, breakdown, upiLink);

        ParkingTicket pseudoTicket = new ParkingTicket();
        pseudoTicket.setTicketId("EXIT-" + record.getTicketId());
        pseudoTicket.setVehicleNumber(record.getVehicleNumber());
        pseudoTicket.setSlotNumber(record.getSlotNumber());

        SmsProvider provider = SmsProvider.fromString(settingsDAO.getString("sms_provider", "NONE_DEMO"));
        String senderNumber = settingsDAO.getString("sms_sender_number", "").trim();
        String accountId = settingsDAO.getString("sms_account_id", "").trim();
        String webhookUrl = settingsDAO.getString("sms_webhook_url", "").trim();
        String apiToken = DatabaseConnection.getUserProperty("sms.api.token", "").trim();

        String channel = provider == SmsProvider.NONE_DEMO ? "SMS_SIMULATED" : provider.name();
        String status = switch (provider) {
            case NONE_DEMO -> "UPI_LINK_DEMO_READY";
            case LOCAL_WHATSAPP_BRIDGE -> sendViaLocalWhatsAppBridge(normalizedMobile, pseudoTicket, message, upiLink, upiCard);
            case FAST2SMS -> sendFast2Sms(normalizedMobile, message, apiToken);
            case TWILIO_SMS -> sendTwilio(accountId, apiToken, formatPlusE164(senderNumber), "+" + toE164Digits(normalizedMobile), message);
            case TWILIO_WHATSAPP -> sendTwilio(accountId, apiToken, "whatsapp:" + formatPlusE164(senderNumber), "whatsapp:+" + toE164Digits(normalizedMobile), message);
            case WHATSAPP_CLOUD_API -> sendWhatsAppCloud(senderNumber, apiToken, toE164Digits(normalizedMobile), message);
            case CALLMEBOT_WHATSAPP -> sendCallMeBot(toE164Digits(normalizedMobile), message, apiToken);
            case CUSTOM_WEBHOOK -> postWebhook(webhookUrl, apiToken, senderNumber, normalizedMobile, pseudoTicket, message, upiLink);
        };

        MessageLog log = new MessageLog();
        log.setVehicleNumber(record.getVehicleNumber());
        log.setMobileNumber(normalizedMobile);
        log.setTicketId("EXIT-" + record.getTicketId());
        log.setGreetingMessage(message);
        log.setQrLink(upiLink);
        log.setDeliveryChannel(channel);
        log.setDeliveryStatus(status);
        messageLogDAO.insert(log);

        notificationDAO.createIfNotDuplicate(
                "Exit UPI payment link (INR " + breakdown.getTotalPayable().toPlainString() + ") for "
                        + record.getVehicleNumber() + " -> " + normalizedMobile + " [" + channel + ": " + status + "]",
                NotificationType.INFO,
                "UPI_EXIT_" + record.getRecordId(),
                1
        );

        return new DispatchResult(log, upiCard, whatsAppUri);
    }

    private String sendViaLocalWhatsAppBridge(String mobile, ParkingTicket ticket, String greeting,
                                              String qrLink, BufferedImage passCard) {
        try {
            ByteArrayOutputStream baos = new ByteArrayOutputStream();
            ImageIO.write(passCard, "PNG", baos);
            String imgBase64 = Base64.getEncoder().encodeToString(baos.toByteArray());

            String json = String.format(
                    "{\"mobile\":\"%s\",\"vehicleNumber\":\"%s\",\"ticketId\":\"%s\",\"slot\":\"%s\",\"qrLink\":\"%s\",\"message\":\"%s\",\"qrImageBase64\":\"%s\"}",
                    escapeJson(mobile),
                    escapeJson(ticket.getVehicleNumber()),
                    escapeJson(ticket.getTicketId()),
                    escapeJson(ticket.getSlotNumber()),
                    escapeJson(qrLink),
                    escapeJson(greeting),
                    escapeJson(imgBase64)
            );
            HttpRequest req = HttpRequest.newBuilder(URI.create(WhatsAppBridgeService.getBridgeBaseUrl() + "/send"))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                return "SENT_WHATSAPP_LIVE";
            }
            if (resp.statusCode() == 503) {
                return "BRIDGE_NOT_LINKED";
            }
            return "FAILED_HTTP_" + resp.statusCode();
        } catch (Exception ex) {
            return "BRIDGE_OFFLINE";
        }
    }

    private String sendFast2Sms(String mobile, String message, String apiKey) {
        if (apiKey.isBlank()) {
            return "MISSING_CONFIG_API_KEY";
        }
        try {
            String json = String.format(
                    "{\"route\":\"q\",\"message\":\"%s\",\"language\":\"english\",\"flash\":0,\"numbers\":\"%s\"}",
                    escapeJson(message), escapeJson(toTenDigitLocal(mobile)));
            HttpRequest req = HttpRequest.newBuilder(URI.create("https://www.fast2sms.com/dev/bulkV2"))
                    .timeout(Duration.ofSeconds(10))
                    .header("authorization", apiKey)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300
                    ? "SENT_HTTP_" + resp.statusCode()
                    : "FAILED_HTTP_" + resp.statusCode();
        } catch (Exception ex) {
            return "FAILED_" + ex.getClass().getSimpleName();
        }
    }

    private String sendTwilio(String accountSid, String authToken, String from, String to, String body) {
        if (accountSid.isBlank() || authToken.isBlank() || from.isBlank()) {
            return "MISSING_CONFIG_TWILIO";
        }
        try {
            String url = "https://api.twilio.com/2010-04-01/Accounts/" + urlEncode(accountSid) + "/Messages.json";
            String form = "To=" + urlEncode(to) + "&From=" + urlEncode(from) + "&Body=" + urlEncode(body);
            String basicAuth = Base64.getEncoder().encodeToString((accountSid + ":" + authToken).getBytes(StandardCharsets.UTF_8));
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Basic " + basicAuth)
                    .header("Content-Type", "application/x-www-form-urlencoded")
                    .POST(HttpRequest.BodyPublishers.ofString(form))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300
                    ? "SENT_HTTP_" + resp.statusCode()
                    : "FAILED_HTTP_" + resp.statusCode();
        } catch (Exception ex) {
            return "FAILED_" + ex.getClass().getSimpleName();
        }
    }

    private String sendWhatsAppCloud(String phoneNumberId, String bearerToken, String toDigits, String body) {
        if (phoneNumberId.isBlank() || bearerToken.isBlank()) {
            return "MISSING_CONFIG_META_CLOUD";
        }
        try {
            String url = "https://graph.facebook.com/v20.0/" + urlEncode(phoneNumberId) + "/messages";
            String json = String.format(
                    "{\"messaging_product\":\"whatsapp\",\"to\":\"%s\",\"type\":\"text\",\"text\":{\"body\":\"%s\"}}",
                    escapeJson(toDigits), escapeJson(body));
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .header("Authorization", "Bearer " + bearerToken)
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300
                    ? "SENT_HTTP_" + resp.statusCode()
                    : "FAILED_HTTP_" + resp.statusCode();
        } catch (Exception ex) {
            return "FAILED_" + ex.getClass().getSimpleName();
        }
    }

    private String sendCallMeBot(String toDigits, String message, String apiKey) {
        if (apiKey.isBlank()) {
            return "MISSING_CONFIG_CALLMEBOT";
        }
        try {
            String url = "https://api.callmebot.com/whatsapp.php?phone=" + urlEncode(toDigits)
                    + "&text=" + urlEncode(message) + "&apikey=" + urlEncode(apiKey);
            HttpRequest req = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300
                    ? "SENT_HTTP_" + resp.statusCode()
                    : "FAILED_HTTP_" + resp.statusCode();
        } catch (Exception ex) {
            return "FAILED_" + ex.getClass().getSimpleName();
        }
    }

    private String postWebhook(String webhookUrl, String apiToken, String senderNumber, String mobile,
                               ParkingTicket ticket, String greeting, String qrLink) {
        if (webhookUrl.isBlank()) {
            return "MISSING_CONFIG_WEBHOOK_URL";
        }
        try {
            String json = String.format(
                    "{\"senderNumber\":\"%s\",\"mobile\":\"%s\",\"vehicleNumber\":\"%s\",\"ticketId\":\"%s\",\"slot\":\"%s\",\"qrLink\":\"%s\",\"message\":\"%s\"}",
                    escapeJson(senderNumber),
                    escapeJson(mobile),
                    escapeJson(ticket.getVehicleNumber()),
                    escapeJson(ticket.getTicketId()),
                    escapeJson(ticket.getSlotNumber()),
                    escapeJson(qrLink),
                    escapeJson(greeting)
            );
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(webhookUrl))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json));
            if (!apiToken.isBlank()) {
                builder.header("Authorization", "Bearer " + apiToken);
            }
            HttpResponse<String> resp = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            return resp.statusCode() >= 200 && resp.statusCode() < 300
                    ? "SENT_HTTP_" + resp.statusCode()
                    : "FAILED_HTTP_" + resp.statusCode();
        } catch (Exception ex) {
            return "FAILED_" + ex.getClass().getSimpleName();
        }
    }

    private String formatPlusE164(String number) {
        String clean = number == null ? "" : number.trim().replaceAll("[^0-9+]", "");
        if (clean.isEmpty()) {
            return "";
        }
        if (clean.startsWith("+")) {
            return clean;
        }
        if (clean.length() == 10) {
            return "+91" + clean;
        }
        return "+" + clean;
    }

    private static String urlEncode(String val) {
        return URLEncoder.encode(val == null ? "" : val, StandardCharsets.UTF_8);
    }

    private static String escapeJson(String s) {
        return s == null ? "" : s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n");
    }
}
