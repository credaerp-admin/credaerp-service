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
        info.add(new TransactionPrintDocument.InfoField("Order Date", order.getCreatedAt() != null ? order.getCreatedAt().format(DateTimeFormatter.ofPattern("dd-MMM-yyyy HH:mm")) : "-"));
        info.add(new TransactionPrintDocument.InfoField("Required By", order.getRequiredByDate() != null ? order.getRequiredByDate().format(DATE_FMT) : "Asap"));
        info.add(new TransactionPrintDocument.InfoField("Customer", order.getCustomerName()));
        info.add(new TransactionPrintDocument.InfoField("Mobile", order.getCustomerPhone()));
        info.add(new TransactionPrintDocument.InfoField("Doctor", order.getDoctorName() != null ? order.getDoctorName() : "-"));
        info.add(new TransactionPrintDocument.InfoField("Status", order.getStatusDisplay()));
        info.add(new TransactionPrintDocument.InfoField("Payment Mode", order.getPaymentMode()));

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Medicine Description", 450, false),
                new TransactionPrintDocument.Column("Qty", 80, true),
                new TransactionPrintDocument.Column("Approx Rate", 100, true),
                new TransactionPrintDocument.Column("Total", 130, true)
        );

        List<List<String>> rows = new ArrayList<>();
        com.saitech.pos.dao.ItemDAO itemDAO = new com.saitech.pos.dao.ItemDAO();
        for (AdvanceOrderItem item : order.getItems()) {
            com.saitech.pos.model.Item dbItem = itemDAO.getItemById(item.getItemId());
            BigDecimal ratio = dbItem != null ? dbItem.getEffectivePackSize() : BigDecimal.ONE;
            BigDecimal rate = item.getUnitMrp() != null ? item.getUnitMrp() : BigDecimal.ZERO;
            BigDecimal lineTotal = com.saitech.pos.util.PharmacyQuantityUtil.calculateTotalValue(rate, 0, item.getQuantity(), ratio);
            
            rows.add(List.of(
                    item.getItemName() + (item.getGenericName() != null ? " (" + item.getGenericName() + ")" : ""),
                    String.valueOf(item.getQuantity()),
                    String.format("%,.2f", rate),
                    String.format("%,.2f", lineTotal)
            ));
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
                "Ordered Medicines",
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
                        "3. Advance amount is non-forfeited but will be adjusted against the final bill.",
                        "4. Order status can be tracked via phone: " + (settings != null ? settings.getPhone() : "-")
                ),
                null
        );
    }

    public static List<Node> buildPages(AdvanceOrder order, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(order, settings), settings);
    }

    public static Node build(AdvanceOrder order, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(order, settings), settings);
    }
}
