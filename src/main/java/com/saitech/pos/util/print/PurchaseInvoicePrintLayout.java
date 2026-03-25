package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.util.List;

public final class PurchaseInvoicePrintLayout {
    private PurchaseInvoicePrintLayout() {
    }

    public static Node build(PurchaseInvoice invoice, CompanySettings settings) {
        VBox root = PrintDesignSupport.createDocumentRoot();
        root.getChildren().add(PrintDesignSupport.createHeader(settings, "Purchase Invoice Record", PrintDesignSupport.accentInfo()));

        root.getChildren().add(PrintDesignSupport.createInfoGrid(List.of(
                new PrintDesignSupport.InfoRow("Invoice No", invoice.getInvoiceNo()),
                new PrintDesignSupport.InfoRow("Invoice Date", PrintDesignSupport.formatDate(invoice.getInvoiceDate())),
                new PrintDesignSupport.InfoRow("Vendor", PrintDesignSupport.safe(invoice.getVendorName(), "-")),
                new PrintDesignSupport.InfoRow("Payment Mode", PrintDesignSupport.safe(invoice.getPaymentMode(), "-")),
                new PrintDesignSupport.InfoRow("Payment Status", PrintDesignSupport.safe(invoice.getPaymentStatus(), "-")),
                new PrintDesignSupport.InfoRow("Outstanding", PrintDesignSupport.formatCurrency(invoice.getBalanceAmount())))));

        TableView<PurchaseItem> table = PrintDesignSupport.createTable(300);
        table.getColumns().addAll(
                PrintDesignSupport.textColumn("Item", PurchaseItem::getItemName, 240),
                PrintDesignSupport.textColumn("Batch", PurchaseItem::getBatchNo, 100),
                // Dual Qty: "5 Strips / 50 Pcs" for inward verification
                PrintDesignSupport.textColumn("Qty Received",
                        item -> PrintDesignSupport.formatDualQty(
                                item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio()), 110),
                PrintDesignSupport.amountColumn("Rate", PurchaseItem::getPurchaseRate, 90),
                PrintDesignSupport.amountColumn("Net", PurchaseItem::getNetAmount, 95));
        if (invoice.getItems() != null) {
            table.getItems().addAll(invoice.getItems());
        }
        root.getChildren().add(PrintDesignSupport.createItemsSection("Received Items", table));

        root.getChildren().add(PrintDesignSupport.createTotalsCard(
                List.of(
                        new PrintDesignSupport.TotalLine("Taxable Value", invoice.getTotalAmount()),
                        new PrintDesignSupport.TotalLine("Discount", invoice.getDiscountAmount()),
                        new PrintDesignSupport.TotalLine("GST", invoice.getTaxAmount())),
                "Net Purchase Value",
                invoice.getNetAmount(),
                PrintDesignSupport.accentInfo()));
        return root;
    }
}
