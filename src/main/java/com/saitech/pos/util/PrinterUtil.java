package com.saitech.pos.util;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.*;
import com.saitech.pos.util.print.*;
import javafx.scene.Node;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.printing.PDFPageable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.print.PrintServiceLookup;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.function.Consumer;

/**
 * Centralised print/export gateway for ArogyaPOS.
 *
 * <h3>Architecture — PDF-First</h3>
 * All printing now follows a PDF-First model:
 * <ol>
 *   <li>Build a {@code TransactionPrintDocument} or {@code ReportPrintDocument}</li>
 *   <li>Generate a PDF to a temp file using the appropriate PDFBox exporter
 *       (never a JavaFX snapshot)</li>
 *   <li>Send the PDF to the OS printer via {@code java.awt.Desktop.open()} or
 *       silently via {@code java.awt.print.PrinterJob + PDFPageable}</li>
 * </ol>
 *
 * <h3>Printer types</h3>
 * <ul>
 *   <li><strong>Normal (A4)</strong> — {@code TransactionPdfExporter} or
 *       {@code ReportPdfExporter}, full-page layout, vector text.</li>
 *   <li><strong>Thermal (80mm)</strong> — {@code ThermalPdfExporter}, narrow
 *       continuous-roll layout, monochrome.</li>
 * </ul>
 */
public class PrinterUtil {

    private static final Logger log = LoggerFactory.getLogger(PrinterUtil.class);
    private static final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    // ─── Settings ─────────────────────────────────────────────────────────

    private static CompanySettings getSettings() {
        CompanySettings cs = settingsDAO.getSettings();
        return cs != null ? cs : new CompanySettings();
    }

    private static boolean isThermal(CompanySettings cs) {
        String paperSize = cs != null ? cs.getPaperSize() : null;
        return paperSize != null && paperSize.toLowerCase().startsWith("thermal");
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Sale Invoice
    // ═══════════════════════════════════════════════════════════════════════

    public static void printInvoice(SaleInvoice invoice) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = SaleInvoicePrintLayout.document(invoice, cs);
        printTransactionDoc(doc, cs, "Sales_Invoice_" + invoice.getInvoiceNo(), null);
    }

    /** Returns a JavaFX preview node (used in the UI preview panel). */
    public static Node createInvoiceContent(SaleInvoice invoice) {
        return SaleInvoicePrintLayout.build(invoice, getSettings());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Credit Note
    // ═══════════════════════════════════════════════════════════════════════

    public static void printCreditNote(SaleReturn sr, String customerName) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = SaleCreditNotePrintLayout.document(sr, customerName, cs);
        printTransactionDoc(doc, cs, "Credit_Note_" + sr.getReturnNo(), null);
    }

    public static Node createCreditNoteContent(SaleReturn sr, String customerName) {
        return SaleCreditNotePrintLayout.build(sr, customerName, getSettings());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Purchase Invoice
    // ═══════════════════════════════════════════════════════════════════════

    public static void printPurchaseInvoice(PurchaseInvoice invoice) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = PurchaseInvoicePrintLayout.document(invoice, cs);
        printTransactionDoc(doc, cs, "Purchase_Invoice_" + invoice.getInvoiceNo(), null);
    }

    public static Node createPurchaseInvoiceContent(PurchaseInvoice invoice) {
        return PurchaseInvoicePrintLayout.build(invoice, getSettings());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Purchase Return / Debit Note
    // ═══════════════════════════════════════════════════════════════════════

    public static void printPurchaseReturn(PurchaseReturn returnNote) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = PurchaseReturnPrintLayout.document(returnNote, cs);
        String jobName = (returnNote != null && returnNote.isDebitNote())
                ? "Debit_Note" : "Purchase_Return";
        if (returnNote != null) jobName += "_" + returnNote.getReturnNo();
        printTransactionDoc(doc, cs, jobName, null);
    }

    public static Node createPurchaseReturnContent(PurchaseReturn sr) {
        return PurchaseReturnPrintLayout.build(sr, getSettings());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Customer Payment Receipt
    // ═══════════════════════════════════════════════════════════════════════

    public static void printCustomerPaymentReceipt(CustomerPayment payment, Customer customer,
                                                   SaleInvoice invoice) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc =
                CustomerPaymentPrintLayout.document(payment, customer, invoice, cs);
        String jobName = "Payment_Receipt" +
                (payment != null ? "_" + payment.getReceiptNo() : "");
        printTransactionDoc(doc, cs, jobName, null);
    }

    public static Node createCustomerPaymentReceiptContent(CustomerPayment payment,
                                                           Customer customer, SaleInvoice invoice) {
        return CustomerPaymentPrintLayout.build(payment, customer, invoice, getSettings());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Reports
    // ═══════════════════════════════════════════════════════════════════════

    public static List<Node> createReportPages(ReportPrintDocument document) {
        return ReportPrintLayout.buildPages(document, getSettings());
    }

    public static Node createReportContent(ReportPrintDocument document) {
        return ReportPrintLayout.buildPreview(createReportPages(document));
    }

    public static void printReport(ReportPrintDocument document, Consumer<Boolean> onComplete) {
        if (document == null) { complete(onComplete, false); return; }
        CompanySettings cs = getSettings();
        String jobName = (document.title() != null && !document.title().isBlank())
                ? document.title() + "_Report" : "Operational_Report";
        printReportDoc(document, cs, jobName, onComplete);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Export to PDF (save dialog)
    // ═══════════════════════════════════════════════════════════════════════

    public static void exportTransactionToPdf(TransactionPrintDocument document,
                                              Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        javafx.application.Platform.runLater(() -> {
            File file = choosePdfFile(document.title());
            if (file == null) { complete(onComplete, false); return; }
            ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                    "Preparing PDF", "Saving " + document.title() + " as PDF…");
            PdfExportRuntime.executeExport(document.title(), () -> {
                boolean ok = false;
                try {
                    generateTransactionPdf(document, cs, file);
                    ok = true;
                    javafx.application.Platform.runLater(() ->
                            status.success("PDF Saved", document.title() + " saved to " + file.getName()));
                } catch (Exception e) {
                    log.error("PDF export failed for {}", document.title(), e);
                    javafx.application.Platform.runLater(() ->
                            status.error("PDF Failed", "Could not save " + document.title() + "."));
                }
                complete(onComplete, ok);
            });
        });
    }

    public static void exportReportToPdf(ReportPrintDocument document, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        javafx.application.Platform.runLater(() -> {
            File file = choosePdfFile(document.title());
            if (file == null) { complete(onComplete, false); return; }
            ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                    "Preparing PDF", "Saving " + document.title() + " report as PDF…");
            PdfExportRuntime.executeExport(document.title(), () -> {
                boolean ok = false;
                try {
                    ReportPdfExporter.export(document, cs, file);
                    ok = true;
                    javafx.application.Platform.runLater(() ->
                            status.success("PDF Saved", document.title() + " saved to " + file.getName()));
                } catch (Exception e) {
                    log.error("Report PDF export failed for {}", document.title(), e);
                    javafx.application.Platform.runLater(() ->
                            status.error("PDF Failed", "Could not save report."));
                }
                complete(onComplete, ok);
            });
        });
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Test Page
    // ═══════════════════════════════════════════════════════════════════════

    public static void printTestPage(String testContent, Consumer<Boolean> onComplete) {
        printTestPage(testContent, null, onComplete);
    }

    public static void printTestPage(String testContent, CompanySettings settingsOverride,
                                     Consumer<Boolean> onComplete) {
        // Build a minimal transaction doc for the test page
        CompanySettings cs = settingsOverride != null ? settingsOverride : getSettings();
        String body = "PRINTER TEST PAGE\n\n" + testContent + "\n\nTest Completed.";
        TransactionPrintDocument doc = new TransactionPrintDocument(
                "Printer Test", "#1F5F8B",
                List.of(new TransactionPrintDocument.InfoField("Test", "Printer connectivity check")),
                "Test Content",
                List.of(new TransactionPrintDocument.Column("Detail", 760, false)),
                List.of(List.of(body)),
                List.of(), "Status", null, "", "", "Notes", List.of());
        printTransactionDoc(doc, cs, "Printer_Test", onComplete);
    }

    public static void printMessage(String message, Consumer<Boolean> onComplete) {
        printTestPage(message, null, onComplete);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Core PDF-First Print Engine
    // ═══════════════════════════════════════════════════════════════════════

    /**
     * Generates a PDF for the transaction document (thermal or A4) and sends it
     * to the OS printer. Never uses JavaFX node snapshot.
     */
    private static void printTransactionDoc(TransactionPrintDocument doc,
                                            CompanySettings cs,
                                            String jobName,
                                            Consumer<Boolean> onComplete) {
        PdfExportRuntime.executeExport(jobName, () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("arogya_print_", ".pdf");
                generateTransactionPdf(doc, cs, tmp);
                if (hasPrinters()) {
                    sendToPrinter(tmp, cs, jobName);
                    complete(onComplete, true);
                } else {
                    log.info("No printer detected for {}, falling back to PDF download.", jobName);
                    javafx.application.Platform.runLater(() -> offerSaveDialog(doc, cs, jobName, onComplete));
                }
            } catch (Exception e) {
                log.error("Print failed for {}", jobName, e);
                // Fall back: offer save-to-PDF dialog on FX thread
                final File failFile = tmp;
                javafx.application.Platform.runLater(() -> offerSaveDialog(doc, cs, jobName, onComplete));
            } finally {
                deleteTmp(tmp);
            }
        });
    }

    private static void printReportDoc(ReportPrintDocument doc,
                                       CompanySettings cs,
                                       String jobName,
                                       Consumer<Boolean> onComplete) {
        PdfExportRuntime.executeExport(jobName, () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("arogya_report_", ".pdf");
                ReportPdfExporter.export(doc, cs, tmp);
                if (hasPrinters()) {
                    sendToPrinter(tmp, cs, jobName);
                    complete(onComplete, true);
                } else {
                    log.info("No printer detected for {}, offering PDF save.", jobName);
                    final ReportPrintDocument rdoc = doc;
                    javafx.application.Platform.runLater(() -> offerSaveDialog(rdoc, cs, jobName, onComplete));
                }
            } catch (Exception e) {
                log.error("Report print failed for {}", jobName, e);
                final ReportPrintDocument d = doc;
                javafx.application.Platform.runLater(() -> {
                    File file = choosePdfFile(jobName);
                    if (file != null) {
                        PdfExportRuntime.executeExport(jobName, () -> {
                            try { ReportPdfExporter.export(d, cs, file); complete(onComplete, true); }
                            catch (IOException ex) { log.error("Save fallback failed", ex); complete(onComplete, false); }
                        });
                    } else { complete(onComplete, false); }
                });
            } finally {
                deleteTmp(tmp);
            }
        });
    }

    /**
     * Generates a PDF file from a TransactionPrintDocument.
     * Chooses thermal or A4 layout based on printer type setting.
     */
    private static void generateTransactionPdf(TransactionPrintDocument doc,
                                               CompanySettings cs,
                                               File out) throws IOException {
        if (isThermal(cs)) {
            ThermalPdfExporter.export(doc, cs, out);
        } else {
            TransactionPdfExporter.export(doc, cs, out);
        }
    }

    /**
     * Sends a PDF file to the OS default / configured printer.
     * Uses java.awt.Desktop.print() for OS-managed silent printing.
     * Falls back to Desktop.open() so user can print from the viewer.
     */
    private static void sendToPrinter(File pdfFile, CompanySettings cs, String jobName) {
        try (PDDocument document = PDDocument.load(pdfFile)) {
            PrinterJob job = PrinterJob.getPrinterJob();
            job.setJobName(jobName);

            // In PDFBox 2.0.x, PDFPageable handles the page scaling automatically
            // based on the document's media box. 
            job.setPageable(new PDFPageable(document));

            if (cs.isSilentPrint()) {
                job.print();
                log.info("Sent '{}' to default printer silently.", jobName);
            } else {
                if (job.printDialog()) {
                    job.print();
                    log.info("Sent '{}' to selected printer.", jobName);
                } else {
                    log.info("Print job '{}' cancelled by user.", jobName);
                }
            }
        } catch (PrinterException | IOException e) {
            log.warn("Native print failed for {}, trying OS fallback: {}", jobName, e.getMessage());
            tryOsPrint(pdfFile, cs, jobName);
        }
    }

    private static void tryOsPrint(File pdfFile, CompanySettings cs, String jobName) {
        try {
            if (java.awt.Desktop.isDesktopSupported()
                    && java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.OPEN)) {
                java.awt.Desktop.getDesktop().open(pdfFile);
                log.info("Opened '{}' in system viewer as fallback.", jobName);
            } else {
                throw new IOException("No Desktop OPEN action available.");
            }
        } catch (IOException e) {
            throw new RuntimeException("Could not print/open '" + jobName + "': " + e.getMessage(), e);
        }
    }

    private static boolean hasPrinters() {
        try {
            return PrintServiceLookup.lookupPrintServices(null, null).length > 0;
        } catch (Exception e) {
            log.error("Error checking printer availability", e);
            return false;
        }
    }

    // ─── Fallback: save-to-PDF dialog ────────────────────────────────────

    private static void offerSaveDialog(TransactionPrintDocument doc,
                                        CompanySettings cs, String jobName,
                                        Consumer<Boolean> onComplete) {
        File file = choosePdfFile(jobName);
        if (file == null) { complete(onComplete, false); return; }
        ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                "Saving PDF", "Saving " + jobName + " as PDF…");
        PdfExportRuntime.executeExport(jobName, () -> {
            try {
                generateTransactionPdf(doc, cs, file);
                javafx.application.Platform.runLater(() ->
                        status.success("PDF Saved", jobName + " saved to " + file.getName()));
                complete(onComplete, true);
            } catch (IOException e) {
                log.error("PDF save fallback failed for {}", jobName, e);
                javafx.application.Platform.runLater(() ->
                        status.error("PDF Failed", "Could not save " + jobName + "."));
                complete(onComplete, false);
            }
        });
    }

    private static void offerSaveDialog(ReportPrintDocument doc,
                                        CompanySettings cs, String jobName,
                                        Consumer<Boolean> onComplete) {
        File file = choosePdfFile(jobName);
        if (file == null) { complete(onComplete, false); return; }
        ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                "Saving PDF", "Saving " + jobName + " as PDF…");
        PdfExportRuntime.executeExport(jobName, () -> {
            try {
                ReportPdfExporter.export(doc, cs, file);
                javafx.application.Platform.runLater(() ->
                        status.success("PDF Saved", jobName + " saved to " + file.getName()));
                complete(onComplete, true);
            } catch (IOException e) {
                log.error("Report PDF save fallback failed for {}", jobName, e);
                javafx.application.Platform.runLater(() ->
                        status.error("PDF Failed", "Could not save " + jobName + "."));
                complete(onComplete, false);
            }
        });
    }

    // ─── Helpers ──────────────────────────────────────────────────────────

    private static File choosePdfFile(String jobName) {
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Save " + jobName + " as PDF");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF Files", "*.pdf"));
        fc.setInitialFileName(jobName.replaceAll("[^a-zA-Z0-9._-]", "_")
                + "_" + System.currentTimeMillis() + ".pdf");
        return fc.showSaveDialog(null);
    }

    private static void complete(Consumer<Boolean> cb, boolean success) {
        if (cb != null) javafx.application.Platform.runLater(() -> cb.accept(success));
    }

    private static void deleteTmp(File f) {
        if (f != null) {
            try {
                // Delay deletion slightly so Desktop.open() has time to read it
                Thread.sleep(8_000);
                Files.deleteIfExists(f.toPath());
            } catch (Exception ignored) {}
        }
    }
}
