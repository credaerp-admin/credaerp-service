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
        assertEquals(2, pages.size());
        assertNotNull(ReportPrintLayout.buildPreview(pages));
    }
}
