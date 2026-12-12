package com.saitech.pos.util.print;

import com.saitech.pos.model.RetailAssistantBill;
import com.saitech.pos.model.RetailAssistantBillLine;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

/** Builds a clearly marked, non-accounting provisional customer document. */
public final class RetailAssistantProvisionalPrintLayout {
    private RetailAssistantProvisionalPrintLayout() {}

    public static TransactionPrintDocument document(RetailAssistantBill bill) {
        if (bill == null) throw new IllegalArgumentException("Bill is required");
        List<TransactionPrintDocument.InfoField> info = List.of(
                new TransactionPrintDocument.InfoField("Document status", "PROVISIONAL - NOT A TAX INVOICE"),
                new TransactionPrintDocument.InfoField("Request ID", String.valueOf(bill.getRequestId())),
                new TransactionPrintDocument.InfoField("Customer", safe(bill.getCustomerName())),
                new TransactionPrintDocument.InfoField("Mobile", safe(bill.getCustomerPhone())),
                new TransactionPrintDocument.InfoField("Captured", bill.getCapturedAt() == null ? "-" : bill.getCapturedAt().toString()));
        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Item / Barcode", 300, false),
                new TransactionPrintDocument.Column("Qty", 55, true),
                new TransactionPrintDocument.Column("MRP", 85, true),
                new TransactionPrintDocument.Column("Sale Price", 95, true),
                new TransactionPrintDocument.Column("Discount", 75, true),
                new TransactionPrintDocument.Column("Amount", 95, true));
        List<List<String>> rows = new ArrayList<>();
        for (RetailAssistantBillLine line : bill.getLines()) {
            BigDecimal gross = money(line.getEnteredSalePrice()).multiply(money(line.getQuantity()));
            BigDecimal discount = gross.multiply(money(line.getDiscountPercent()))
                    .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);
            rows.add(List.of(safe(line.getItemName()) + "\nBarcode: " + safe(line.getBarcode()),
                    money(line.getQuantity()).stripTrailingZeros().toPlainString(),
                    money(line.getMrp()).toPlainString(), money(line.getEnteredSalePrice()).toPlainString(),
                    money(line.getDiscountPercent()).stripTrailingZeros().toPlainString() + "%",
                    gross.subtract(discount).setScale(2, RoundingMode.HALF_UP).toPlainString()));
        }
        return new TransactionPrintDocument("Provisional Sale Estimate", "#B45309", info,
                "Items", columns, rows,
                List.of(new TransactionPrintDocument.TotalLine("Subtotal", money(bill.getSubtotal())),
                        new TransactionPrintDocument.TotalLine("Discount", money(bill.getDiscountAmount()))),
                "Provisional Total", money(bill.getNetAmount()), "IMPORTANT",
                "This document is provisional only. It is not an invoice, tax invoice, receipt, or proof of payment. Final billing is subject to owner approval and current stock/catalog validation.",
                "Notes", bill.getNotes() == null ? List.of() : List.of(bill.getNotes()), null);
    }

    private static String safe(String value) { return value == null || value.isBlank() ? "-" : value.trim(); }
    private static BigDecimal money(BigDecimal value) { return value == null ? BigDecimal.ZERO.setScale(2) : value.setScale(2, RoundingMode.HALF_UP); }
}
