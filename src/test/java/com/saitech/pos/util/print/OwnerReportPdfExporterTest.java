package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.print.OwnerReportPdfExporter.SnapshotData;
import com.saitech.pos.util.print.OwnerReportPdfExporter.TenderRow;
import com.saitech.pos.util.print.OwnerReportPdfExporter.TopItemRow;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class OwnerReportPdfExporterTest {

    @Test
    void testExportExecutiveSnapshotPdf() throws Exception {
        SnapshotData data = new SnapshotData(
                false, // final
                LocalDate.of(2026, 10, 15),
                LocalDateTime.of(2026, 10, 15, 11, 55),
                LocalDateTime.of(2026, 10, 15, 12, 20),
                "admin",
                LocalDateTime.now(),
                2,
                new BigDecimal("509.18"),
                new BigDecimal("24.26"),
                new BigDecimal("12.13"),
                new BigDecimal("12.13"),
                BigDecimal.ZERO,
                0,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("509.18"),
                1,
                new BigDecimal("100.00"),
                1,
                new BigDecimal("49.18"),
                BigDecimal.ZERO,
                true,
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                BigDecimal.ZERO,
                new BigDecimal("100.00"),
                BigDecimal.ZERO,
                "All cash verified",
                List.of(
                        new TenderRow("Card", 1, new BigDecimal("269.02"), 52.8),
                        new TenderRow("UPI", 1, new BigDecimal("140.16"), 27.5),
                        new TenderRow("Cash (Recovery)", 1, new BigDecimal("100.00"), 19.6)
                ),
                List.of(
                        new TopItemRow("JANUVIA 100MG TABLET", new BigDecimal("2"), new BigDecimal("483.36")),
                        new TopItemRow("DOLO 650 TABLET", new BigDecimal("1"), new BigDecimal("25.82"))
                ),
                2,
                1,
                2,
                0,
                2, // poOrdersPlacedCount
                5, // poItemsCount
                120, // poTotalUnits
                2, // poVendorsCount
                4, // newShortagesLoggedCount
                3, // pendingShortagesCount
                1, // fulfilledShortagesCount
                2, // advanceOrdersCount
                1  // advanceOrdersAwaitingProcurement
        );

        CompanySettings settings = new CompanySettings();
        settings.setPharmacyName("Arogya Pharmacy");
        settings.setAddress("123, Health Street, Sector 5, Kolkata - 700001");
        settings.setPhone("+91 98765 43210");
        settings.setGstin("19AAAAA0000A1Z5");

        File tmp = File.createTempFile("test_owner_snapshot_", ".pdf");
        tmp.deleteOnExit();

        OwnerReportPdfExporter.export(data, settings, tmp);

        assertTrue(tmp.exists());
        assertTrue(tmp.length() > 0);

        try (PDDocument doc = PDDocument.load(tmp)) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("SHIFT BUSINESS SNAPSHOT"));
            assertTrue(text.contains("Arogya Pharmacy"));
            assertTrue(text.contains("TOTAL NET SALES"));
            assertTrue(text.contains("509.18"));
            assertTrue(text.contains("TOTAL COLLECTIONS"));
            assertTrue(text.contains("PAYMENT TENDER BREAKDOWN"));
            assertTrue(text.contains("TOP PRODUCTS SOLD THIS SHIFT"));
            assertTrue(text.contains("JANUVIA 100MG TABLET"));
            assertTrue(text.contains("DOLO 650 TABLET"));
            assertTrue(text.contains("CASH DRAWER RECONCILIATION"));
            assertTrue(text.contains("Balanced"));
            assertTrue(text.contains("PROCUREMENT, PO & SHORTAGE ORDERS"));
            assertTrue(text.contains("Shortage Book:"));
            assertTrue(text.contains("POs Placed:"));

            org.apache.pdfbox.rendering.PDFRenderer renderer = new org.apache.pdfbox.rendering.PDFRenderer(doc);
            java.awt.image.BufferedImage bim = renderer.renderImageWithDPI(0, 150);
            File imgOut = new File("/Users/saikatmac/.gemini/antigravity/brain/7bed8866-cfa9-4dc6-96b3-1d58181ba7ad/sample_owner_snapshot.png");
            javax.imageio.ImageIO.write(bim, "png", imgOut);
            assertTrue(imgOut.exists() && imgOut.length() > 0);
        } finally {
            Files.deleteIfExists(tmp.toPath());
        }
    }
}
