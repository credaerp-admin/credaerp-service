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

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Returned Item / Details", 292, false),
                new TransactionPrintDocument.Column("Batch", 104, false),
                new TransactionPrintDocument.Column("Qty / Free", 110, false),
                new TransactionPrintDocument.Column("MRP / Rate", 92, false),
                new TransactionPrintDocument.Column("GST / Disc", 92, false),
                new TransactionPrintDocument.Column("Taxable", 84, true),
                new TransactionPrintDocument.Column("Credit", 82, true));

        List<List<String>> rows = new ArrayList<>();
        if (creditNote.getItems() != null) {
            for (SaleReturnItem item : creditNote.getItems()) {
                rows.add(List.of(
                        PrintDesignSupport.safe(item.getItemName(), "Item"),
                        PrintDesignSupport.safe(item.getBatchNo(), "-"),
                        quantityDetails(item),
                        "MRP: " + PrintDesignSupport.formatCurrency(item.getMrp()) +
                                "\nRate: " + PrintDesignSupport.formatCurrency(item.getPrice()),
                        "GST: " + percent(item.getTaxPercent()) +
                                "\nDisc: " + PrintDesignSupport.formatCurrency(item.getDiscountAmount()),
                        PrintDesignSupport.formatCurrency(item.getTaxableValue()),
                        PrintDesignSupport.formatCurrency(item.getNetAmount())));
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
                "Credit Note / Return Memo",
                PrintDesignSupport.accentDanger(),
                info,
                "Returned Items",
                columns,
                rows,
                totals,
                "Total Credited",
                creditNote.getNetAmount(),
                "Usage Reminder",
                "This credit note is not a cash refund. Present this note at billing. If only part of the balance is used, the system will issue a new carry-forward credit note for the remainder.",
                "Return Notes",
                notes);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }

    private static TransactionPrintDocument.TotalLine total(String label, BigDecimal amount) {
        return new TransactionPrintDocument.TotalLine(label, amount);
    }

    private static String quantityDetails(SaleReturnItem item) {
        String returned = PrintDesignSupport.formatDualQty(item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
        int totalPieces = item.getTotalPieces();
        if (item.getFreeQuantity() > 0) {
            return "Returned: " + returned + "\nFree: " + item.getFreeQuantity() + "\nTotal: " + totalPieces + " pcs";
        }
        return returned + "\nTotal: " + totalPieces + " pcs";
    }

    private static String percent(BigDecimal value) {
        BigDecimal safe = value != null ? value : BigDecimal.ZERO;
        return safe.stripTrailingZeros().toPlainString() + "%";
    }
}
