package com.parking.service;

import com.google.zxing.BarcodeFormat;
import com.google.zxing.BinaryBitmap;
import com.google.zxing.MultiFormatReader;
import com.google.zxing.NotFoundException;
import com.google.zxing.Result;
import com.google.zxing.WriterException;
import com.google.zxing.client.j2se.BufferedImageLuminanceSource;
import com.google.zxing.client.j2se.MatrixToImageWriter;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.common.HybridBinarizer;
import com.google.zxing.qrcode.QRCodeWriter;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;

/**
 * Generates and decodes ZXing QR codes for digital parking tickets.
 * Never embeds sensitive personal data (such as owner names or phone numbers) inside QR payloads.
 */
public class QRCodeService {

    private static final String PAYLOAD_PREFIX = "SPLMS|TKT:";

    public String buildSafePayload(String ticketId, String vehicleNumber, String slotNumber) {
        return PAYLOAD_PREFIX + ticketId + "|VEH:" + vehicleNumber + "|SLOT:" + slotNumber;
    }

    public BufferedImage generateQrImage(String payload, int sizePx) {
        try {
            QRCodeWriter writer = new QRCodeWriter();
            BitMatrix matrix = writer.encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx);
            return MatrixToImageWriter.toBufferedImage(matrix);
        } catch (WriterException e) {
            throw new IllegalStateException("Failed to generate QR code", e);
        }
    }

    public void saveQrImage(String payload, File destination, int sizePx) throws IOException {
        BufferedImage image = generateQrImage(payload, sizePx);
        ImageIO.write(image, "PNG", destination);
    }

    public String decodeQrFromFile(File file) throws IOException {
        if (file == null || !file.exists()) {
            throw new IllegalArgumentException("QR image file does not exist.");
        }
        BufferedImage image = ImageIO.read(file);
        if (image == null) {
            throw new IllegalArgumentException("Selected file is not a valid image.");
        }
        try {
            BinaryBitmap bitmap = new BinaryBitmap(new HybridBinarizer(new BufferedImageLuminanceSource(image)));
            Result result = new MultiFormatReader().decode(bitmap);
            return result.getText();
        } catch (NotFoundException e) {
            throw new IllegalArgumentException("No readable QR code found in the selected image.");
        }
    }

    /**
     * Extracts a ticket ID from either a raw ticket ID ("TKT-..." / "RPL-...") or a structured SPLMS QR payload.
     */
    public String extractTicketId(String rawInput) {
        if (rawInput == null || rawInput.isBlank()) {
            throw new IllegalArgumentException("QR payload or ticket ID cannot be empty.");
        }
        String trimmed = rawInput.trim();
        if (trimmed.startsWith(PAYLOAD_PREFIX)) {
            String[] parts = trimmed.split("\\|");
            for (String part : parts) {
                if (part.startsWith("TKT:")) {
                    String id = part.substring(4).trim();
                    if (!id.isEmpty()) {
                        return id;
                    }
                }
            }
            throw new IllegalArgumentException("Invalid Smart Parking QR code payload.");
        }
        if (trimmed.startsWith("TKT-") || trimmed.startsWith("RPL-")) {
            return trimmed;
        }
        throw new IllegalArgumentException("Unrecognized QR code or ticket identifier: " + trimmed);
    }
}
