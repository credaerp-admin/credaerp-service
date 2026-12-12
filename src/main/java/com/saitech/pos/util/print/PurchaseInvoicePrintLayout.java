package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class PurchaseInvoicePrintLayout {
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("MM/yy");

    private PurchaseInvoicePrintLayout() {
    }

    public static Node build(PurchaseInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(invoice, settings), settings);
    }

    public static List<Node> buildPages(PurchaseInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(invoice, settings), settings);
    }

    public static TransactionPrintDocument document(PurchaseInvoice invoice, CompanySettings settings) {
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Invoice No", invoice.getInvoiceNo()));
        info.add(field("Invoice Date", PrintDesignSupport.formatDate(invoice.getInvoiceDate())));
        info.add(field("Vendor", PrintDesignSupport.safe(invoice.getVendorName(), "-")));
        info.add(field("Payment Mode", PrintDesignSupport.safe(invoice.getPaymentMode(), "-")));
        info.add(field("Payment Status", PrintDesignSupport.safe(invoice.getPaymentStatus(), "-")));
        info.add(field("Paid Amount", PrintDesignSupport.formatCurrency(invoice.getPaidAmount())));
        info.add(field("Outstanding", PrintDesignSupport.formatCurrency(invoice.getBalanceAmount())));
        info.add(field("Item Count", String.valueOf(invoice.getItemCount())));

        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column(isPharmacy ? "Medicine / Details" : "Item / Variant Details", 292, false),
                new TransactionPrintDocument.Column(isPharmacy ? "Batch / Exp" : "SKU / Batch", 104, false),
                new TransactionPrintDocument.Column("Qty / Free", 110, false),
                new TransactionPrintDocument.Column("Purchase / MRP", 96, false),
                new TransactionPrintDocument.Column("GST / Disc", 92, false),
                new TransactionPrintDocument.Column("Taxable", 84, true),
                new TransactionPrintDocument.Column("Net", 82, true));

        List<List<String>> rows = new ArrayList<>();
        if (invoice.getItems() != null) {
            for (PurchaseItem item : invoice.getItems()) {
                rows.add(List.of(
                        purchaseItemDetails(item, isPharmacy),
                        batchExpiry(item, isPharmacy),
                        quantityDetails(item),
                        "P.Rate: " + PrintDesignSupport.formatCurrency(item.getPurchaseRate()) +
                                "\nMRP: " + PrintDesignSupport.formatCurrency(item.getMrp()),
                        discountGstDetails(item),
                        PrintDesignSupport.formatCurrency(item.getNetAmount().subtract(item.getTaxAmount())),
                        PrintDesignSupport.formatCurrency(item.getNetAmount())));
            }
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        totals.add(total("Gross Amount", invoice.getTotalAmount()));
        totals.add(total("Discount", invoice.getDiscountAmount()));
        totals.add(total("Taxable Value", invoice.getNetAmount().subtract(invoice.getTaxAmount()).subtract(invoice.getRoundOff())));
        totals.add(total("GST", invoice.getTaxAmount()));
        if (invoice.getRoundOff().compareTo(BigDecimal.ZERO) != 0) {
            totals.add(total("Round Off", invoice.getRoundOff()));
        }

        List<String> notes = new ArrayList<>();
        if (invoice.getNotes() != null && !invoice.getNotes().isBlank()) {
            notes.add("Invoice note: " + invoice.getNotes().trim());
        }
        if (settings != null && settings.getTermsConditions() != null && !settings.getTermsConditions().isBlank()) {
            notes.add("Terms: " + settings.getTermsConditions().trim());
        }
        if (settings != null && settings.getEffectiveFooter() != null && !settings.getEffectiveFooter().isBlank()) {
            notes.add(settings.getEffectiveFooter());
        }

        return new TransactionPrintDocument(
                "Purchase Invoice",
                PrintDesignSupport.accentInfo(),
                info,
                "Received Items",
                columns,
                rows,
                totals,
                "Net Purchase Value",
                invoice.getNetAmount(),
                "Operational Note",
                isPharmacy
                        ? "This inward invoice updates procurement, stock batches, and vendor ledger as recorded in the system."
                        : "This inward invoice updates stock, variant inventory, and supplier ledger as recorded in the system.",
                "Procurement Notes",
                notes,
                null);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }

    private static TransactionPrintDocument.TotalLine total(String label, BigDecimal amount) {
        return new TransactionPrintDocument.TotalLine(label, amount);
    }

    private static String purchaseItemDetails(PurchaseItem item, boolean isPharmacy) {
        List<String> lines = new ArrayList<>();
        lines.add(PrintDesignSupport.safe(item.getItemName(), "Item"));
        if (item.getGenericName() != null && !item.getGenericName().isBlank()) {
            lines.add((isPharmacy ? "Generic: " : "Spec: ") + item.getGenericName());
        }
        return String.join("\n", lines);
    }

    private static String batchExpiry(PurchaseItem item, boolean isPharmacy) {
        String batch = PrintDesignSupport.safe(item.getBatchNo(), "-");
        if (!isPharmacy && item.getExpiryDate() == null) {
            return batch;
        }
        String expiry = item.getExpiryDate() != null ? item.getExpiryDate().format(EXPIRY_FORMAT) : "-";
        return "Batch: " + batch + "\nExp: " + expiry;
    }

    private static String quantityDetails(PurchaseItem item) {
        String received = PrintDesignSupport.formatDualQty(item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
        int totalPieces = item.getTotalPieces();
        if (item.getFreeQuantity() > 0) {
            return "Received: " + received + "\nFree: " + item.getFreeQuantity() + "\nTotal: " + totalPieces + " pcs";
        }
        return received + "\nTotal: " + totalPieces + " pcs";
    }

    private static String discountGstDetails(PurchaseItem item) {
        List<String> lines = new ArrayList<>();
        if (item.getDiscountAmount() != null && item.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
            lines.add("Disc: " + PrintDesignSupport.formatCurrency(item.getDiscountAmount()));
        } else {
            lines.add("Disc: -");
        }
        lines.add("GST: " + (item.getTaxPercent() != null
                ? item.getTaxPercent().stripTrailingZeros().toPlainString()
                : "0") + "%");
        return String.join("\n", lines);
    }
}
