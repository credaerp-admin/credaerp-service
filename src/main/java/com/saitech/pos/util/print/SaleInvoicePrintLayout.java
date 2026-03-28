package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class SaleInvoicePrintLayout {
    private static final DateTimeFormatter EXPIRY_FORMAT = DateTimeFormatter.ofPattern("MM/yy");

    private SaleInvoicePrintLayout() {
    }

    public static Node build(SaleInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(invoice, settings), settings);
    }

    public static List<Node> buildPages(SaleInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(invoice, settings), settings);
    }

    public static TransactionPrintDocument document(SaleInvoice invoice, CompanySettings settings) {
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Invoice No", invoice.getInvoiceNo()));
        info.add(field("Issued On", PrintDesignSupport.formatDate(invoice.getInvoiceDate())));
        info.add(field("Customer", PrintDesignSupport.safe(invoice.getCustomerName(), "Walk-in Customer")));
        info.add(field("Mobile", PrintDesignSupport.safe(invoice.getCustomerPhone(), "-")));
        info.add(field("Doctor", PrintDesignSupport.safe(invoice.getDoctorName(), "Self / OTC")));
        info.add(field("Payment", invoice.getPaymentSummary()));
        info.add(field("Status", PrintDesignSupport.safe(invoice.getPaymentStatus(), "Paid")));
        info.add(field("Paid Amount", PrintDesignSupport.formatCurrency(invoice.getPaidAmount())));
        info.add(field("Balance Due", PrintDesignSupport.formatCurrency(invoice.getBalanceAmount())));
        info.add(field("Billed By", PrintDesignSupport.userDisplay(invoice.getCreatedByUsername())));
        if (invoice.getLoyaltyAmountRedeemed() != null && invoice.getLoyaltyAmountRedeemed().compareTo(BigDecimal.ZERO) > 0) {
            info.add(field("Loyalty Redeemed", PrintDesignSupport.formatCurrency(invoice.getLoyaltyAmountRedeemed())));
        }
        if (invoice.getTransactionId() != null && !invoice.getTransactionId().isBlank()) {
            info.add(field("Txn Ref", invoice.getTransactionId()));
            info.add(field("Terminal", PrintDesignSupport.safe(invoice.getTerminalId(), "-")));
        }

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Medicine / Details", 300, false),
                new TransactionPrintDocument.Column("Batch / Exp", 104, false),
                new TransactionPrintDocument.Column("Qty / Free", 112, false),
                new TransactionPrintDocument.Column("MRP / Rate", 92, false),
                new TransactionPrintDocument.Column("GST / Disc", 92, false),
                new TransactionPrintDocument.Column("Taxable", 84, true),
                new TransactionPrintDocument.Column("Net", 82, true));

        List<List<String>> rows = new ArrayList<>();
        if (invoice.getItems() != null) {
            for (SaleItem item : invoice.getItems()) {
                rows.add(List.of(
                        medicineDetails(item),
                        batchExpiry(item),
                        quantityDetails(item),
                        pricingDetails(item),
                        taxDiscountDetails(item),
                        PrintDesignSupport.formatCurrency(item.getTaxableValue()),
                        PrintDesignSupport.formatCurrency(item.getNetAmount())));
            }
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        totals.add(total("Gross Amount", invoice.getTotalAmount()));
        totals.add(total("Discount", invoice.getDiscountAmount()));
        totals.add(total("Taxable Value", invoice.getTaxableAmount()));
        if (invoice.getCgstAmount() != null && invoice.getCgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(total("CGST", invoice.getCgstAmount()));
        }
        if (invoice.getSgstAmount() != null && invoice.getSgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(total("SGST", invoice.getSgstAmount()));
        }
        totals.add(total("GST", invoice.getTaxAmount()));
        if (invoice.getRoundOff().compareTo(BigDecimal.ZERO) != 0) {
            totals.add(total("Round Off", invoice.getRoundOff()));
        }

        List<String> notes = new ArrayList<>();
        if (invoice.getAppliedCreditAmount() != null && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
            notes.add("Credit note applied: " + PrintDesignSupport.safe(invoice.getAppliedCreditNoteNo(), "-")
                    + " (" + PrintDesignSupport.formatCurrency(invoice.getAppliedCreditAmount()) + ")");
        }
        if (invoice.getReissuedCreditAmount() != null && invoice.getReissuedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
            notes.add("Carry-forward credit issued: " + PrintDesignSupport.safe(invoice.getReissuedCreditNoteNo(), "-")
                    + " (" + PrintDesignSupport.formatCurrency(invoice.getReissuedCreditAmount()) + ")");
        }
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
                "Tax Invoice / Cash Memo",
                PrintDesignSupport.accentSuccess(),
                info,
                "Line Items",
                columns,
                rows,
                totals,
                "Net Payable",
                invoice.getNetAmount(),
                "Regulatory Note",
                "Schedule H medicines require valid prescription handling. Medicines once sold are subject to the store return policy recorded in the system.",
                "Billing Notes",
                notes);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }

    private static TransactionPrintDocument.TotalLine total(String label, BigDecimal amount) {
        return new TransactionPrintDocument.TotalLine(label, amount);
    }

    private static String medicineDetails(SaleItem item) {
        List<String> lines = new ArrayList<>();
        lines.add(PrintDesignSupport.safe(item.getItemName(), "Item"));
        if (item.getGenericName() != null && !item.getGenericName().isBlank()) {
            lines.add("Generic: " + item.getGenericName());
        }
        if (item.getHsnCode() != null && !item.getHsnCode().isBlank()) {
            lines.add("HSN: " + item.getHsnCode());
        }
        if (item.getDrugScheduleName() != null && !item.getDrugScheduleName().isBlank()) {
            lines.add("Schedule: " + item.getDrugScheduleName());
        }
        if (item.isPrescriptionRequired()) {
            lines.add("Rx: Prescription Required");
        }
        return String.join("\n", lines);
    }

    private static String batchExpiry(SaleItem item) {
        String expiry = item.getExpiryDate() != null ? item.getExpiryDate().format(EXPIRY_FORMAT) : "-";
        return "Batch: " + PrintDesignSupport.safe(item.getBatchNo(), "-") + "\nExp: " + expiry;
    }

    private static String quantityDetails(SaleItem item) {
        String sold = PrintDesignSupport.formatDualQty(item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio());
        int totalPieces = item.getTotalPieces();
        if (item.getFreeQuantity() > 0) {
            return "Sold: " + sold + "\nFree: " + item.getFreeQuantity() + "\nTotal: " + totalPieces + " pcs";
        }
        return sold + "\nTotal: " + totalPieces + " pcs";
    }

    private static String pricingDetails(SaleItem item) {
        return "MRP: " + PrintDesignSupport.formatCurrency(item.getMrp()) +
                "\nRate: " + PrintDesignSupport.formatCurrency(item.getItemPrice());
    }

    private static String taxDiscountDetails(SaleItem item) {
        List<String> lines = new ArrayList<>();
        lines.add("GST: " + percent(item.getTaxPercent()));
        if (item.getDiscountAmount() != null && item.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
            String discount = "Disc: " + PrintDesignSupport.formatCurrency(item.getDiscountAmount());
            if (item.getDiscountPercent() != null && item.getDiscountPercent().compareTo(BigDecimal.ZERO) > 0) {
                discount += " (" + item.getDiscountPercent().stripTrailingZeros().toPlainString() + "%)";
            }
            lines.add(discount);
        } else {
            lines.add("Disc: -");
        }
        return String.join("\n", lines);
    }

    private static String percent(BigDecimal value) {
        BigDecimal safe = value != null ? value : BigDecimal.ZERO;
        return safe.stripTrailingZeros().toPlainString() + "%";
    }
}
