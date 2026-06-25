package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class SaleInvoicePrintLayout {
    private SaleInvoicePrintLayout() {
    }

    public static Node build(SaleInvoice invoice, CompanySettings settings) {
        return GstInvoiceFxRenderer.buildPreview(gstDocument(invoice, settings), settings);
    }

    public static List<Node> buildPages(SaleInvoice invoice, CompanySettings settings) {
        return GstInvoiceFxRenderer.buildPages(gstDocument(invoice, settings), settings);
    }

    public static String html(SaleInvoice invoice, CompanySettings settings) {
        return GstInvoiceHtmlRenderer.render(gstDocument(invoice, settings), settings);
    }

    public static TransactionPrintDocument document(SaleInvoice invoice, CompanySettings settings) {
        GstInvoiceDocument gstDocument = gstDocument(invoice, settings);
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Invoice No", gstDocument.metadata().invoiceNumber()));
        info.add(field("Issued On", gstDocument.metadata().issuedAt()));
        info.add(field("Customer", gstDocument.customer().name()));
        info.add(field("Mobile", gstDocument.customer().mobile()));
        info.add(field("Doctor", gstDocument.customer().doctorName()));
        info.add(field("POS", gstDocument.customer().placeOfSupply()));
        info.add(field("Doc Type", gstDocument.metadata().documentType()));
        info.add(field("Reverse Charge", gstDocument.metadata().reverseCharge()));
        info.add(field("Reference ID", gstDocument.metadata().referenceId()));
        info.add(field("GSTIN", gstDocument.header().gstin()));
        info.add(field("Cashier", gstDocument.metadata().cashierName()));

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Sr", 42, false),
                new TransactionPrintDocument.Column("Description", 220, false),
                new TransactionPrintDocument.Column("HSN", 78, false),
                new TransactionPrintDocument.Column("Mfg", 100, false),
                new TransactionPrintDocument.Column("Qty", 56, true),
                new TransactionPrintDocument.Column("Pack Size", 80, false),
                new TransactionPrintDocument.Column("Batch", 84, false),
                new TransactionPrintDocument.Column("Expdt", 70, false),
                new TransactionPrintDocument.Column("MRP", 80, true),
                new TransactionPrintDocument.Column("Disc%", 62, true),
                new TransactionPrintDocument.Column("CGST%", 62, true),
                new TransactionPrintDocument.Column("SGST%", 62, true),
                new TransactionPrintDocument.Column("IGST%", 62, true),
                new TransactionPrintDocument.Column("Amount", 84, true));

        List<List<String>> rows = new ArrayList<>();
        for (GstInvoiceDocument.ItemLine item : gstDocument.items()) {
            rows.add(List.of(
                    String.valueOf(item.serialNo()),
                    item.itemName(),
                    item.hsnCode(),
                    item.manufacturerName(),
                    item.quantityText(),
                    item.unitText(),
                    item.batchNumber(),
                    item.expiryDate(),
                    GstInvoiceSupport.currency(item.mrp()),
                    item.discountDisplay(),
                    item.cgstRate().stripTrailingZeros().toPlainString(),
                    item.sgstRate().stripTrailingZeros().toPlainString(),
                    item.igstRate().stripTrailingZeros().toPlainString(),
                    GstInvoiceSupport.currency(item.finalAmount())));
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        totals.add(total("Total Items", BigDecimal.valueOf(gstDocument.summary().totalItems())));
        totals.add(total("Total MRP Value", gstDocument.summary().totalMrpValue()));
        totals.add(total("Total Discount", gstDocument.summary().totalDiscount()));
        totals.add(total("Taxable Amount", gstDocument.summary().taxableAmount()));
        totals.add(total("CGST", gstDocument.summary().cgstTotal()));
        totals.add(total("SGST", gstDocument.summary().sgstTotal()));
        totals.add(total("IGST", gstDocument.summary().igstTotal()));
        totals.add(total("Round Off", gstDocument.summary().roundOff()));

        List<String> notes = new ArrayList<>();
        notes.add(gstDocument.summary().amountInWords());
        notes.add("Terms: " + gstDocument.footer().termsAndConditions());
        notes.add("Return Policy: " + gstDocument.footer().returnPolicy());

        return new TransactionPrintDocument(
                gstDocument.title(),
                PrintDesignSupport.accentSuccess(),
                info,
                "Line Items",
                columns,
                rows,
                totals,
                "Grand Total",
                gstDocument.summary().grandTotal(),
                "GST Structure",
                "Rule 46 aligned pharmacy invoice with batch, expiry, place of supply, taxable value, CGST, SGST, IGST, and final amount.",
                "Billing Notes",
                notes,
                invoice.getSignedQrCode());
    }

    private static GstInvoiceDocument gstDocument(SaleInvoice invoice, CompanySettings settings) {
        return GstInvoiceDocumentFactory.from(invoice, settings);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }

    private static TransactionPrintDocument.TotalLine total(String label, BigDecimal amount) {
        return new TransactionPrintDocument.TotalLine(label, amount);
    }
}
