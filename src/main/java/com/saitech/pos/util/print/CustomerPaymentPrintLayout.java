package com.saitech.pos.util.print;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import javafx.scene.Node;

import java.util.ArrayList;
import java.util.List;

public final class CustomerPaymentPrintLayout {
    private CustomerPaymentPrintLayout() {
    }

    public static Node build(CustomerPayment payment, Customer customer, SaleInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPreview(document(payment, customer, invoice, settings), settings);
    }

    public static List<Node> buildPages(CustomerPayment payment, Customer customer, SaleInvoice invoice, CompanySettings settings) {
        return TransactionPrintLayout.buildPages(document(payment, customer, invoice, settings), settings);
    }

    public static TransactionPrintDocument document(CustomerPayment payment,
                                                    Customer customer,
                                                    SaleInvoice invoice,
                                                    CompanySettings settings) {
        List<TransactionPrintDocument.InfoField> info = new ArrayList<>();
        info.add(field("Receipt No", PrintDesignSupport.safe(payment != null ? payment.getReceiptNo() : null, "-")));
        info.add(field("Receipt Date", PrintDesignSupport.formatDate(payment != null ? payment.getPaymentDate() : null)));
        info.add(field("Customer", PrintDesignSupport.safe(customer != null ? customer.getName() : null, "Walk-in / Unknown")));
        info.add(field("Mobile", PrintDesignSupport.safe(customer != null ? customer.getPhone() : null, "-")));
        info.add(field("Payment Mode", PrintDesignSupport.safe(payment != null ? payment.getPaymentMode() : null, "-")));
        info.add(field("Against", invoice != null
                ? "Invoice " + PrintDesignSupport.safe(invoice.getInvoiceNo(), "-")
                : "Auto-allocated across pending invoices"));
        info.add(field("Outstanding After Receipt",
                PrintDesignSupport.formatCurrency(customer != null ? customer.getCreditBalance() : null)));

        List<TransactionPrintDocument.Column> columns = List.of(
                new TransactionPrintDocument.Column("Reference", 160, false),
                new TransactionPrintDocument.Column("Allocation Details", 370, false),
                new TransactionPrintDocument.Column("Amount", 120, true));

        List<List<String>> rows = new ArrayList<>();
        rows.add(List.of(
                invoice != null ? PrintDesignSupport.safe(invoice.getInvoiceNo(), "-") : PrintDesignSupport.safe(payment != null ? payment.getReceiptNo() : null, "-"),
                invoice != null
                        ? "Payment received against the selected sales invoice."
                        : "Receipt auto-allocated against the oldest pending customer invoices.",
                PrintDesignSupport.formatCurrency(payment != null ? payment.getAmount() : null)));

        List<String> notes = new ArrayList<>();
        if (payment != null && payment.getNotes() != null && !payment.getNotes().isBlank()) {
            notes.add("Reference: " + payment.getNotes().trim());
        }
        if (invoice != null) {
            notes.add("Current invoice balance: " + PrintDesignSupport.formatCurrency(invoice.getBalanceAmount()));
        }
        if (settings != null && settings.getEffectiveFooter() != null && !settings.getEffectiveFooter().isBlank()) {
            notes.add(settings.getEffectiveFooter());
        }

        return new TransactionPrintDocument(
                "Payment Receipt",
                PrintDesignSupport.accentInfo(),
                info,
                "Allocation Details",
                columns,
                rows,
                List.of(),
                "Amount Received",
                payment != null ? payment.getAmount() : null,
                "Ledger Update",
                invoice != null
                        ? "This receipt settles the selected sales invoice fully or partially and updates the customer outstanding automatically."
                        : "This receipt has been allocated to the customer's oldest pending credit invoices automatically.",
                "Receipt Notes",
                notes,
                null);
    }

    private static TransactionPrintDocument.InfoField field(String label, String value) {
        return new TransactionPrintDocument.InfoField(label, value);
    }
}
