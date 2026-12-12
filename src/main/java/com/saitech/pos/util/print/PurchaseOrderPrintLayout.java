package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import javafx.scene.Node;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/** Compact pharmacy-style purchase order receipt. */
public final class PurchaseOrderPrintLayout {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");

    private PurchaseOrderPrintLayout() {
    }

    public static TransactionPrintDocument document(String orderRef, List<Shortage> items,
                                                     Vendor vendor, String createdBy,
                                                     CompanySettings settings) {
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Invoice No", orderRef));
        info.add(field("Issued On", orderDate(items)));
        info.add(field("Vendor", vendor != null ? vendor.getName() : "Unknown Vendor"));
        info.add(field("Mobile", vendor != null ? vendor.getPhone() : "-"));
        info.add(field("Payment", "Purchase Order"));
        info.add(field("Cashier", createdBy));
        info.add(field("POS", "Procurement"));

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Sr.", 28, false),
                new TransactionPrintDocument.Column("Item Name", 260, false),
                new TransactionPrintDocument.Column("Requested", 90, true),
                new TransactionPrintDocument.Column("Fulfilled", 90, true),
                new TransactionPrintDocument.Column("Balance", 90, true),
                new TransactionPrintDocument.Column("Status", 140, false));

        List<List<String>> rows = new ArrayList<>();
        int serial = 1;
        for (Shortage item : items != null ? items : List.<Shortage>of()) {
            int requested = Math.max(0, item.getRequestedQty());
            int fulfilled = Math.max(0, item.getFulfilledQty());
            rows.add(List.of(
                    String.valueOf(serial++),
                    PrintDesignSupport.safe(item.getItemName(), "Item"),
                    String.valueOf(requested),
                    String.valueOf(fulfilled),
                    String.valueOf(Math.max(0, requested - fulfilled)),
                    PrintDesignSupport.safe(item.getStatus(), "Pending")));
        }

        return new TransactionPrintDocument(
                "PURCHASE ORDER RECEIPT",
                PrintDesignSupport.accentInfo(),
                info,
                "Ordered Items",
                columns,
                rows,
                List.of(new TransactionPrintDocument.TotalLine("Total Items", java.math.BigDecimal.valueOf(rows.size()))),
                "Items Ordered",
                java.math.BigDecimal.valueOf(rows.size()),
                "Procurement Note",
                "This purchase order is raised for stock procurement and is not a vendor tax invoice.",
                "Order Terms",
                List.of(com.saitech.pos.util.FeatureFlags.isPharmacy()
                                ? "Please confirm availability and expected delivery with the pharmacy."
                                : "Please confirm availability and expected delivery with the store.",
                        "Quantities may be adjusted against actual inward receipt."),
                null);
    }

    public static List<Node> buildPages(String orderRef, List<Shortage> items, Vendor vendor,
                                        String createdBy, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(orderRef, items, vendor, createdBy, settings), settings);
    }

    public static Node build(String orderRef, List<Shortage> items, Vendor vendor,
                             String createdBy, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(orderRef, items, vendor, createdBy, settings), settings);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, PrintDesignSupport.safe(value, "-"));
    }

    private static String orderDate(List<Shortage> items) {
        LocalDateTime date = items != null && !items.isEmpty()
                ? (items.get(0).getOrderedAt() != null ? items.get(0).getOrderedAt() : items.get(0).getCreatedAt())
                : null;
        return date != null ? date.format(DATE_FORMAT) : "-";
    }
}
