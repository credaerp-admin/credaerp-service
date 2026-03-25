package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

public final class PurchaseReturnPrintLayout {
    private PurchaseReturnPrintLayout() {
    }

    public static Node build(PurchaseReturn adjustment, CompanySettings settings) {
        String title = adjustment != null && adjustment.isDebitNote() ? "Supplier Debit Note" : "Purchase Return Memo";
        String accent = adjustment != null && adjustment.isDebitNote()
                ? PrintDesignSupport.accentDanger()
                : PrintDesignSupport.accentInfo();

        VBox root = PrintDesignSupport.createDocumentRoot();
        root.getChildren().add(PrintDesignSupport.createHeader(settings, title, accent));

        List<PrintDesignSupport.InfoRow> rows = new ArrayList<>();
        rows.add(new PrintDesignSupport.InfoRow("Document No", adjustment.getReturnNo()));
        rows.add(new PrintDesignSupport.InfoRow("Issued On", PrintDesignSupport.formatDate(adjustment.getReturnDate())));
        rows.add(new PrintDesignSupport.InfoRow("Vendor", PrintDesignSupport.safe(adjustment.getVendorName(), "-")));
        rows.add(new PrintDesignSupport.InfoRow("Ref Invoice", PrintDesignSupport.safe(adjustment.getPurchaseInvoiceNo(), String.valueOf(adjustment.getPurchaseId()))));
        rows.add(new PrintDesignSupport.InfoRow("Issue Type", PrintDesignSupport.safe(adjustment.getIssueType(), "-")));
        rows.add(new PrintDesignSupport.InfoRow("Status", PrintDesignSupport.safe(adjustment.getClaimStatus(), "-")));
        root.getChildren().add(PrintDesignSupport.createInfoGrid(rows));

        TableView<PurchaseReturnItem> table = PrintDesignSupport.createTable(280);
        table.getColumns().addAll(
                PrintDesignSupport.textColumn("Item", PurchaseReturnItem::getItemName, 240),
                PrintDesignSupport.textColumn("Batch", PurchaseReturnItem::getBatchNo, 100),
                // Dual Qty: matches what was sent back to supplier
                PrintDesignSupport.textColumn("Qty Returned",
                        item -> PrintDesignSupport.formatDualQty(
                                item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio()), 110),
                PrintDesignSupport.amountColumn("Rate", PurchaseReturnItem::getRate, 90),
                PrintDesignSupport.amountColumn("Amount", PurchaseReturnItem::getNetAmount, 95));
        if (adjustment.getItems() != null) {
            table.getItems().addAll(adjustment.getItems());
        }
        root.getChildren().add(PrintDesignSupport.createItemsSection(
                adjustment.isDebitNote() ? "Claimed Items" : "Returned Items", table));

        String emphasis = adjustment.isDebitNote() ? "Debit Value" : "Return Value";
        root.getChildren().add(PrintDesignSupport.createTotalsCard(
                List.of(
                        new PrintDesignSupport.TotalLine("Taxable Value", adjustment.getTotalAmount()),
                        new PrintDesignSupport.TotalLine("GST", adjustment.getTaxAmount())),
                emphasis,
                adjustment.getNetAmount(),
                accent));

        VBox left = PrintDesignSupport.createWarningPanel(
                adjustment.isDebitNote() ? "Supplier Claim" : "Stock Adjustment",
                adjustment.isDebitNote()
                        ? "This document represents a vendor claim or financial recovery and may not imply physical stock return."
                        : "This document confirms stock-moving return activity against the supplier invoice.",
                accent);
        VBox right = PrintDesignSupport.createFooterPanel(
                "Operational Notes",
                List.of(
                        adjustment.getReason() != null && !adjustment.getReason().isBlank() ? "Reason: " + adjustment.getReason() : null,
                        "Inventory Impact: " + (adjustment.isUpdateInventory() ? "Yes" : "No"),
                        settings != null ? settings.getEffectiveFooter() : null));
        root.getChildren().add(PrintDesignSupport.createFooterColumns(left, right));
        return root;
    }
}
