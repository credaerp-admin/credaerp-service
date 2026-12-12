package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Quotation;
import com.saitech.pos.model.QuotationItem;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public final class QuotationPrintLayout {
    private static final DateTimeFormatter DATE_FORMAT = DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm");

    private QuotationPrintLayout() {
    }

    public static TransactionPrintDocument document(Quotation quote, CompanySettings settings) {
        String docType = quote.getQuotationType() != null && quote.getQuotationType().equalsIgnoreCase("PROFORMA")
                ? "PROFORMA INVOICE" : "QUOTATION / ESTIMATE";

        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Doc No", quote.getQuotationNo()));
        info.add(field("Date", quote.getQuotationDate() != null ? quote.getQuotationDate().format(DATE_FORMAT) : "-"));
        info.add(field("Valid Until", quote.getValidUntilDate() != null ? quote.getValidUntilDate().toString() : "-"));
        info.add(field("Party", quote.getCustomerName() != null ? quote.getCustomerName() : "Walk-in Customer"));
        info.add(field("Mobile", quote.getCustomerPhone() != null ? quote.getCustomerPhone() : "-"));
        if (quote.getCustomerGstin() != null && !quote.getCustomerGstin().isBlank()) {
            info.add(field("GSTIN", quote.getCustomerGstin()));
        }
        info.add(field("Doc Type", docType));
        info.add(field("Status", quote.getStatus() != null ? quote.getStatus() : "ACTIVE"));

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Sr.", 28, false),
                new TransactionPrintDocument.Column("Item Description", 220, false),
                new TransactionPrintDocument.Column("HSN", 70, false),
                new TransactionPrintDocument.Column("Rate", 70, true),
                new TransactionPrintDocument.Column("Qty", 50, true),
                new TransactionPrintDocument.Column("Disc %", 50, true),
                new TransactionPrintDocument.Column("Tax %", 50, true),
                new TransactionPrintDocument.Column("Total", 80, true));

        List<List<String>> rows = new ArrayList<>();
        int sr = 1;
        if (quote.getItems() != null) {
            for (QuotationItem item : quote.getItems()) {
                rows.add(List.of(
                        String.valueOf(sr++),
                        PrintDesignSupport.safe(item.getItemName(), "Item"),
                        PrintDesignSupport.safe(item.getHsnCode(), "-"),
                        item.getRate() != null ? item.getRate().setScale(2, java.math.RoundingMode.HALF_UP).toString() : "0.00",
                        String.valueOf(item.getQuantity()),
                        item.getDiscountPercent() != null ? item.getDiscountPercent().setScale(1, java.math.RoundingMode.HALF_UP).toString() + "%" : "0%",
                        item.getTaxPercent() != null ? item.getTaxPercent().setScale(1, java.math.RoundingMode.HALF_UP).toString() + "%" : "0%",
                        item.getNetAmount() != null ? item.getNetAmount().setScale(2, java.math.RoundingMode.HALF_UP).toString() : "0.00"
                ));
            }
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        if (quote.getTotalAmount() != null) {
            totals.add(new TransactionPrintDocument.TotalLine("Gross Amount", quote.getTotalAmount()));
        }
        if (quote.getDiscountAmount() != null && quote.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(new TransactionPrintDocument.TotalLine("Discount", quote.getDiscountAmount()));
        }
        if (quote.getTaxableAmount() != null) {
            totals.add(new TransactionPrintDocument.TotalLine("Taxable Amount", quote.getTaxableAmount()));
        }
        if (quote.getCgstAmount() != null && quote.getCgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(new TransactionPrintDocument.TotalLine("CGST", quote.getCgstAmount()));
        }
        if (quote.getSgstAmount() != null && quote.getSgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(new TransactionPrintDocument.TotalLine("SGST", quote.getSgstAmount()));
        }
        if (quote.getIgstAmount() != null && quote.getIgstAmount().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(new TransactionPrintDocument.TotalLine("IGST", quote.getIgstAmount()));
        }

        List<String> notes = new ArrayList<>();
        if (quote.getNotes() != null && !quote.getNotes().isBlank()) {
            notes.add("Notes / Terms: " + quote.getNotes());
        }
        notes.add("This is an official " + docType.toLowerCase() + ". Not a Tax Invoice.");
        notes.add("Goods prices and taxes are subject to final invoice at time of delivery.");

        return new TransactionPrintDocument(
                docType,
                PrintDesignSupport.accentInfo(),
                info,
                "Quoted Items",
                columns,
                rows,
                totals,
                "Net Total",
                quote.getNetAmount() != null ? quote.getNetAmount() : BigDecimal.ZERO,
                "Quotation Terms",
                "Quotation / Proforma does not deduct physical inventory or create accounts receivable debt.",
                "Notes",
                notes,
                null
        );
    }

    public static List<Node> buildPages(Quotation quote, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(quote, settings), settings);
    }

    public static Node build(Quotation quote, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(quote, settings), settings);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }
}
