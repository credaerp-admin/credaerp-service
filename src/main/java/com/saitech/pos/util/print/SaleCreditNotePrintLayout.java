package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class SaleCreditNotePrintLayout {
    private SaleCreditNotePrintLayout() {
    }

    public static Node build(SaleReturn creditNote, String customerName, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(creditNote, customerName, settings), settings);
    }

    public static List<Node> buildPages(SaleReturn creditNote, String customerName, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(creditNote, customerName, settings), settings);
    }

    public static TransactionPrintDocument document(SaleReturn creditNote, String customerName, CompanySettings settings) {
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Credit Note No", creditNote.getReturnNo()));
        info.add(field("Issued On", PrintDesignSupport.formatDate(creditNote.getReturnDate())));
        info.add(field("Reference Invoice", PrintDesignSupport.safe(creditNote.getSalesInvoiceNo(), "-")));
        info.add(field("Customer", PrintDesignSupport.safe(customerName, "Walk-in Customer")));
        info.add(field("Credit Status", PrintDesignSupport.safe(creditNote.getCreditStatus(), "Available")));
        info.add(field("Redeemable", PrintDesignSupport.formatCurrency(creditNote.getRedeemableAmount())));
        String cashier = creditNote.getCreatedByUsername();
        if ((cashier == null || cashier.isBlank()) && com.saitech.pos.util.SessionManager.getCurrentUser() != null) {
            cashier = com.saitech.pos.util.SessionManager.getCurrentUser().getUsername();
        }
        info.add(field("Cashier", PrintDesignSupport.safe(cashier, "System")));

        if (settings != null) {
            String gstin = settings.getEffectiveGstin();
            if (gstin != null && !gstin.isBlank()) {
                info.add(field("GSTIN", gstin));
            }
        }
        
        // Keep credit-note line items aligned with the invoice so documents
        // remain easy to compare during a return or audit.
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        List<TransactionPrintDocument.Column> columns = new ArrayList<>();
        columns.add(new TransactionPrintDocument.Column("Sr.", 28, false));
        columns.add(new TransactionPrintDocument.Column("Item Name", isPharma ? 180 : 230, false));
        columns.add(new TransactionPrintDocument.Column(isPharma ? "Manuf." : "Brand", 78, false));
        columns.add(new TransactionPrintDocument.Column(isPharma ? "Packing" : "Variant", 82, false));
        if (isPharma) {
            columns.add(new TransactionPrintDocument.Column("Batch", 84, false));
            columns.add(new TransactionPrintDocument.Column("Exp", 52, false));
        }
        columns.add(new TransactionPrintDocument.Column("MRP", 68, true));
        columns.add(new TransactionPrintDocument.Column("QTY.", 42, true));
        columns.add(new TransactionPrintDocument.Column("Disc.", 48, true));
        columns.add(new TransactionPrintDocument.Column("D.Price", 70, true));
        columns.add(new TransactionPrintDocument.Column("GST", 48, true));
        columns.add(new TransactionPrintDocument.Column("Amount", 78, true));

        List<List<String>> rows = new ArrayList<>();
        if (creditNote.getItems() != null) {
            int serial = 1;
            for (SaleReturnItem item : creditNote.getItems()) {
                String baseName = PrintDesignSupport.safe(item.getItemName(), "Item");
                String varName = item.getVariantName();
                String displayName = (varName != null && !varName.isBlank() && !baseName.contains(varName))
                        ? baseName + " [" + varName + "]"
                        : baseName;
                List<String> row = new ArrayList<>();
                row.add(String.valueOf(serial++));
                row.add(displayName);
                row.add(PrintDesignSupport.safe(item.getManufacturerName(), "-"));
                row.add(isPharma ? packing(item) : PrintDesignSupport.safe(varName, "-"));
                if (isPharma) {
                    row.add(PrintDesignSupport.safe(item.getBatchNo(), "-"));
                    row.add(item.getExpiryDate() != null ? item.getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "-");
                }
                row.add(PrintDesignSupport.formatCurrency(item.getMrp()));
                row.add(quantityDisplay(item));
                row.add(discountDisplay(item));
                row.add(PrintDesignSupport.formatCurrency(displayPrice(item)));
                row.add(percent(item.getTaxPercent()));
                row.add(PrintDesignSupport.formatCurrency(item.getNetAmount()));
                rows.add(row);
            }
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        totals.add(total("Taxable Value", creditNote.getTotalAmount()));
        if (creditNote.getCgstAmount() != null && creditNote.getCgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(total("CGST", creditNote.getCgstAmount()));
        }
        if (creditNote.getSgstAmount() != null && creditNote.getSgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(total("SGST", creditNote.getSgstAmount()));
        }
        totals.add(total("GST", creditNote.getTaxAmount()));
        if (creditNote.getRoundOff() != null && creditNote.getRoundOff().compareTo(BigDecimal.ZERO) != 0) {
            totals.add(total("Round Off", creditNote.getRoundOff()));
        }

        List<String> notes = new ArrayList<>();
        if (creditNote.getReason() != null && !creditNote.getReason().isBlank()) {
            notes.add("Return reason: " + creditNote.getReason().trim());
        }
        if (settings != null && settings.getTermsConditions() != null && !settings.getTermsConditions().isBlank()) {
            notes.add("Terms: " + settings.getTermsConditions().trim());
        }
        if (settings != null && settings.getEffectiveFooter() != null && !settings.getEffectiveFooter().isBlank()) {
            notes.add(settings.getEffectiveFooter());
        }

        return new TransactionPrintDocument(
                "Credit Note",
                PrintDesignSupport.accentDanger(),
                info,
                "Returned Items",
                columns,
                rows,
                totals,
                "Total Credited",
                creditNote.getNetAmount(),
                "Compliance",
                "GST rule aligned credit note.",
                "Return Notes",
                notes,
                null);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }

    private static TransactionPrintDocument.TotalLine total(String label, BigDecimal amount) {
        return new TransactionPrintDocument.TotalLine(label, amount);
    }

    private static String quantityDetails(SaleReturnItem item) {
        if (item == null) {
            return "0";
        }
        String returned = PrintDesignSupport.formatDualQty(item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
        int totalPieces = item.getTotalPieces();
        if (item.getFreeQuantity() > 0) {
            return "Returned: " + returned + "\nFree: " + item.getFreeQuantity() + "\nTotal: " + totalPieces;
        }
        return returned + "\nTotal: " + totalPieces;
    }

    private static String quantityDisplay(SaleReturnItem item) {
        return item != null ? String.valueOf(item.getTotalPieces()) : "0";
    }

    private static String packing(SaleReturnItem item) {
        if (item.getNetContent() != null && !item.getNetContent().isBlank()) {
            return item.getNetContent();
        }
        return item.getUnitRatio().stripTrailingZeros().toPlainString() + " unit";
    }

    private static String discountDisplay(SaleReturnItem item) {
        BigDecimal discount = item.getDiscountAmount() != null ? item.getDiscountAmount() : BigDecimal.ZERO;
        return discount.stripTrailingZeros().toPlainString();
    }

    private static BigDecimal displayPrice(SaleReturnItem item) {
        BigDecimal discount = item.getDiscountAmount() != null ? item.getDiscountAmount() : BigDecimal.ZERO;
        if (discount.compareTo(BigDecimal.ZERO) == 0 && item.getMrp() != null) {
            return item.getMrp();
        }
        return item.getPrice();
    }

    private static String percent(BigDecimal value) {
        BigDecimal safe = value != null ? value : BigDecimal.ZERO;
        return safe.stripTrailingZeros().toPlainString() + "%";
    }
}
