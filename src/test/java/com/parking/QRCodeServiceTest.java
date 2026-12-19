package com.parking;

import com.parking.service.QRCodeService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class QRCodeServiceTest {

    private final QRCodeService qrService = new QRCodeService();

    @Test
    void testGenerateSaveAndDecodeQrWithoutSensitivePii(@TempDir Path tempDir) throws Exception {
        String payload = qrService.buildSafePayload("TKT-20261219-ABCD", "TN01AB1234", "CAR-01");
        assertFalse(payload.contains("9876543210"));
        assertTrue(payload.contains("TKT-20261219-ABCD"));

        BufferedImage img = qrService.generateQrImage(payload, 220);
        assertNotNull(img);
        assertEquals(220, img.getWidth());

        File file = tempDir.resolve("ticket.png").toFile();
        qrService.saveQrImage(payload, file, 220);
        assertTrue(file.exists());

        String decoded = qrService.decodeQrFromFile(file);
        assertEquals(payload, decoded);
        assertEquals("TKT-20261219-ABCD", qrService.extractTicketId(decoded));
    }

    @Test
    void testRejectInvalidQrPayload() {
        assertThrows(IllegalArgumentException.class, () -> qrService.extractTicketId("INVALID-PAYLOAD-XYZ"));
        assertThrows(IllegalArgumentException.class, () -> qrService.extractTicketId(""));
    }
}
