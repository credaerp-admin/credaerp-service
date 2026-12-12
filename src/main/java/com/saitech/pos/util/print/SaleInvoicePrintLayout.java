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
        return TransactionPrintLayout.buildPreview(document(invoice, settings), settings);
    }

    public static List<Node> buildPages(SaleInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(invoice, settings), settings);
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
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        if (com.saitech.pos.util.FeatureFlags.isDoctorEnabled()) {
            info.add(field("Doctor", gstDocument.customer().doctorName()));
        }
        info.add(field("POS", gstDocument.customer().placeOfSupply()));
        info.add(field("Doc Type", gstDocument.metadata().documentType()));
        info.add(field("Payment", gstDocument.metadata().paymentMode()));
        if (!"-".equals(gstDocument.metadata().creditDueDate())) {
            info.add(field("Credit Due", gstDocument.metadata().creditDueDate()));
        }
        if (invoice.getCashReceived() != null && invoice.getCashReceived().compareTo(BigDecimal.ZERO) > 0) {
            info.add(field("Cash Received", "Rs. " + invoice.getCashReceived().setScale(2, java.math.RoundingMode.HALF_UP)));
            info.add(field("Change Due", "Rs. " + invoice.getChangeDue().setScale(2, java.math.RoundingMode.HALF_UP)));
        }
        info.add(field("GSTIN", gstDocument.header().gstin()));
        if (gstDocument.customer().gstin() != null && !gstDocument.customer().gstin().isBlank() && !"-".equals(gstDocument.customer().gstin().trim())) {
            info.add(field("Customer GSTIN", gstDocument.customer().gstin().trim()));
        }
        info.add(field("Cashier", gstDocument.metadata().cashierName()));
        if (invoice.getAppliedPromotionsSummary() != null && !invoice.getAppliedPromotionsSummary().isBlank()) {
            info.add(field("Offers Applied", invoice.getAppliedPromotionsSummary()));
        }

        boolean smartRetail = gstDocument.isSmartRetail();
        String rateLabel = "WHOLESALE".equalsIgnoreCase(gstDocument.salesChannel())
                ? "Wholesale Rate" : "Sale Price";
        List<TransactionPrintDocument.Column> columns = new ArrayList<>();
        columns.add(new TransactionPrintDocument.Column("Sr.", 28, false));
        columns.add(new TransactionPrintDocument.Column(smartRetail ? "Item / Variant" : "Item Name", isPharma ? 180 : 210, false));
        if (smartRetail) {
            columns.add(new TransactionPrintDocument.Column("SKU", 80, false));
            columns.add(new TransactionPrintDocument.Column("Qty", 52, true));
            columns.add(new TransactionPrintDocument.Column(rateLabel, 80, true));
            columns.add(new TransactionPrintDocument.Column("Disc.", 48, true));
        } else {
            columns.add(new TransactionPrintDocument.Column("HSN", 62, false));
            columns.add(new TransactionPrintDocument.Column(isPharma ? "Manuf." : "Brand", 78, false));
            columns.add(new TransactionPrintDocument.Column(isPharma ? "Packing" : "Unit", 82, false));
        }
        if (isPharma) {
            columns.add(new TransactionPrintDocument.Column("Batch", 84, false));
            columns.add(new TransactionPrintDocument.Column("Exp", 52, false));
        }
        if (!smartRetail) {
            columns.add(new TransactionPrintDocument.Column(isPharma ? "MRP" : rateLabel, 86, true));
            columns.add(new TransactionPrintDocument.Column("QTY.", 42, true));
            columns.add(new TransactionPrintDocument.Column("Disc.", 48, true));
            columns.add(new TransactionPrintDocument.Column("D.Price", 70, true));
        }
        columns.add(new TransactionPrintDocument.Column("GST", 48, true));
        columns.add(new TransactionPrintDocument.Column("Amount", 78, true));

        List<List<String>> rows = new ArrayList<>();
        for (GstInvoiceDocument.ItemLine item : gstDocument.items()) {
            List<String> row = new ArrayList<>();
            row.add(String.valueOf(item.serialNo()));
            row.add(item.itemName());
            if (smartRetail) {
                row.add(item.sku());
                row.add(item.quantityText());
                row.add(GstInvoiceSupport.currency(item.mrp()));
                row.add(formatDiscount(item.discountDisplay()));
            } else {
                row.add(item.hsnCode());
                row.add(item.manufacturerName());
                row.add(item.unitText());
            }
            if (isPharma) {
                row.add(item.batchNumber());
                row.add(item.expiryDate());
            }
            if (!smartRetail) {
                row.add(GstInvoiceSupport.currency(item.mrp()));
                row.add(item.quantityText());
                row.add(formatDiscount(item.discountDisplay()));
                row.add(computeDPrice(item));
            }
            row.add(item.cgstRate().add(item.sgstRate()).add(item.igstRate())
                    .stripTrailingZeros().toPlainString() + "%");
            row.add(GstInvoiceSupport.currency(item.finalAmount()));
            rows.add(row);
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        totals.add(total("Total Items", BigDecimal.valueOf(gstDocument.summary().totalItems())));
        totals.add(total(isPharma ? "Total MRP Value" : "Total Sale Value", gstDocument.summary().totalMrpValue()));
        totals.add(total("Total Discount", gstDocument.summary().totalDiscount()));
        if (invoice.getPromoDiscountTotal() != null && invoice.getPromoDiscountTotal().compareTo(BigDecimal.ZERO) > 0) {
            totals.add(total("Total Offer Savings", invoice.getPromoDiscountTotal()));
        }
        totals.add(total("Taxable Amount", gstDocument.summary().taxableAmount()));
        totals.add(total("CGST", gstDocument.summary().cgstTotal()));
        totals.add(total("SGST", gstDocument.summary().sgstTotal()));
        totals.add(total("IGST", gstDocument.summary().igstTotal()));
        totals.add(total("Round Off", gstDocument.summary().roundOff()));

        List<String> notes = new ArrayList<>();
        notes.add(gstDocument.summary().amountInWords());
        if (invoice.getAppliedPromotionsSummary() != null && !invoice.getAppliedPromotionsSummary().isBlank()) {
            notes.add("Promotions Applied: " + invoice.getAppliedPromotionsSummary());
        }
        notes.add("Terms: " + gstDocument.footer().termsAndConditions());
        notes.add("Return Policy: " + gstDocument.footer().returnPolicy());
        notes.add("Powered by " + com.saitech.pos.util.FeatureFlags.getBrandName());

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
                isPharma
                        ? "Rule 46 aligned pharmacy invoice with batch, expiry, place of supply, taxable value, CGST, SGST, IGST, and final amount."
                        : (smartRetail
                        ? "Compact retail POS invoice with item/variant, SKU, quantity, rate, GST, and final amount."
                        : "Retail invoice with item, HSN, quantity, sale/wholesale rate, GST, and final amount."),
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

    private static String formatDiscount(String discount) {
        if (discount == null || discount.isBlank() || "-".equals(discount)) {
            return "0%";
        }
        String trimmed = discount.trim();
        return trimmed.endsWith("%") ? trimmed : trimmed + "%";
    }

    private static String computeDPrice(GstInvoiceDocument.ItemLine item) {
        try {
            BigDecimal mrp = item.mrp();
            String discStr = item.discountDisplay();
            if (discStr == null || discStr.equals("-") || discStr.equals("0") || discStr.equals("0.00")
                    || discStr.equals("0.00%") || discStr.equals("0%")) {
                return GstInvoiceSupport.currency(mrp);
            }
            String clean = discStr.replace("%", "").trim();
            BigDecimal discPct = new BigDecimal(clean);
            BigDecimal dPrice = mrp.multiply(BigDecimal.ONE.subtract(discPct.divide(new BigDecimal("100"), 4, java.math.RoundingMode.HALF_UP)));
            return GstInvoiceSupport.currency(dPrice);
        } catch (Exception e) {
            return GstInvoiceSupport.currency(item.finalAmount());
        }
    }
}
