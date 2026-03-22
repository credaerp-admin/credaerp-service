package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import javafx.scene.Node;
import javafx.scene.layout.VBox;

import java.util.ArrayList;
import java.util.List;

public final class CustomerPaymentPrintLayout {
    private CustomerPaymentPrintLayout() {
    }

    public static Node build(CustomerPayment payment, Customer customer, SaleInvoice invoice, CompanySettings settings) {
        VBox root = PrintDesignSupport.createDocumentRoot();
        root.getChildren().add(PrintDesignSupport.createHeader(settings, "Customer Payment Receipt", PrintDesignSupport.accentInfo()));

        List<PrintDesignSupport.InfoRow> rows = new ArrayList<>();
        rows.add(new PrintDesignSupport.InfoRow("Receipt No", PrintDesignSupport.safe(payment != null ? payment.getReceiptNo() : null, "-")));
        rows.add(new PrintDesignSupport.InfoRow("Receipt Date", PrintDesignSupport.formatDate(payment != null ? payment.getPaymentDate() : null)));
        rows.add(new PrintDesignSupport.InfoRow("Customer", PrintDesignSupport.safe(customer != null ? customer.getName() : null, "Walk-in / Unknown")));
        rows.add(new PrintDesignSupport.InfoRow("Payment Mode", PrintDesignSupport.safe(payment != null ? payment.getPaymentMode() : null, "-")));
        rows.add(new PrintDesignSupport.InfoRow("Against", invoice != null
                ? "Invoice " + PrintDesignSupport.safe(invoice.getInvoiceNo(), "-")
                : "Auto-allocated across pending invoices"));
        rows.add(new PrintDesignSupport.InfoRow("Outstanding After Receipt",
                PrintDesignSupport.formatCurrency(customer != null ? customer.getCreditBalance() : null)));
        root.getChildren().add(PrintDesignSupport.createInfoGrid(rows));

        root.getChildren().add(PrintDesignSupport.createTotalsCard(
                List.of(),
                "Amount Received",
                payment != null ? payment.getAmount() : null,
                PrintDesignSupport.accentInfo()));

        VBox ledgerPanel = PrintDesignSupport.createWarningPanel(
                "Ledger Update",
                invoice != null
                        ? "This receipt settles the selected sales invoice fully or partially and updates the customer outstanding automatically."
                        : "This receipt has been allocated to the customer's oldest pending credit invoices automatically.",
                PrintDesignSupport.accentInfo());
        List<String> receiptNotes = new ArrayList<>();
        if (payment != null && payment.getNotes() != null && !payment.getNotes().isBlank()) {
            receiptNotes.add("Reference: " + payment.getNotes());
        }
        if (invoice != null) {
            receiptNotes.add("Current invoice balance: " + PrintDesignSupport.formatCurrency(invoice.getBalanceAmount()));
        }
        if (settings != null && settings.getEffectiveFooter() != null && !settings.getEffectiveFooter().isBlank()) {
            receiptNotes.add(settings.getEffectiveFooter());
        }

        VBox footerPanel = PrintDesignSupport.createFooterPanel(
                "Receipt Notes",
                receiptNotes);
        root.getChildren().add(PrintDesignSupport.createFooterColumns(ledgerPanel, footerPanel));
        return root;
    }
}
