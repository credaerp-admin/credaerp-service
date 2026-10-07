package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportPdfExporterTest {

    @Test
    void exportCreatesSearchablePdfWithReportText() throws Exception {
        ReportPrintDocument document = new ReportPrintDocument(
                "Procurement Register",
                "Vendor-wise procurement review for the selected period.",
                "Procurement workspace",
                "Compliance review",
                "Verify figures before statutory filing or audit sharing.",
                "01 Mar 2026 to 31 Mar 2026",
                "Invoices: 2 | Net: Rs. 12,540.00",
                "qa_user",
                LocalDateTime.of(2026, 3, 27, 11, 30),
                "vendor=Acme",
                List.of("Invoice No", "Vendor", "Item Count", "Taxable", "Tax", "Net Amount"),
                List.of(
                        List.of("PUR-1001", "ACME PHARMA DISTRIBUTORS", "12", "10000.00", "1250.00", "11250.00"),
                        List.of("PUR-1002", "BETA HEALTH SUPPLIES", "3", "1200.00", "90.00", "1290.00")
                ));

        CompanySettings settings = new CompanySettings();
        settings.setPharmacyName("CredaERP Pharmacy");
        settings.setAddress("12 Health Street, Kolkata");
        settings.setPhone("9876543210");
        settings.setEmail("care@arogyapos.in");
        settings.setFooterMessage("Stay healthy.");

        Path output = Files.createTempFile("report-export-", ".pdf");
        try {
            ReportPdfExporter.export(document, settings, output.toFile());

            assertTrue(Files.size(output) > 0, "PDF should be created");

            try (PDDocument pdf = PDDocument.load(output.toFile())) {
                String text = new PDFTextStripper().getText(pdf);
                assertTrue(text.contains("Procurement Register"));
                assertTrue(text.contains("Invoice No"));
                assertTrue(text.contains("PUR-1001"));
                assertTrue(text.contains("ACME PHARMA DISTRIBUTORS"));
                assertTrue(text.contains("Invoices: 2 | Net: Rs. 12,540.00"));
            }
        } finally {
            Files.deleteIfExists(output);
        }
    }
}
