package com.saitech.pos.util;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.*;
import com.saitech.pos.util.print.PurchaseInvoicePrintLayout;
import com.saitech.pos.util.print.PurchaseReturnPrintLayout;
import com.saitech.pos.util.print.CustomerPaymentPrintLayout;
import com.saitech.pos.util.print.ReportPrintDocument;
import com.saitech.pos.util.print.ReportPrintLayout;
import com.saitech.pos.util.print.SaleCreditNotePrintLayout;
import com.saitech.pos.util.print.SaleInvoicePrintLayout;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Printer utility that dynamically loads pharmacy details from CompanySettingsDAO.
 * No more hardcoded pharmacy names/addresses.
 */
public class PrinterUtil {
    private static final Logger logger = LoggerFactory.getLogger(PrinterUtil.class);
    private static final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    private static CompanySettings getCompanySettings() {
        return settingsDAO.getSettings();
    }

    private static Printer findPrinterByName(String name) {
        if (name == null || name.isEmpty()) return Printer.getDefaultPrinter();
        for (Printer printer : Printer.getAllPrinters()) {
            if (printer.getName().equalsIgnoreCase(name)) {
                return printer;
            }
        }
        return Printer.getDefaultPrinter();
    }

    public static void printInvoice(SaleInvoice invoice) {
        Node printNode = createInvoiceContent(invoice);
        printVisualNode(printNode, "Sales Invoice");
    }

    /**
     * Prints a test page to verify printer settings
     */
    public static boolean printTestPage(String testContent) {
        StringBuilder sb = new StringBuilder();
        sb.append("\n\n");
        sb.append("========================================\n");
        sb.append("         PRINTER TEST PAGE\n");
        sb.append("========================================\n\n");
        sb.append(testContent);
        sb.append("\n\n");
        sb.append("========================================\n");
        sb.append("      Printer Test Completed\n");
        sb.append("========================================\n\n");

        return printContent(sb.toString());
    }

    /**
     * Prints a simple text message
     */
    public static boolean printMessage(String message) {
        return printContent(message);
    }

    /**
     * Internal method to handle actual printing
     */
    private static boolean printContent(String content) {
        CompanySettings cs = getCompanySettings();
        if (cs == null) {
            logger.error("Company settings are unavailable. Cannot print content.");
            return false;
        }
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());
        
        if (printer == null) {
            logger.error("No printer found on the system.");
            return false;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        
        if (job != null) {
            boolean proceed = true;
            // Only show dialog if NOT in silent mode
            if (!cs.isSilentPrint()) {
                proceed = job.showPrintDialog(null);
            }

            if (proceed) {
                Text printNode = new Text(content);
                int fontSize = cs.getPrintFontSize() > 0 ? cs.getPrintFontSize() : 10;
                printNode.setFont(Font.font("Monospaced", fontSize));

                // Configure page layout based on paper size
                javafx.print.PageLayout layout = job.getJobSettings().getPageLayout();
                if (cs.getPaperSize() != null && cs.getPaperSize().contains("Thermal")) {
                    // Custom handling for thermal could go here if needed, 
                    // though usually default layout for thermal driver works.
                }

                boolean success = job.printPage(printNode);
                if (success) {
                    job.endJob();
                    logger.info("Print job completed successfully (Silent: " + cs.isSilentPrint() + ")");
                    return true;
                } else {
                    logger.error("Failed to print job.");
                }
            } else {
                logger.debug("Print job cancelled by user or dialog.");
            }
        } else {
            logger.error("Unable to create printer job for printer {}", printer.getName());
        }
        return false;
    }

    /**
     * Creates a printable node from invoice content (for print preview)
     */
    @SuppressWarnings("unchecked")
    public static Node createInvoiceContent(SaleInvoice invoice) {
        return SaleInvoicePrintLayout.build(invoice, getCompanySettings());
    }

    public static void printCreditNote(com.saitech.pos.model.SaleReturn sr, String customerName) {
        Node printNode = createCreditNoteContent(sr, customerName);
        printVisualNode(printNode, "Credit Note");
    }

    @SuppressWarnings("unchecked")
    public static Node createCreditNoteContent(com.saitech.pos.model.SaleReturn sr, String customerName) {
        return SaleCreditNotePrintLayout.build(sr, customerName, getCompanySettings());
    }

    public static void printPurchaseInvoice(PurchaseInvoice invoice) {
        Node printNode = createPurchaseInvoiceContent(invoice);
        printVisualNode(printNode, "Purchase Invoice");
    }


    @SuppressWarnings("unchecked")
    public static Node createPurchaseInvoiceContent(PurchaseInvoice invoice) {
        return PurchaseInvoicePrintLayout.build(invoice, getCompanySettings());
    }

    public static void printPurchaseReturn(PurchaseReturn returnNote) {
        Node printNode = createPurchaseReturnContent(returnNote);
        String jobName = returnNote != null && returnNote.isDebitNote() ? "Debit Note" : "Purchase Return";
        printVisualNode(printNode, jobName);
    }

    @SuppressWarnings("unchecked")
    public static Node createPurchaseReturnContent(PurchaseReturn sr) {
        return PurchaseReturnPrintLayout.build(sr, getCompanySettings());
    }

    public static void printCustomerPaymentReceipt(CustomerPayment payment, Customer customer, SaleInvoice invoice) {
        Node printNode = createCustomerPaymentReceiptContent(payment, customer, invoice);
        printVisualNode(printNode, "Customer Payment Receipt");
    }

    @SuppressWarnings("unchecked")
    public static Node createCustomerPaymentReceiptContent(CustomerPayment payment, Customer customer, SaleInvoice invoice) {
        return CustomerPaymentPrintLayout.build(payment, customer, invoice, getCompanySettings());
    }

    public static List<Node> createReportPages(ReportPrintDocument document) {
        return ReportPrintLayout.buildPages(document, getCompanySettings());
    }

    public static Node createReportContent(ReportPrintDocument document) {
        return ReportPrintLayout.buildPreview(createReportPages(document));
    }

    public static boolean printReport(ReportPrintDocument document) {
        if (document == null) {
            return false;
        }
        String jobName = document.title() != null && !document.title().isBlank()
                ? document.title() + " Report"
                : "Operational Report";
        return printVisualNodes(createReportPages(document), jobName);
    }

    /**
     * Internal helper to print a visual node respecting silent mode settings
     */
    private static boolean printVisualNode(Node node, String jobName) {
        return printVisualNodes(List.of(node), jobName);
    }

    private static boolean printVisualNodes(List<? extends Node> nodes, String jobName) {
        CompanySettings cs = getCompanySettings();
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());
        
        if (printer == null) {
            logger.error("No printer found on the system for " + jobName);
            return false;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job != null) {
            boolean proceed = true;
            if (!cs.isSilentPrint()) {
                proceed = job.showPrintDialog(null);
            }

            if (proceed) {
                boolean success = true;
                for (Node node : nodes) {
                    success = job.printPage(node);
                    if (!success) {
                        break;
                    }
                }
                if (success) {
                    job.endJob();
                    logger.info(jobName + " print job completed successfully.");
                    return true;
                } else {
                    logger.error("Failed to print " + jobName);
                }
            } else {
                logger.debug(jobName + " print job cancelled.");
            }
        }
        return false;
    }

}
