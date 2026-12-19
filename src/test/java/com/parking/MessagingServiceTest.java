package com.parking;

import com.parking.dao.MessageLogDAO;
import com.parking.dao.SettingsDAO;
import com.parking.database.DatabaseConnection;
import com.parking.database.DatabaseInitializer;
import com.parking.model.ParkingRecord;
import com.parking.model.ParkingTicket;
import com.parking.model.VehicleType;
import com.parking.service.MessagingService;
import com.parking.service.MessagingService.DispatchResult;
import com.parking.service.ParkingManager.ExitBreakdown;
import com.parking.service.QRCodeService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

class MessagingServiceTest {

    private static final String TEST_DB = "parking_management_msg_test";

    @BeforeAll
    static void initDb() throws Exception {
        System.setProperty("parking.db.name", TEST_DB);
        DatabaseConnection.reloadConfig();
        try (Connection serverConn = DatabaseConnection.getServerConnection();
             Statement stmt = serverConn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS `" + TEST_DB + "`");
        }
        DatabaseInitializer.initialize();
    }

    @AfterAll
    static void cleanDb() throws Exception {
        try (Connection serverConn = DatabaseConnection.getServerConnection();
             Statement stmt = serverConn.createStatement()) {
            stmt.execute("DROP DATABASE IF EXISTS `" + TEST_DB + "`");
        }
        System.clearProperty("parking.db.name");
        DatabaseConnection.reloadConfig();
    }

    @Test
    void testGreetingOnlineQrPassAndWhatsAppDispatch() throws Exception {
        QRCodeService qrService = new QRCodeService();
        MessagingService messagingService = new MessagingService();
        MessageLogDAO messageLogDAO = new MessageLogDAO();

        ParkingTicket ticket = new ParkingTicket();
        ticket.setTicketId("TKT-20261219-9999");
        ticket.setVehicleNumber("TN01AB1234");
        ticket.setVehicleType(VehicleType.CAR);
        ticket.setSlotNumber("CAR-01");
        ticket.setEntryTime(LocalDateTime.now());
        ticket.setQrPayload(qrService.buildSafePayload(ticket.getTicketId(), ticket.getVehicleNumber(), ticket.getSlotNumber()));
        ticket.setQrImage(qrService.generateQrImage(ticket.getQrPayload(), 200));

        DispatchResult result = messagingService.dispatchEntryGreetingAndQr(ticket, "Santhosh", "9876543210");

        assertNotNull(result.getLog());
        assertTrue(result.getLog().getLogId() > 0);
        assertEquals("TN01AB1234", result.getLog().getVehicleNumber());
        assertEquals("9876543210", result.getLog().getMobileNumber());
        assertTrue(result.getLog().getGreetingMessage().contains("Hello Santhosh!"));
        assertTrue(result.getLog().getGreetingMessage().contains("TN01AB1234"));
        assertTrue(result.getLog().getQrLink().contains("TN01AB1234"));
        assertTrue(result.getWhatsAppUri().toString().startsWith("https://wa.me/919876543210?text="));
        assertNotNull(result.getPassCardImage());
        assertEquals(560, result.getPassCardImage().getWidth());

        assertFalse(messageLogDAO.listRecent(10).isEmpty());
    }

    @Test
    void testBackgroundWebhookDispatchWithSenderNumber() throws Exception {
        AtomicReference<String> receivedBody = new AtomicReference<>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/send-qr", exchange -> {
            byte[] bytes = exchange.getRequestBody().readAllBytes();
            receivedBody.set(new String(bytes, StandardCharsets.UTF_8));
            byte[] resp = "{\"ok\":true}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, resp.length);
            exchange.getResponseBody().write(resp);
            exchange.close();
        });
        server.start();
        try {
            int port = server.getAddress().getPort();
            SettingsDAO settingsDAO = new SettingsDAO();
            settingsDAO.saveSetting("sms_provider", "CUSTOM_WEBHOOK");
            settingsDAO.saveSetting("sms_sender_number", "9000011111");
            settingsDAO.saveSetting("sms_webhook_url", "http://127.0.0.1:" + port + "/send-qr");

            QRCodeService qrService = new QRCodeService();
            MessagingService messagingService = new MessagingService();
            ParkingTicket ticket = new ParkingTicket();
            ticket.setTicketId("TKT-20261219-8888");
            ticket.setVehicleNumber("KA05EV7777");
            ticket.setVehicleType(VehicleType.ELECTRIC_VEHICLE);
            ticket.setSlotNumber("EV-01");
            ticket.setEntryTime(LocalDateTime.now());
            ticket.setQrPayload(qrService.buildSafePayload(ticket.getTicketId(), ticket.getVehicleNumber(), ticket.getSlotNumber()));
            ticket.setQrImage(qrService.generateQrImage(ticket.getQrPayload(), 180));

            DispatchResult res = messagingService.dispatchEntryGreetingAndQr(ticket, "Meera", "9876501234");
            assertEquals("CUSTOM_WEBHOOK", res.getLog().getDeliveryChannel());
            assertEquals("SENT_HTTP_200", res.getLog().getDeliveryStatus());
            assertNotNull(receivedBody.get());
            assertTrue(receivedBody.get().contains("\"senderNumber\":\"9000011111\""));
            assertTrue(receivedBody.get().contains("\"mobile\":\"9876501234\""));
            assertTrue(receivedBody.get().contains("KA05EV7777"));
        } finally {
            server.stop(0);
        }
    }

    @Test
    void testExitUpiPaymentLinkAndWhatsAppQrCard() throws Exception {
        SettingsDAO settingsDAO = new SettingsDAO();
        settingsDAO.saveSetting("sms_provider", "NONE_DEMO");
        settingsDAO.saveSetting("upi_vpa", "santhosh@okaxis");
        settingsDAO.saveSetting("upi_payee_name", "Smart Parking Hub");

        MessagingService messagingService = new MessagingService();
        ParkingRecord rec = new ParkingRecord();
        rec.setRecordId(101L);
        rec.setTicketId("TKT-20261219-UPI1");
        rec.setVehicleNumber("TN01AB1234");
        rec.setOwnerName("Arun");
        rec.setContactNumber("9876543210");
        rec.setSlotNumber("CAR-02");
        rec.setEntryTime(LocalDateTime.now().minusMinutes(130));

        ExitBreakdown breakdown = new ExitBreakdown(
                130, new BigDecimal("70.00"), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, new BigDecimal("70.00"));
        DispatchResult res = messagingService.dispatchExitUpiPaymentRequest(rec, LocalDateTime.now(), breakdown);

        assertNotNull(res.getLog());
        assertEquals("EXIT-TKT-20261219-UPI1", res.getLog().getTicketId());
        assertTrue(res.getLog().getQrLink().startsWith("upi://pay?pa=santhosh%40okaxis"));
        assertTrue(res.getLog().getQrLink().contains("am=70.00"));
        assertTrue(res.getLog().getQrLink().contains("cu=INR"));
        assertTrue(res.getLog().getGreetingMessage().contains("INR 70.00"));
        assertNotNull(res.getPassCardImage());
        assertEquals(560, res.getPassCardImage().getWidth());
    }
}
