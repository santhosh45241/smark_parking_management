package com.parking.util;

import com.lowagie.text.Document;
import com.lowagie.text.DocumentException;
import com.lowagie.text.Element;
import com.lowagie.text.Font;
import com.lowagie.text.FontFactory;
import com.lowagie.text.Image;
import com.lowagie.text.PageSize;
import com.lowagie.text.Paragraph;
import com.lowagie.text.Phrase;
import com.lowagie.text.pdf.PdfPCell;
import com.lowagie.text.pdf.PdfPTable;
import com.lowagie.text.pdf.PdfWriter;
import com.parking.model.ParkingTicket;
import com.parking.model.Payment;
import com.parking.service.ParkingFeeCalculator;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * Generates professional PDF receipts, QR parking tickets, and management reports using OpenPDF.
 */
public final class PDFGenerator {

    private static final DateTimeFormatter DT_FMT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm:ss");
    private static final Color EMERALD = new Color(16, 185, 129);
    private static final Color DARK_GREEN = new Color(6, 78, 59);
    private static final Color LIGHT_BG = new Color(243, 244, 246);

    private PDFGenerator() {
    }

    public static void generateReceiptPdf(Payment payment, File outputFile) throws IOException {
        Document doc = new Document(PageSize.A5, 28, 28, 28, 28);
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            PdfWriter.getInstance(doc, fos);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, DARK_GREEN);
            Font subFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.DARK_GRAY);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.BLACK);
            Font normalFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);

            Paragraph header = new Paragraph("SMART PARKING LOT MANAGEMENT SYSTEM", titleFont);
            header.setAlignment(Element.ALIGN_CENTER);
            doc.add(header);

            Paragraph sub = new Paragraph("Official Parking Payment Receipt (Demonstration Payment)", subFont);
            sub.setAlignment(Element.ALIGN_CENTER);
            sub.setSpacingAfter(14f);
            doc.add(sub);

            PdfPTable table = new PdfPTable(2);
            table.setWidthPercentage(100);
            table.setWidths(new float[]{45f, 55f});

            addRow(table, "Receipt Number", payment.getReceiptNumber(), boldFont, normalFont);
            addRow(table, "Transaction Ref", payment.getTransactionRef(), boldFont, normalFont);
            addRow(table, "Vehicle Number", payment.getVehicleNumber(), boldFont, normalFont);
            addRow(table, "Vehicle Category", payment.getVehicleType() != null ? payment.getVehicleType().getDisplayName() : "-", boldFont, normalFont);
            addRow(table, "Parking Slot", payment.getSlotNumber(), boldFont, normalFont);
            addRow(table, "Entry Time", payment.getEntryTime() != null ? payment.getEntryTime().format(DT_FMT) : "-", boldFont, normalFont);
            addRow(table, "Exit Time", payment.getExitTime() != null ? payment.getExitTime().format(DT_FMT) : "-", boldFont, normalFont);
            addRow(table, "Parking Duration", ParkingFeeCalculator.formatDuration(payment.getParkingDurationMinutes()), boldFont, normalFont);
            addRow(table, "Payment Method", payment.getPaymentMethod().getDisplayName(), boldFont, normalFont);
            addRow(table, "Payment Status", payment.getPaymentStatus().name(), boldFont, normalFont);
            addRow(table, "Transaction Date", payment.getPaymentTime() != null ? payment.getPaymentTime().format(DT_FMT) : "-", boldFont, normalFont);
            addRow(table, "Total Amount Paid", "INR " + payment.getAmount().toPlainString(), boldFont, boldFont);

            doc.add(table);

            Paragraph footer = new Paragraph(
                    "\nThank you for using Smart City Automated Parking.\nNote: Payment processed via demonstration module.",
                    subFont);
            footer.setAlignment(Element.ALIGN_CENTER);
            footer.setSpacingBefore(14f);
            doc.add(footer);
            doc.close();
        } catch (DocumentException e) {
            throw new IOException("Failed to create receipt PDF", e);
        } finally {
            if (doc.isOpen()) {
                doc.close();
            }
        }
    }

    public static void generateTicketPdf(ParkingTicket ticket, File outputFile) throws IOException {
        Document doc = new Document(PageSize.A5, 28, 28, 28, 28);
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            PdfWriter.getInstance(doc, fos);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, DARK_GREEN);
            Font boldFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 10, Color.BLACK);
            Font normalFont = FontFactory.getFont(FontFactory.HELVETICA, 10, Color.BLACK);

            Paragraph title = new Paragraph("SMART PARKING DIGITAL QR TICKET", titleFont);
            title.setAlignment(Element.ALIGN_CENTER);
            title.setSpacingAfter(12f);
            doc.add(title);

            if (ticket.getQrImage() != null) {
                ByteArrayOutputStream baos = new ByteArrayOutputStream();
                ImageIO.write(ticket.getQrImage(), "PNG", baos);
                Image qrImg = Image.getInstance(baos.toByteArray());
                qrImg.scaleToFit(160, 160);
                qrImg.setAlignment(Element.ALIGN_CENTER);
                doc.add(qrImg);
            }

            PdfPTable table = new PdfPTable(2);
            table.setWidthPercentage(100);
            table.setSpacingBefore(12f);
            addRow(table, "Ticket ID", ticket.getTicketId(), boldFont, normalFont);
            addRow(table, "Vehicle Number", ticket.getVehicleNumber(), boldFont, normalFont);
            addRow(table, "Vehicle Category", ticket.getVehicleType().getDisplayName(), boldFont, normalFont);
            addRow(table, "Assigned Slot", ticket.getSlotNumber(), boldFont, normalFont);
            addRow(table, "Entry Time", ticket.getEntryTime().format(DT_FMT), boldFont, normalFont);
            doc.add(table);
            doc.close();
        } catch (DocumentException e) {
            throw new IOException("Failed to create ticket PDF", e);
        } finally {
            if (doc.isOpen()) {
                doc.close();
            }
        }
    }

    public static void generateTableReportPdf(String reportTitle, List<String> headers, List<List<String>> rows,
                                              File outputFile) throws IOException {
        Document doc = new Document(PageSize.A4.rotate(), 24, 24, 28, 28);
        try (FileOutputStream fos = new FileOutputStream(outputFile)) {
            PdfWriter.getInstance(doc, fos);
            doc.open();

            Font titleFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 16, DARK_GREEN);
            Font metaFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.GRAY);
            Font headerFont = FontFactory.getFont(FontFactory.HELVETICA_BOLD, 9, Color.WHITE);
            Font cellFont = FontFactory.getFont(FontFactory.HELVETICA, 9, Color.BLACK);

            Paragraph title = new Paragraph("SMART PARKING LOT MANAGEMENT SYSTEM - " + reportTitle, titleFont);
            title.setSpacingAfter(4f);
            doc.add(title);

            Paragraph meta = new Paragraph("Generated on: " + java.time.LocalDateTime.now().format(DT_FMT), metaFont);
            meta.setSpacingAfter(12f);
            doc.add(meta);

            PdfPTable table = new PdfPTable(headers.size());
            table.setWidthPercentage(100);

            for (String h : headers) {
                PdfPCell cell = new PdfPCell(new Phrase(h, headerFont));
                cell.setBackgroundColor(EMERALD);
                cell.setPadding(6f);
                table.addCell(cell);
            }

            boolean alt = false;
            for (List<String> row : rows) {
                for (String value : row) {
                    PdfPCell cell = new PdfPCell(new Phrase(value == null ? "" : value, cellFont));
                    if (alt) {
                        cell.setBackgroundColor(LIGHT_BG);
                    }
                    cell.setPadding(5f);
                    table.addCell(cell);
                }
                alt = !alt;
            }
            doc.add(table);
            doc.close();
        } catch (DocumentException e) {
            throw new IOException("Failed to create report PDF", e);
        } finally {
            if (doc.isOpen()) {
                doc.close();
            }
        }
    }

    private static void addRow(PdfPTable table, String label, String value, Font labelFont, Font valueFont) {
        PdfPCell c1 = new PdfPCell(new Phrase(label, labelFont));
        c1.setBackgroundColor(LIGHT_BG);
        c1.setPadding(6f);
        PdfPCell c2 = new PdfPCell(new Phrase(value == null ? "" : value, valueFont));
        c2.setPadding(6f);
        table.addCell(c1);
        table.addCell(c2);
    }
}
