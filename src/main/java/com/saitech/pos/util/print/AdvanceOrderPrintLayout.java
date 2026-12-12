package com.saitech.pos.util.print;

import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.AdvanceOrderItem;
import com.saitech.pos.model.CompanySettings;
import javafx.scene.Node;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

/**
 * Layout generator for Advance Order receipts.
 * Uses the common TransactionPrintDocument for consistent visual styling.
 */
public final class AdvanceOrderPrintLayout {
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("dd-MM-yyyy");

    private AdvanceOrderPrintLayout() {}

    public static TransactionPrintDocument document(AdvanceOrder order, CompanySettings settings) {
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(new TransactionPrintDocument.InfoField("Order No", order.getOrderNo()));
        info.add(new TransactionPrintDocument.InfoField("Invoice No", order.getOrderNo()));
        info.add(new TransactionPrintDocument.InfoField("Order Date", order.getCreatedAt() != null ? order.getCreatedAt().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")) : "-"));
        info.add(new TransactionPrintDocument.InfoField("Issued On", order.getCreatedAt() != null ? order.getCreatedAt().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")) : "-"));
        info.add(new TransactionPrintDocument.InfoField("Required By", order.getRequiredByDate() != null ? order.getRequiredByDate().format(DATE_FMT) : "Asap"));
        info.add(new TransactionPrintDocument.InfoField("Customer", order.getCustomerName()));
        info.add(new TransactionPrintDocument.InfoField("Mobile", order.getCustomerPhone()));
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        if (isPharma) {
            info.add(new TransactionPrintDocument.InfoField("Doctor", order.getDoctorName() != null ? order.getDoctorName() : "-"));
        }
        info.add(new TransactionPrintDocument.InfoField("Status", order.getStatusDisplay()));
        info.add(new TransactionPrintDocument.InfoField("Payment Mode", order.getPaymentMode()));
        info.add(new TransactionPrintDocument.InfoField("Payment", order.getPaymentMode()));
        info.add(new TransactionPrintDocument.InfoField("Cashier", order.getCreatedByUsername()));
        info.add(new TransactionPrintDocument.InfoField("POS", "-"));

        // Populate GSTIN so the header renders "GSTIN: <number>" in the top-left business block
        if (settings != null) {
            String gstin = settings.getGstin() != null ? settings.getGstin()
                    : settings.getGstNo() != null ? settings.getGstNo() : null;
            if (gstin != null && !gstin.isBlank()) {
                // Strip any pre-existing "GSTIN:" prefix to avoid doubling
                String cleaned = gstin.replaceAll("(?i)^GSTIN\\s*:\\s*", "").trim();
                info.add(new TransactionPrintDocument.InfoField("GSTIN", cleaned));
            }
        }

        List<TransactionPrintDocument.Column> columns = new ArrayList<>();
        columns.add(new TransactionPrintDocument.Column("Sr.", 28, false));
        columns.add(new TransactionPrintDocument.Column("Item Name", isPharma ? 180 : 230, false));
        columns.add(new TransactionPrintDocument.Column(isPharma ? "Manuf." : "Brand", 78, false));
        columns.add(new TransactionPrintDocument.Column(isPharma ? "Packing" : "Variant", 82, false));
        if (isPharma) {
            columns.add(new TransactionPrintDocument.Column("Batch", 84, false));
            columns.add(new TransactionPrintDocument.Column("Exp", 52, false));
        }
        columns.add(new TransactionPrintDocument.Column(isPharma ? "MRP" : "Rate", 68, true));
        columns.add(new TransactionPrintDocument.Column("QTY.", 42, true));
        columns.add(new TransactionPrintDocument.Column("Disc.", 48, true));
        columns.add(new TransactionPrintDocument.Column("D.Price", 70, true));
        columns.add(new TransactionPrintDocument.Column("GST", 48, true));
        columns.add(new TransactionPrintDocument.Column("Amount", 78, true));

        List<List<String>> rows = new ArrayList<>();
        com.saitech.pos.dao.ItemDAO itemDAO = new com.saitech.pos.dao.ItemDAO();
        int serial = 1;
        for (AdvanceOrderItem item : order.getItems()) {
            com.saitech.pos.model.Item dbItem = itemDAO.getItemById(item.getItemId());
            BigDecimal ratio = dbItem != null ? dbItem.getEffectivePackSize() : BigDecimal.ONE;
            BigDecimal rate = item.getUnitMrp() != null ? item.getUnitMrp() : BigDecimal.ZERO;
            BigDecimal lineTotal = isPharma
                    ? com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(rate, 0, item.getQuantity(), ratio)
                    : rate.multiply(BigDecimal.valueOf(item.getQuantity()));
            
            String col3 = isPharma
                    ? (dbItem != null ? safe(dbItem.getManufacturerName()) : "-")
                    : (dbItem != null ? safe(dbItem.getBrandName()) : "-");
            String col4 = isPharma
                    ? (dbItem != null ? safe(dbItem.getPackingDisplay()) : "-")
                    : safe(item.getVariantName());

            List<String> row = new ArrayList<>();
            row.add(String.valueOf(serial++));
            row.add(item.getItemName() + (isPharma && item.getGenericName() != null ? " (" + item.getGenericName() + ")" : ""));
            row.add(col3);
            row.add(col4);
            if (isPharma) {
                row.add("-");
                row.add("-");
            }
            row.add(String.format("%,.2f", rate));
            row.add(String.valueOf(item.getQuantity()));
            row.add("0%");
            row.add(String.format("%,.2f", rate));
            row.add(dbItem != null && dbItem.getTaxPercentage() != null
                    ? dbItem.getTaxPercentage().stripTrailingZeros().toPlainString() + "%" : "0%");
            row.add(String.format("%,.2f", lineTotal));
            rows.add(row);
        }

        List<TransactionPrintDocument.TotalLine> totals = new ArrayList<>();
        BigDecimal estTotal = order.getEstimatedTotalAmount() != null ? order.getEstimatedTotalAmount() : BigDecimal.ZERO;
        BigDecimal paid = order.getAdvanceAmountPaid() != null ? order.getAdvanceAmountPaid() : BigDecimal.ZERO;
        BigDecimal balance = estTotal.subtract(paid);

        totals.add(new TransactionPrintDocument.TotalLine("Estimated Order Total", estTotal));
        totals.add(new TransactionPrintDocument.TotalLine("Advance Amount Paid", paid));

        String balanceLabel = balance.compareTo(BigDecimal.ZERO) >= 0 ? "Balance Due at POS" : "Overpaid / Refundable";

        return new TransactionPrintDocument(
                "ADVANCE ORDER RECEIPT",
                PrintDesignSupport.accentInfo(),
                info,
                isPharma ? "Ordered Medicines" : "Ordered Items",
                columns,
                rows,
                totals,
                balanceLabel,
                balance.abs(),
                "Important Note",
                "Prices shown are estimates based on current stock or market price. Final price may vary slightly at the time of procurement and actual billing.",
                "Order Terms",
                List.of(
                        "1. This is a procurement request, not a tax invoice.",
                        "2. Please bring this slip at the time of pickup.",
                        "3. Advance amount is non-forfeited but will be adjusted against the final bill."
                ),
                null
        );
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }

    public static List<Node> buildPages(AdvanceOrder order, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(order, settings), settings);
    }

    public static Node build(AdvanceOrder order, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(order, settings), settings);
    }
}
