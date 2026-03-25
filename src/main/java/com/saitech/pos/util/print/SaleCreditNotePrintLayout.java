package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import javafx.scene.Node;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.util.List;

public final class SaleCreditNotePrintLayout {
    private SaleCreditNotePrintLayout() {
    }

    public static Node build(SaleReturn creditNote, String customerName, CompanySettings settings) {
        VBox root = PrintDesignSupport.createDocumentRoot();
        root.getChildren().add(PrintDesignSupport.createHeader(settings, "Credit Note / Return Memo", PrintDesignSupport.accentDanger()));

        root.getChildren().add(PrintDesignSupport.createInfoGrid(List.of(
                new PrintDesignSupport.InfoRow("Credit Note No", creditNote.getReturnNo()),
                new PrintDesignSupport.InfoRow("Issued On", PrintDesignSupport.formatDate(creditNote.getReturnDate())),
                new PrintDesignSupport.InfoRow("Reference Invoice", PrintDesignSupport.safe(creditNote.getSalesInvoiceNo(), "-")),
                new PrintDesignSupport.InfoRow("Redeemable By", "Any Customer"),
                new PrintDesignSupport.InfoRow("Credit Status", PrintDesignSupport.safe(creditNote.getCreditStatus(), "Available")),
                new PrintDesignSupport.InfoRow("Redeemable", PrintDesignSupport.formatCurrency(creditNote.getRedeemableAmount())))));

        TableView<SaleReturnItem> table = PrintDesignSupport.createTable(290);
        table.getColumns().addAll(
                PrintDesignSupport.textColumn("Item", SaleReturnItem::getItemName, 230),
                PrintDesignSupport.textColumn("Batch", SaleReturnItem::getBatchNo, 100),
                // Dual Qty: "2 Strips / 20 Pcs"
                PrintDesignSupport.textColumn("Qty Returned",
                        item -> PrintDesignSupport.formatDualQty(
                                item.getQuantity(), item.getLooseQuantity(), item.getUnitRatio()), 110),
                PrintDesignSupport.amountColumn("Rate", SaleReturnItem::getMrp, 90),
                PrintDesignSupport.amountColumn("Credit", SaleReturnItem::getNetAmount, 95));
        if (creditNote.getItems() != null) {
            table.getItems().addAll(creditNote.getItems());
        }
        root.getChildren().add(PrintDesignSupport.createItemsSection("Returned Items", table));

        VBox totals = PrintDesignSupport.createTotalsCard(
                List.of(
                        new PrintDesignSupport.TotalLine("Taxable Value", creditNote.getTotalAmount()),
                        new PrintDesignSupport.TotalLine("GST", creditNote.getTaxAmount())),
                "Total Credited",
                creditNote.getNetAmount(),
                PrintDesignSupport.accentDanger());
        root.getChildren().add(totals);

        VBox policy = PrintDesignSupport.createWarningPanel(
                "Usage Reminder",
                "This credit note is not a cash refund. Present this note number at billing. If only part of the balance is used, the system will issue a fresh carry-forward credit note for the remainder.",
                PrintDesignSupport.accentDanger());
        VBox notes = PrintDesignSupport.createFooterPanel(
                "Return Notes",
                List.of(
                        creditNote.getReason() != null && !creditNote.getReason().isBlank() ? "Reason: " + creditNote.getReason() : null,
                        settings != null ? settings.getEffectiveFooter() : null));
        root.getChildren().add(PrintDesignSupport.createFooterColumns(policy, notes));
        return root;
    }
}
