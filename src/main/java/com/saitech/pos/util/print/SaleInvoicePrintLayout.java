package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

public final class SaleInvoicePrintLayout {
    private SaleInvoicePrintLayout() {
    }

    public static Node build(SaleInvoice invoice, CompanySettings settings) {
        VBox root = PrintDesignSupport.createDocumentRoot();
        root.getChildren().add(PrintDesignSupport.createHeader(settings, "Tax Invoice / Cash Memo", PrintDesignSupport.accentSuccess()));

        List<PrintDesignSupport.InfoRow> rows = new ArrayList<>();
        rows.add(new PrintDesignSupport.InfoRow("Invoice No", invoice.getInvoiceNo()));
        rows.add(new PrintDesignSupport.InfoRow("Issued On", PrintDesignSupport.formatDate(invoice.getInvoiceDate())));
        rows.add(new PrintDesignSupport.InfoRow("Customer", PrintDesignSupport.safe(invoice.getCustomerName(), "Walk-in Customer")));
        rows.add(new PrintDesignSupport.InfoRow("Doctor", PrintDesignSupport.safe(invoice.getDoctorName(), "Self / OTC")));
        rows.add(new PrintDesignSupport.InfoRow("Payment", invoice.getPaymentSummary()));
        rows.add(new PrintDesignSupport.InfoRow("Status", PrintDesignSupport.safe(invoice.getPaymentStatus(), "Paid")));
        rows.add(new PrintDesignSupport.InfoRow("Paid Amount", PrintDesignSupport.formatCurrency(invoice.getPaidAmount())));
        rows.add(new PrintDesignSupport.InfoRow("Balance Due", PrintDesignSupport.formatCurrency(invoice.getBalanceAmount())));
        if (invoice.getTransactionId() != null && !invoice.getTransactionId().isBlank()) {
            rows.add(new PrintDesignSupport.InfoRow("Txn Ref", invoice.getTransactionId()));
            rows.add(new PrintDesignSupport.InfoRow("Terminal", PrintDesignSupport.safe(invoice.getTerminalId(), "-")));
        }
        root.getChildren().add(PrintDesignSupport.createInfoGrid(rows));

        TableView<SaleItem> table = PrintDesignSupport.createTable(380);
        table.getColumns().addAll(
                PrintDesignSupport.textColumn("Medicine / HSN",
                        item -> PrintDesignSupport.safe(item.getItemName(), "Item") + "\nHSN: " + PrintDesignSupport.safe(item.getHsnCode(), "-"), 230),
                PrintDesignSupport.textColumn("Batch / Exp",
                        item -> PrintDesignSupport.safe(item.getBatchNo(), "-") + "\nExp: " +
                                (item.getExpiryDate() != null ? item.getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "-"), 120),
                // Industry-standard Dual Qty: "4 Strips / 40 Pcs" (as per MedPlus/Apollo)
                PrintDesignSupport.textColumn("Qty (Strips/Pcs)",
                        item -> PrintDesignSupport.formatDualQty(
                                item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio()), 110),
                PrintDesignSupport.amountColumn("MRP", SaleItem::getMrp, 80),
                PrintDesignSupport.amountColumn("Taxable", SaleItem::getTaxableValue, 90),
                PrintDesignSupport.amountColumn("Net", SaleItem::getNetAmount, 90));
        if (invoice.getItems() != null) {
            table.getItems().addAll(invoice.getItems());
        }
        root.getChildren().add(PrintDesignSupport.createItemsSection("Line Items", table));

        List<PrintDesignSupport.TotalLine> totals = List.of(
                new PrintDesignSupport.TotalLine("Gross Amount", invoice.getTotalAmount()),
                new PrintDesignSupport.TotalLine("Discount", invoice.getDiscountAmount()),
                new PrintDesignSupport.TotalLine("Taxable Value", invoice.getTaxableAmount()),
                new PrintDesignSupport.TotalLine("GST", invoice.getTaxAmount()));
        VBox totalsCard = PrintDesignSupport.createTotalsCard(totals, "Net Payable", invoice.getNetAmount(), PrintDesignSupport.accentSuccess());
        if (invoice.getAppliedCreditAmount() != null && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
            totalsCard.getChildren().add(2, new javafx.scene.control.Label("Credit Note Applied: " +
                    PrintDesignSupport.formatCurrency(invoice.getAppliedCreditAmount())));
        }
        if (invoice.getReissuedCreditAmount() != null && invoice.getReissuedCreditAmount().compareTo(BigDecimal.ZERO) > 0
                && invoice.getReissuedCreditNoteNo() != null && !invoice.getReissuedCreditNoteNo().isBlank()) {
            totalsCard.getChildren().add(new javafx.scene.control.Label("Carry-forward Credit Issued: " +
                    invoice.getReissuedCreditNoteNo() + " (" +
                    PrintDesignSupport.formatCurrency(invoice.getReissuedCreditAmount()) + ")"));
        }
        root.getChildren().add(totalsCard);

        VBox compliance = PrintDesignSupport.createWarningPanel(
                "Regulatory Note",
                "Schedule H medicines require valid prescription handling. Medicines once sold are subject to store return policy.",
                PrintDesignSupport.accentSuccess());
        VBox footer = PrintDesignSupport.createFooterPanel(
                "Billing Notes",
                List.of(
                        "Billed by: " + PrintDesignSupport.userDisplay(invoice.getCreatedByUsername()),
                        settings != null ? settings.getEffectiveFooter() : null));
        root.getChildren().add(PrintDesignSupport.createFooterColumns(compliance, footer));
        return root;
    }
}
