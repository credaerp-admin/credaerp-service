package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class PurchaseReturnPrintLayout {
    private PurchaseReturnPrintLayout() {
    }

    public static Node build(PurchaseReturn adjustment, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(adjustment, settings), settings);
    }

    public static List<Node> buildPages(PurchaseReturn adjustment, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(adjustment, settings), settings);
    }

    public static TransactionPrintDocument document(PurchaseReturn adjustment, CompanySettings settings) {
        String title = adjustment != null && adjustment.isDebitNote() ? "Debit Note" : "Purchase Return";
        String accent = adjustment != null && adjustment.isDebitNote()
                ? PrintDesignSupport.accentDanger()
                : PrintDesignSupport.accentInfo();

        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Document No", adjustment.getReturnNo()));
        info.add(field("Issued On", PrintDesignSupport.formatDate(adjustment.getReturnDate())));
        info.add(field("Vendor", PrintDesignSupport.safe(adjustment.getVendorName(), "-")));
        info.add(field("Ref Invoice", PrintDesignSupport.safe(adjustment.getPurchaseInvoiceNo(), String.valueOf(adjustment.getPurchaseId()))));
        info.add(field("Issue Type", PrintDesignSupport.safe(adjustment.getIssueType(), "-")));
        info.add(field("Claim Status", PrintDesignSupport.safe(adjustment.getClaimStatus(), "-")));
        info.add(field("Inventory Impact", adjustment.isUpdateInventory() ? "Yes" : "No"));
        info.add(field("Ledger Impact", adjustment.getLedgerImpactStatus()));

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Item / Details", 294, false),
                new TransactionPrintDocument.Column("Batch", 104, false),
                new TransactionPrintDocument.Column("Qty / Free", 110, false),
                new TransactionPrintDocument.Column("Rate / Disc", 92, false),
                new TransactionPrintDocument.Column("Tax", 82, true),
                new TransactionPrintDocument.Column("Taxable", 84, true),
                new TransactionPrintDocument.Column("Net", 82, true));

        List<List<String>> rows = new ArrayList<>();
        if (adjustment.getItems() != null) {
            for (PurchaseReturnItem item : adjustment.getItems()) {
                rows.add(List.of(
                        PrintDesignSupport.safe(item.getItemName(), "Item"),
                        PrintDesignSupport.safe(item.getBatchNo(), "-"),
                        quantityDetails(item),
                        "Rate: " + PrintDesignSupport.formatCurrency(item.getRate()) +
                                "\nDisc: " + PrintDesignSupport.formatCurrency(item.getDiscountAmount()),
                        PrintDesignSupport.formatCurrency(item.getTaxAmount()),
                        PrintDesignSupport.formatCurrency(item.getTaxableValue()),
                        PrintDesignSupport.formatCurrency(item.getNetAmount())));
            }
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        totals.add(total("Taxable Value", adjustment.getTotalAmount()));
        totals.add(total("GST", adjustment.getTaxAmount()));
        if (adjustment.getRoundOff() != null && adjustment.getRoundOff().compareTo(BigDecimal.ZERO) != 0) {
            totals.add(total("Round Off", adjustment.getRoundOff()));
        }

        List<String> notes = new ArrayList<>();
        if (adjustment.getReason() != null && !adjustment.getReason().isBlank()) {
            notes.add("Reason: " + adjustment.getReason().trim());
        }
        notes.add("Inventory impact: " + (adjustment.isUpdateInventory() ? "Yes" : "No"));
        if (settings != null && settings.getTermsConditions() != null && !settings.getTermsConditions().isBlank()) {
            notes.add("Terms: " + settings.getTermsConditions().trim());
        }
        if (settings != null && settings.getEffectiveFooter() != null && !settings.getEffectiveFooter().isBlank()) {
            notes.add(settings.getEffectiveFooter());
        }

        return new TransactionPrintDocument(
                title,
                accent,
                info,
                adjustment.isDebitNote() ? "Claimed Items" : "Returned Items",
                columns,
                rows,
                totals,
                adjustment.isDebitNote() ? "Debit Value" : "Return Value",
                adjustment.getNetAmount(),
                adjustment.isDebitNote() ? "Supplier Claim" : "Stock Adjustment",
                adjustment.isDebitNote()
                        ? "This document represents a vendor claim or financial recovery and may not imply physical stock return."
                        : "This document confirms the stock-moving return activity recorded against the supplier invoice.",
                "Operational Notes",
                notes,
                null);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }

    private static TransactionPrintDocument.TotalLine total(String label, BigDecimal amount) {
        return new TransactionPrintDocument.TotalLine(label, amount);
    }

    private static String quantityDetails(PurchaseReturnItem item) {
        String returned = PrintDesignSupport.formatDualQty(item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
        int totalPieces = item.getTotalPieces();
        if (item.getFreeQuantity() > 0) {
            return "Returned: " + returned + "\nFree: " + item.getFreeQuantity() + "\nTotal: " + totalPieces + " pcs";
        }
        return returned + "\nTotal: " + totalPieces + " pcs";
    }
}
