package com.saitech.pos.util.print;

import com.saitech.pos.util.JavaFxTestBootstrap;
import javafx.scene.Node;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ReportPrintLayoutTest {

    @BeforeAll
    static void setupJavaFx() {
        JavaFxTestBootstrap.initToolkit();
    }

    @Test
    void buildPagesSplitsLargeReportsIntoMultiplePages() {
        List<List<String>> rows = new ArrayList<>();
        for (int i = 1; i <= 27; i++) {
            rows.add(List.of("INV-" + i, "Customer " + i, String.format("%.2f", i * 100.0)));
        }

        ReportPrintDocument document = new ReportPrintDocument(
                "Sales Register",
                "Invoice-wise sales summary for operational review.",
                "Operations workspace",
                "Business analytics",
                "Review before cashier closure and daily reconciliation.",
                "01 Mar 2026 to 22 Mar 2026",
                "Invoices: 27 | Total: Rs. 27,000.00",
                "qa_user",
                LocalDateTime.now(),
                "customer",
                List.of("Invoice No", "Customer", "Net Amount"),
                rows);

        List<Node> pages = ReportPrintLayout.buildPages(document, null);
        assertTrue(pages.size() > 1);
        assertNotNull(ReportPrintLayout.buildPreview(pages));
    }

    @Test
    void buildPagesIncludesStatutoryComplianceInHeader() {
        com.saitech.pos.model.CompanySettings settings = new com.saitech.pos.model.CompanySettings();
        settings.setPharmacyName("Dipti Medical Stores");
        settings.setAddress("Radhaballabhpur, Near Bypass");
        settings.setCity("Panskura");
        settings.setState("West Bengal");
        settings.setPincode("721139");
        settings.setGstin("19ABCDE1234F1Z5");
        settings.setDlNo1("WB/BIO/12345");
        settings.setDlNo2("WB/BIO/67890");
        settings.setFssai("12821013000123");

        ReportPrintDocument document = new ReportPrintDocument(
                "Groupwise Stock Value",
                "Valuation summary",
                "Operations",
                "Statutory review",
                "Note",
                "All Dates",
                "Summary",
                "Admin",
                LocalDateTime.now(),
                "",
                List.of("Col1", "Col2"),
                List.of(List.of("Val1", "Val2")));

        List<Node> pages = ReportPrintLayout.buildPages(document, settings);
        assertEquals(1, pages.size());
        assertNotNull(pages.get(0));

        String regLine = settings.getRegulatoryLine();
        org.junit.jupiter.api.Assertions.assertTrue(regLine.contains("GSTIN: 19ABCDE1234F1Z5"));
        org.junit.jupiter.api.Assertions.assertTrue(regLine.contains("DL No.: WB/BIO/12345, WB/BIO/67890"));
        org.junit.jupiter.api.Assertions.assertTrue(regLine.contains("FSSAI: 12821013000123"));
    }
}
