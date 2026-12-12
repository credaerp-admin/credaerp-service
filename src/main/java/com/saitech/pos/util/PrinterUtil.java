package com.saitech.pos.util;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.AdvanceOrder;
import com.saitech.pos.model.DeliveryChallan;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import java.math.BigDecimal;

import com.saitech.pos.model.Quotation;
import com.saitech.pos.util.print.AdvanceOrderPrintLayout;
import com.saitech.pos.util.print.CustomerPaymentPrintLayout;
import com.saitech.pos.util.print.PdfExportRuntime;
import com.saitech.pos.util.print.PurchaseInvoicePrintLayout;
import com.saitech.pos.util.print.PurchaseReturnPrintLayout;
import com.saitech.pos.util.print.PurchaseOrderPrintLayout;
import com.saitech.pos.util.print.DeliveryChallanPrintLayout;
import com.saitech.pos.util.print.QuotationPrintLayout;
import com.saitech.pos.util.print.ReportPrintDocument;
import com.saitech.pos.util.print.ReportPrintLayout;
import com.saitech.pos.util.print.SaleCreditNotePrintLayout;
import com.saitech.pos.util.print.SaleInvoicePrintLayout;
import com.saitech.pos.util.print.ThermalPdfExporter;
import com.saitech.pos.util.print.TransactionPdfExporter;
import com.saitech.pos.util.print.TransactionPrintDocument;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.embed.swing.SwingFXUtils;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.SnapshotParameters;
import javafx.scene.image.WritableImage;
import javafx.scene.image.ImageView;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.transform.Transform;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;

import org.apache.pdfbox.printing.PDFPageable;
import org.apache.pdfbox.printing.Orientation;
import org.apache.pdfbox.rendering.PDFRenderer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import javax.print.PrintServiceLookup;
import javax.print.PrintService;
import javax.print.attribute.HashPrintRequestAttributeSet;
import javax.print.attribute.PrintRequestAttributeSet;
import javax.print.attribute.standard.PrintQuality;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.awt.print.PrinterException;
import java.awt.print.PrinterJob;
import java.util.ArrayList;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * Centralised print/export gateway for CredaERP.
 *
 * <p>The in-app preview is treated as the source of truth for printable business
 * documents. PDF save and hard-copy print now render from the same JavaFX preview
 * pages so the user gets the same visual layout across preview, export, and print.
 */
public class PrinterUtil {

    private static final Logger log = LoggerFactory.getLogger(PrinterUtil.class);
    private static final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private static final double PREVIEW_PDF_SCALE = 4.0;
    private static final double EXPORT_PAGE_PADDING = 12.0;
    private static final String APP_CSS_PATH = "/css/style.css";
    private static final float PDF_PAGE_WIDTH = PDRectangle.A4.getWidth();
    private static final ScheduledExecutorService TMP_DELETER = Executors.newSingleThreadScheduledExecutor(new ThreadFactory() {
        @Override
        public Thread newThread(Runnable r) {
            Thread t = new Thread(r, "TmpPdfDeleter");
            t.setDaemon(true);
            return t;
        }
    });

    // ─── Settings ─────────────────────────────────────────────────────────

    private static CompanySettings getSettings() {
        CompanySettings cs = settingsDAO.getSettings();
        return cs != null ? cs : new CompanySettings();
    }

    private static boolean isThermal(CompanySettings cs) {
        String paperSize = cs != null ? cs.getPaperSize() : null;
        return paperSize != null && paperSize.toLowerCase().startsWith("thermal");
    }

    static boolean isTestMode() {
        return "true".equals(System.getProperty("pos.test.mode"));
    }

    /** Indicates whether invoice output is configured for an 80mm thermal roll. */
    public static boolean usesThermalPaper() {
        return isThermal(getSettings());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Sale Invoice
    // ═══════════════════════════════════════════════════════════════════════

    public static void printInvoice(SaleInvoice invoice) {
        printInvoice(invoice, false);
    }

    public static void printInvoice(SaleInvoice invoice, boolean suppressDiscount) {
        SaleInvoice effectiveInvoice = suppressDiscount 
                ? com.saitech.pos.util.print.InvoicePrintTransformer.createUndiscountedProjection(invoice) 
                : invoice;
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = SaleInvoicePrintLayout.document(effectiveInvoice, cs);
        printTransactionDoc(doc, cs, effectiveInvoice.getInvoiceNo(),
                () -> SaleInvoicePrintLayout.buildPages(effectiveInvoice, cs), null);
    }

    /** Returns a JavaFX preview node (used in the UI preview panel). */
    public static Node createInvoiceContent(SaleInvoice invoice) {
        return createInvoiceContent(invoice, false);
    }

    public static Node createInvoiceContent(SaleInvoice invoice, boolean suppressDiscount) {
        SaleInvoice effectiveInvoice = suppressDiscount 
                ? com.saitech.pos.util.print.InvoicePrintTransformer.createUndiscountedProjection(invoice) 
                : invoice;
        CompanySettings cs = getSettings();
        if (isThermal(cs)) {
            // Preview the exact thermal PDF that Print/PDF/WhatsApp use. This
            // prevents Smart Billing from showing an A4 preview while the
            // actual 80mm receipt is rendered differently.
            return createThermalInvoicePreview(
                    SaleInvoicePrintLayout.document(effectiveInvoice, cs), cs, effectiveInvoice);
        }
        return SaleInvoicePrintLayout.build(effectiveInvoice, cs);
    }

    private static Node createThermalInvoicePreview(TransactionPrintDocument document,
                                                    CompanySettings settings,
                                                    SaleInvoice fallbackInvoice) {
        File temporaryPdf = null;
        try {
            temporaryPdf = File.createTempFile("credaerp_thermal_preview_", ".pdf");
            ThermalPdfExporter.export(document, settings, temporaryPdf);
            try (PDDocument pdf = PDDocument.load(temporaryPdf)) {
                if (pdf.getNumberOfPages() == 0) {
                    return new StackPane();
                }
                BufferedImage image = new PDFRenderer(pdf).renderImageWithDPI(0, 120f);
                WritableImage fxImage = SwingFXUtils.toFXImage(image, null);
                ImageView imageView = new ImageView(fxImage);
                imageView.setPreserveRatio(true);
                imageView.setSmooth(false);
                StackPane page = new StackPane(imageView);
                page.setStyle("-fx-background-color: white; -fx-padding: 8;");
                page.setPrefWidth(fxImage.getWidth() + 16);
                page.setPrefHeight(fxImage.getHeight() + 16);
                return page;
            }
        } catch (Exception e) {
            log.error("Failed to build thermal invoice preview", e);
            // Keep the normal preview as a safe fallback if rasterisation is
            // unavailable on a particular desktop runtime.
            return SaleInvoicePrintLayout.build(fallbackInvoice, settings);
        } finally {
            if (temporaryPdf != null && temporaryPdf.exists() && !temporaryPdf.delete()) {
                temporaryPdf.deleteOnExit();
            }
        }
    }

    /** Returns reusable HTML for browser/email/PDF integrations. */
    public static String createInvoiceHtml(SaleInvoice invoice) {
        return createInvoiceHtml(invoice, false);
    }

    public static String createInvoiceHtml(SaleInvoice invoice, boolean suppressDiscount) {
        SaleInvoice effectiveInvoice = suppressDiscount 
                ? com.saitech.pos.util.print.InvoicePrintTransformer.createUndiscountedProjection(invoice) 
                : invoice;
        CompanySettings cs = getSettings();
        return SaleInvoicePrintLayout.html(effectiveInvoice, cs);
    }

    public static void exportInvoiceToPdf(SaleInvoice invoice, Consumer<Boolean> onComplete) {
        exportInvoiceToPdf(invoice, false, onComplete);
    }

    public static void exportInvoiceToPdf(SaleInvoice invoice, boolean suppressDiscount, Consumer<Boolean> onComplete) {
        SaleInvoice effectiveInvoice = suppressDiscount 
                ? com.saitech.pos.util.print.InvoicePrintTransformer.createUndiscountedProjection(invoice) 
                : invoice;
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                SaleInvoicePrintLayout.document(effectiveInvoice, cs),
                () -> SaleInvoicePrintLayout.buildPages(effectiveInvoice, cs),
                onComplete,
                effectiveInvoice.getInvoiceNo());
    }
    
    public static File generateInvoicePdfTempFile(SaleInvoice invoice) {
        CompanySettings cs = getSettings();
        try {
            File tmpFile = namedPdfFile(invoice.getInvoiceNo());
            // Use the same HTML invoice preview as the on-screen document so
            // WhatsApp receives the exact same layout.
            generateTransactionPdf(
                    SaleInvoicePrintLayout.document(invoice, cs),
                    cs,
                    tmpFile,
                    () -> SaleInvoicePrintLayout.buildPages(invoice, cs));
            return tmpFile;
        } catch (Exception e) {
            log.error("Failed to generate temp PDF for WhatsApp", e);
            return null;
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Credit Note
    // ═══════════════════════════════════════════════════════════════════════

    public static void printCreditNote(SaleReturn sr, String customerName) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = SaleCreditNotePrintLayout.document(sr, customerName, cs);
        printTransactionDoc(doc, cs, sr.getReturnNo(),
                () -> SaleCreditNotePrintLayout.buildPages(sr, customerName, cs), null);
    }

    public static Node createCreditNoteContent(SaleReturn sr, String customerName) {
        CompanySettings cs = getSettings();
        return SaleCreditNotePrintLayout.build(sr, customerName, cs);
    }

    public static void exportCreditNoteToPdf(SaleReturn sr, String customerName, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                SaleCreditNotePrintLayout.document(sr, customerName, cs),
                () -> SaleCreditNotePrintLayout.buildPages(sr, customerName, cs),
                onComplete,
                sr.getReturnNo());
    }

    public static File generateCreditNotePdfTempFile(SaleReturn sr, String customerName) {
        CompanySettings cs = getSettings();
        try {
            File tmpFile = namedPdfFile(sr.getReturnNo());
            generateTransactionPdf(
                    SaleCreditNotePrintLayout.document(sr, customerName, cs),
                    cs,
                    tmpFile,
                    () -> SaleCreditNotePrintLayout.buildPages(sr, customerName, cs));
            return tmpFile;
        } catch (Exception e) {
            log.error("Failed to generate temp PDF for credit note WhatsApp", e);
            return null;
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Purchase Invoice
    // ═══════════════════════════════════════════════════════════════════════

    public static void printPurchaseInvoice(PurchaseInvoice invoice) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = PurchaseInvoicePrintLayout.document(invoice, cs);
        printTransactionDoc(doc, cs, invoice.getInvoiceNo(),
                () -> PurchaseInvoicePrintLayout.buildPages(invoice, cs), null);
    }

    public static Node createPurchaseInvoiceContent(PurchaseInvoice invoice) {
        CompanySettings cs = getSettings();
        return PurchaseInvoicePrintLayout.build(invoice, cs);
    }

    public static void exportPurchaseInvoiceToPdf(PurchaseInvoice invoice, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                PurchaseInvoicePrintLayout.document(invoice, cs),
                () -> PurchaseInvoicePrintLayout.buildPages(invoice, cs),
                onComplete,
                invoice.getInvoiceNo());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Purchase Return / Debit Note
    // ═══════════════════════════════════════════════════════════════════════

    public static void printPurchaseReturn(PurchaseReturn returnNote) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = PurchaseReturnPrintLayout.document(returnNote, cs);
        String jobName = returnNote != null ? returnNote.getReturnNo() : "Purchase_Return";
        printTransactionDoc(doc, cs, jobName,
                () -> PurchaseReturnPrintLayout.buildPages(returnNote, cs), null);
    }

    public static Node createPurchaseReturnContent(PurchaseReturn sr) {
        CompanySettings cs = getSettings();
        return PurchaseReturnPrintLayout.build(sr, cs);
    }

    public static void exportPurchaseReturnToPdf(PurchaseReturn sr, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                PurchaseReturnPrintLayout.document(sr, cs),
                () -> PurchaseReturnPrintLayout.buildPages(sr, cs),
                onComplete,
                sr.getReturnNo());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Customer Payment Receipt
    // ═══════════════════════════════════════════════════════════════════════

    public static void printCustomerPaymentReceipt(CustomerPayment payment, Customer customer,
                                                   SaleInvoice invoice) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc =
                CustomerPaymentPrintLayout.document(payment, customer, invoice, cs);
        String jobName = payment != null ? payment.getReceiptNo() : "Payment_Receipt";
        printTransactionDoc(doc, cs, jobName,
                () -> CustomerPaymentPrintLayout.buildPages(payment, customer, invoice, cs), null);
    }

    public static Node createCustomerPaymentReceiptContent(CustomerPayment payment,
                                                           Customer customer, SaleInvoice invoice) {
        CompanySettings cs = getSettings();
        return CustomerPaymentPrintLayout.build(payment, customer, invoice, cs);
    }

    public static void exportCustomerPaymentReceiptToPdf(CustomerPayment payment,
                                                         Customer customer,
                                                         SaleInvoice invoice,
                                                         Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                CustomerPaymentPrintLayout.document(payment, customer, invoice, cs),
                () -> CustomerPaymentPrintLayout.buildPages(payment, customer, invoice, cs),
                onComplete,
                payment.getReceiptNo());
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Advance Order
    // ═══════════════════════════════════════════════════════════════════════

    public static void printAdvanceOrder(AdvanceOrder order) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = AdvanceOrderPrintLayout.document(order, cs);
        String jobName = order != null ? order.getOrderNo() : "Advance_Order";
        printTransactionDoc(doc, cs, jobName,
                () -> AdvanceOrderPrintLayout.buildPages(order, cs), null);
    }

    // ── Phase 6: Delivery Challan ─────────────────────────────────────────

    /**
     * Prints a Delivery Challan to the configured printer.
     * This is a non-fiscal document — no GST is charged on print.
     */
    public static void printDeliveryChallan(DeliveryChallan challan) {
        if (challan == null) return;
        CompanySettings cs = getSettings();
        String jobName = challan.getChallanNo() != null ? challan.getChallanNo() : "Delivery_Challan";
        printTransactionDoc(
                DeliveryChallanPrintLayout.document(challan, cs),
                cs,
                jobName,
                () -> DeliveryChallanPrintLayout.buildPages(challan, cs),
                null);
    }

    public static Node createDeliveryChallanContent(DeliveryChallan challan) {
        CompanySettings cs = getSettings();
        return DeliveryChallanPrintLayout.build(challan, cs);
    }

    public static Node createAdvanceOrderContent(AdvanceOrder order) {
        CompanySettings cs = getSettings();
        return AdvanceOrderPrintLayout.build(order, cs);
    }

    public static void exportAdvanceOrderToPdf(AdvanceOrder order, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                AdvanceOrderPrintLayout.document(order, cs),
                () -> AdvanceOrderPrintLayout.buildPages(order, cs),
                onComplete,
                order.getOrderNo());
    }

    public static File generateAdvanceOrderPdfTempFile(AdvanceOrder order) {
        CompanySettings cs = getSettings();
        try {
            File tmpFile = namedPdfFile(order.getOrderNo());
            generateTransactionPdf(
                    AdvanceOrderPrintLayout.document(order, cs),
                    cs,
                    tmpFile,
                    () -> AdvanceOrderPrintLayout.buildPages(order, cs));
            return tmpFile;
        } catch (Exception e) {
            log.error("Failed to generate temp PDF for advance order WhatsApp", e);
            return null;
        }
    }

    public static void printQuotation(Quotation quote, Consumer<Boolean> onComplete) {
        if (quote == null) { complete(onComplete, false); return; }
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = QuotationPrintLayout.document(quote, cs);
        String jobName = quote.getQuotationNo() != null ? quote.getQuotationNo() : "Quotation";
        printTransactionDoc(doc, cs, jobName,
                () -> QuotationPrintLayout.buildPages(quote, cs), onComplete);
    }

    public static File generateQuotationPdfTempFile(Quotation quote) {
        CompanySettings cs = getSettings();
        try {
            File tmpFile = File.createTempFile("QUOTE_" + (quote.getQuotationNo() != null ? quote.getQuotationNo().replaceAll("[^a-zA-Z0-9_-]", "") : "Doc") + "_", ".pdf");
            generateTransactionPdf(
                    QuotationPrintLayout.document(quote, cs),
                    cs,
                    tmpFile,
                    () -> QuotationPrintLayout.buildPages(quote, cs));
            return tmpFile;
        } catch (Exception e) {
            log.error("Failed to generate temp PDF for quotation", e);
            return null;
        }
    }

    public static void exportQuotationToPdf(Quotation quote, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                QuotationPrintLayout.document(quote, cs),
                () -> QuotationPrintLayout.buildPages(quote, cs),
                onComplete,
                quote.getQuotationNo());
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
        printReportDoc(document, cs, jobName,
                () -> ReportPrintLayout.buildPages(document, cs), onComplete);
    }
    
    public static File generateReportPdfTempFile(ReportPrintDocument document) {
        CompanySettings cs = getSettings();
        try {
            File tmpFile = File.createTempFile("Report_" + (document.title() != null ? document.title().replaceAll("[^a-zA-Z0-9_-]", "") : "Doc") + "_", ".pdf");
            exportPreviewPagesToPdf(() -> ReportPrintLayout.buildPages(document, cs), tmpFile, cs);
            return tmpFile;
        } catch (Exception e) {
            log.error("Failed to generate temp PDF for Report", e);
            return null;
        }
    }

    public static void printPurchaseOrder(String orderRef, List<Shortage> items, Vendor vendor,
                                          String createdBy, Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        TransactionPrintDocument doc = PurchaseOrderPrintLayout.document(orderRef, items, vendor, createdBy, cs);
        printTransactionDoc(doc, cs, orderRef,
                () -> PurchaseOrderPrintLayout.buildPages(orderRef, items, vendor, createdBy, cs), onComplete);
    }

    public static File generatePurchaseOrderPdfTempFile(String orderRef, List<Shortage> items,
                                                        Vendor vendor, String createdBy) {
        CompanySettings cs = getSettings();
        try {
            File tmpFile = File.createTempFile("PO_" + orderRef.replaceAll("[^a-zA-Z0-9_-]", "") + "_", ".pdf");
            exportPreviewPagesToPdf(() -> PurchaseOrderPrintLayout.buildPages(orderRef, items, vendor, createdBy, cs), tmpFile, cs);
            return tmpFile;
        } catch (Exception e) {
            log.error("Failed to generate temp PDF for purchase order", e);
            return null;
        }
    }

    public static void exportPurchaseOrderToPdf(String orderRef, List<Shortage> items,
                                                Vendor vendor, String createdBy,
                                                Consumer<Boolean> onComplete) {
        CompanySettings cs = getSettings();
        exportTransactionToPdf(
                PurchaseOrderPrintLayout.document(orderRef, items, vendor, createdBy, cs),
                () -> PurchaseOrderPrintLayout.buildPages(orderRef, items, vendor, createdBy, cs),
                onComplete,
                orderRef);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Export to PDF (save dialog)
    // ═══════════════════════════════════════════════════════════════════════

    public static void exportTransactionToPdf(TransactionPrintDocument document,
                                              PreviewPagesSupplier previewPagesSupplier,
                                              Consumer<Boolean> onComplete) {
        exportTransactionToPdf(document, previewPagesSupplier, onComplete,
                document != null ? document.title() : "Document");
    }

    private static void exportTransactionToPdf(TransactionPrintDocument document,
                                               PreviewPagesSupplier previewPagesSupplier,
                                               Consumer<Boolean> onComplete,
                                               String suggestedFileName) {
        CompanySettings cs = getSettings();
        javafx.application.Platform.runLater(() -> {
            String fileName = safeFileName(suggestedFileName, document.title());
            File file = choosePdfFile(fileName);
            if (file == null) { complete(onComplete, false); return; }
            ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                    "Preparing PDF", "Saving " + document.title() + " as PDF…");
            final File savedFile = file;
            PdfExportRuntime.executeExport(document.title(), () -> {
                boolean ok = false;
                try {
                    generateTransactionPdf(document, cs, savedFile, previewPagesSupplier);
                    ok = true;
                    javafx.application.Platform.runLater(() ->
                            status.success("PDF Saved", document.title() + " saved to " + savedFile.getName()));
                    // Auto-open in system PDF viewer (Preview on macOS, Acrobat on Windows, etc.)
                    try {
                        if (java.awt.Desktop.isDesktopSupported()) {
                            java.awt.Desktop.getDesktop().open(savedFile);
                        }
                    } catch (Exception openEx) {
                        log.warn("Could not auto-open PDF in system viewer: {}", openEx.getMessage());
                    }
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
                    exportPreviewPagesToPdf(() -> ReportPrintLayout.buildPages(document, cs), file, cs);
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
                List.of(), "Status", BigDecimal.ZERO, "", "", "Notes", List.of(), null);
        printTransactionDoc(doc, cs, "Printer_Test", null, onComplete);
    }

    public static void printMessage(String message, Consumer<Boolean> onComplete) {
        printTestPage(message, null, onComplete);
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Core PDF-First Print Engine
    // ═══════════════════════════════════════════════════════════════════════

    private static void printTransactionDoc(TransactionPrintDocument doc,
                                            CompanySettings cs,
                                            String jobName,
                                            PreviewPagesSupplier previewPagesSupplier,
                                            Consumer<Boolean> onComplete) {
        PdfExportRuntime.executeExport(jobName, () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("credaerp_print_", ".pdf");
                generateTransactionPdf(doc, cs, tmp, previewPagesSupplier);
                if (hasPrinters()) {
                    sendToPrinter(tmp, cs, jobName);
                    complete(onComplete, true);
                } else {
                    log.info("No printer detected for {}, falling back to PDF download.", jobName);
                    javafx.application.Platform.runLater(() ->
                            offerSaveDialog(doc, cs, jobName, previewPagesSupplier, onComplete));
                }
            } catch (Exception e) {
                log.error("Print failed for {}", jobName, e);
                javafx.application.Platform.runLater(() ->
                        offerSaveDialog(doc, cs, jobName, previewPagesSupplier, onComplete));
            } finally {
                deleteTmp(tmp);
            }
        });
    }

    private static void printReportDoc(ReportPrintDocument doc,
                                       CompanySettings cs,
                                       String jobName,
                                       PreviewPagesSupplier previewPagesSupplier,
                                       Consumer<Boolean> onComplete) {
        PdfExportRuntime.executeExport(jobName, () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("credaerp_report_", ".pdf");
                exportPreviewPagesToPdf(previewPagesSupplier, tmp, cs);
                if (hasPrinters()) {
                    sendToPrinter(tmp, cs, jobName);
                    complete(onComplete, true);
                } else {
                    log.info("No printer detected for {}, offering PDF save.", jobName);
                    javafx.application.Platform.runLater(() ->
                            offerSaveDialog(doc, cs, jobName, previewPagesSupplier, onComplete));
                }
            } catch (Exception e) {
                log.error("Report print failed for {}", jobName, e);
                javafx.application.Platform.runLater(() -> {
                    File file = choosePdfFile(jobName);
                    if (file != null) {
                        PdfExportRuntime.executeExport(jobName, () -> {
                            try {
                                exportPreviewPagesToPdf(previewPagesSupplier, file, cs);
                                complete(onComplete, true);
                            }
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
     */
    private static void generateTransactionPdf(TransactionPrintDocument doc,
                                               CompanySettings cs,
                                               File out,
                                               PreviewPagesSupplier previewPagesSupplier) throws IOException {
        if (isThermal(cs)) {
            ThermalPdfExporter.export(doc, cs, out);
        } else if (previewPagesSupplier != null) {
            exportPreviewPagesToPdf(previewPagesSupplier, out, cs);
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

            String configuredPrinter = cs != null ? cs.getDefaultPrinterName() : null;
            if (configuredPrinter != null && !configuredPrinter.isBlank()) {
                PrintService selected = findPrintService(configuredPrinter);
                if (selected != null) {
                    job.setPrintService(selected);
                    log.info("Using configured printer '{}' for '{}'", selected.getName(), jobName);
                } else {
                    log.warn("Configured printer '{}' is unavailable; using the system default for '{}'",
                            configuredPrinter, jobName);
                }
            }

            // AUTO detects the PDF page orientation. Explicit orientation is
            // important for half-A4/A5 invoices because some Windows printer
            // drivers otherwise reuse their portrait default and rotate the job.
            Orientation orientation = resolvePrintOrientation(cs, document);
            // Always pass an explicit orientation to PDFBox. Its AUTO mode can
            // still be overridden by a Windows driver's portrait default.
            job.setPageable(new PDFPageable(document, orientation));
            log.info("Printing '{}' with orientation {} and PDF page size {}x{} pt",
                    jobName, orientation, document.getPage(0).getMediaBox().getWidth(),
                    document.getPage(0).getMediaBox().getHeight());

            PrintRequestAttributeSet printAttrs = new HashPrintRequestAttributeSet();
            PrintService activeService = job.getPrintService();
            if (activeService != null && activeService.isAttributeValueSupported(PrintQuality.HIGH, null, printAttrs)) {
                printAttrs.add(PrintQuality.HIGH);
            }

            if (cs.isSilentPrint()) {
                job.print(printAttrs);
                log.info("Sent '{}' to default printer silently.", jobName);
            } else {
                if (job.printDialog(printAttrs)) {
                    job.print(printAttrs);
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

    private static Orientation resolvePrintOrientation(CompanySettings cs, PDDocument document) {
        String value = cs != null ? cs.getPrintOrientation() : null;
        if ("LANDSCAPE".equalsIgnoreCase(value)) return Orientation.LANDSCAPE;
        if ("PORTRAIT".equalsIgnoreCase(value)) return Orientation.PORTRAIT;
        if (document != null && document.getNumberOfPages() > 0) {
            PDPage page = document.getPage(0);
            PDRectangle media = page.getMediaBox();
            boolean rotated = Math.floorMod(page.getRotation(), 180) != 0;
            float width = rotated ? media.getHeight() : media.getWidth();
            float height = rotated ? media.getWidth() : media.getHeight();
            return width > height ? Orientation.LANDSCAPE : Orientation.PORTRAIT;
        }
        return Orientation.PORTRAIT;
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

    private static PrintService findPrintService(String configuredName) {
        for (PrintService service : PrintServiceLookup.lookupPrintServices(null, null)) {
            if (configuredName.equals(service.getName())) {
                return service;
            }
        }
        return null;
    }

    // ─── Fallback: save-to-PDF dialog ────────────────────────────────────

    private static void offerSaveDialog(TransactionPrintDocument doc,
                                        CompanySettings cs, String jobName,
                                        PreviewPagesSupplier previewPagesSupplier,
                                        Consumer<Boolean> onComplete) {
        File file = choosePdfFile(jobName);
        if (file == null) { complete(onComplete, false); return; }
        ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                "Saving PDF", "Saving " + jobName + " as PDF…");
        PdfExportRuntime.executeExport(jobName, () -> {
            try {
                generateTransactionPdf(doc, cs, file, previewPagesSupplier);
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
                                        PreviewPagesSupplier previewPagesSupplier,
                                        Consumer<Boolean> onComplete) {
        File file = choosePdfFile(jobName);
        if (file == null) { complete(onComplete, false); return; }
        ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                "Saving PDF", "Saving " + jobName + " as PDF…");
        PdfExportRuntime.executeExport(jobName, () -> {
            try {
                exportPreviewPagesToPdf(previewPagesSupplier, file, cs);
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

    private static void exportPreviewPagesToPdf(PreviewPagesSupplier previewPagesSupplier,
                                                File out) throws IOException {
        exportPreviewPagesToPdf(previewPagesSupplier, out, getSettings());
    }

    private static void exportPreviewPagesToPdf(PreviewPagesSupplier previewPagesSupplier,
                                                File out,
                                                CompanySettings cs) throws IOException {
        if (previewPagesSupplier == null) {
            throw new IOException("Preview pages are not available for PDF export.");
        }

        List<Node> pages = buildPreviewPages(previewPagesSupplier);
        if (pages.isEmpty()) {
            throw new IOException("Preview did not generate any printable pages.");
        }

        try (PDDocument pdf = new PDDocument()) {
            for (Node page : pages) {
                // If the page contains a WebView, wait for it to load completely before snapshotting
                if (page.getUserData() instanceof java.util.concurrent.CountDownLatch latch) {
                    try {
                        latch.await(5, java.util.concurrent.TimeUnit.SECONDS);
                        Thread.sleep(300); // Give FX thread a brief moment to render the frame
                    } catch (InterruptedException ignored) {}
                }
                BufferedImage pageImage = capturePageImage(page);
                addImagePage(pdf, pageImage, cs);
            }
            pdf.save(out);
        }
    }

    private static List<Node> buildPreviewPages(PreviewPagesSupplier previewPagesSupplier) throws IOException {
        return runOnFxThread(() -> {
            List<Node> builtPages = previewPagesSupplier.build();
            if (builtPages == null || builtPages.isEmpty()) {
                return List.of();
            }
            return new ArrayList<>(builtPages);
        });
    }

    private static BufferedImage capturePageImage(Node page) throws IOException {
        return runOnFxThread(() -> {
            StackPane root = new StackPane(page);
            root.setAlignment(Pos.TOP_LEFT);
            root.setPadding(new Insets(EXPORT_PAGE_PADDING));
            root.setStyle("-fx-background-color: white;");

            double contentWidth = resolvePageWidth(page);
            double contentHeight = resolvePageHeight(page, contentWidth);

            if (page instanceof Region region) {
                region.setPrefWidth(contentWidth);
                region.resize(contentWidth, contentHeight);
            }

            double snapshotWidth = contentWidth + (EXPORT_PAGE_PADDING * 2);
            double snapshotHeight = contentHeight + (EXPORT_PAGE_PADDING * 2);
            root.setPrefSize(snapshotWidth, snapshotHeight);
            root.resize(snapshotWidth, snapshotHeight);
            Scene scene = new Scene(root, snapshotWidth, snapshotHeight, Color.WHITE);
            try {
                String cssUri = PrinterUtil.class.getResource(APP_CSS_PATH).toExternalForm();
                scene.getStylesheets().add(cssUri);
            } catch (Exception e) {
                log.warn("Could not load application CSS for snapshot: {}", APP_CSS_PATH);
            }

            // WebView content may remain unpainted when it is only attached to
            // an unattached Scene. A hidden stage gives JavaFX a real render
            // target while keeping the export invisible to the user.
            Stage renderStage = new Stage(StageStyle.UTILITY);
            renderStage.setOpacity(0.0);
            renderStage.setX(-10000);
            renderStage.setY(-10000);
            renderStage.setScene(scene);
            renderStage.show();
            try {
                root.applyCss();
                root.layout();

            double measuredContentWidth = Math.max(
                    contentWidth,
                    Math.max(page.getLayoutBounds().getWidth(),
                            Math.max(prefWidth(page), root.getLayoutBounds().getWidth() - (EXPORT_PAGE_PADDING * 2))));
            double measuredContentHeight = Math.max(
                    Math.max(contentHeight, page.getLayoutBounds().getHeight()),
                    Math.max(prefHeight(page, measuredContentWidth),
                            root.getLayoutBounds().getHeight() - (EXPORT_PAGE_PADDING * 2)));

            if (measuredContentWidth > contentWidth + 0.5d || measuredContentHeight > contentHeight + 0.5d) {
                contentWidth = measuredContentWidth;
                contentHeight = measuredContentHeight;
                if (page instanceof Region region) {
                    region.setPrefWidth(contentWidth);
                    region.resize(contentWidth, contentHeight);
                }
                snapshotWidth = contentWidth + (EXPORT_PAGE_PADDING * 2);
                snapshotHeight = contentHeight + (EXPORT_PAGE_PADDING * 2);
                root.setPrefSize(snapshotWidth, snapshotHeight);
                root.resize(snapshotWidth, snapshotHeight);
                scene.getRoot().applyCss();
                scene.getRoot().layout();
            }

                WritableImage image = new WritableImage(
                        Math.max(1, (int) Math.ceil(snapshotWidth * PREVIEW_PDF_SCALE)),
                        Math.max(1, (int) Math.ceil(snapshotHeight * PREVIEW_PDF_SCALE)));
                SnapshotParameters params = new SnapshotParameters();
                params.setFill(Color.WHITE);
                params.setTransform(Transform.scale(PREVIEW_PDF_SCALE, PREVIEW_PDF_SCALE));
                root.snapshot(params, image);
                return toCrispPrintImage(SwingFXUtils.fromFXImage(image, null));
            } finally {
                renderStage.close();
            }
        });
    }

    /**
     * Converts a JavaFX RGBA snapshot into an opaque RGB print bitmap and darkens
     * neutral gray anti-aliased glyph/border strokes toward pure #000000 black so
     * physical printers do not halftone-dither text into faint gray dots.
     */
    static BufferedImage toCrispPrintImage(BufferedImage src) {
        if (src == null) {
            return null;
        }
        int width = src.getWidth();
        int height = src.getHeight();
        BufferedImage rgb = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = rgb.createGraphics();
        g.setColor(java.awt.Color.WHITE);
        g.fillRect(0, 0, width, height);
        g.drawImage(src, 0, 0, null);
        g.dispose();

        int[] pixels = rgb.getRGB(0, 0, width, height, null, 0, width);
        for (int i = 0; i < pixels.length; i++) {
            int p = pixels[i];
            int r = (p >> 16) & 0xFF;
            int gCh = (p >> 8) & 0xFF;
            int b = p & 0xFF;

            int maxC = Math.max(r, Math.max(gCh, b));
            int minC = Math.min(r, Math.min(gCh, b));
            if (maxC >= 232 && minC >= 228) {
                continue;
            }
            if ((maxC - minC) <= 32) {
                int lum = (r + gCh + b) / 3;
                if (lum <= 170) {
                    pixels[i] = 0x000000;
                } else {
                    int darkened = Math.min(255, (lum - 170) * 2);
                    pixels[i] = (darkened << 16) | (darkened << 8) | darkened;
                }
            }
        }
        rgb.setRGB(0, 0, width, height, pixels, 0, width);
        return rgb;
    }

    private static double resolvePageWidth(Node page) {
        if (page instanceof Region region) {
            double prefWidth = region.prefWidth(-1);
            if (Double.isFinite(prefWidth) && prefWidth > 0d) {
                return prefWidth;
            }
        }
        return Math.max(1d, page.getLayoutBounds().getWidth());
    }

    private static double resolvePageHeight(Node page, double width) {
        if (page instanceof Region region) {
            double prefHeight = region.prefHeight(width);
            if (Double.isFinite(prefHeight) && prefHeight > 0d) {
                return prefHeight;
            }
        }
        return Math.max(1d, page.getLayoutBounds().getHeight());
    }

    private static double prefWidth(Node page) {
        if (page instanceof Region region) {
            double prefWidth = region.prefWidth(-1);
            if (Double.isFinite(prefWidth) && prefWidth > 0d) {
                return prefWidth;
            }
        }
        return 0d;
    }

    private static double prefHeight(Node page, double width) {
        if (page instanceof Region region) {
            double prefHeight = region.prefHeight(width);
            if (Double.isFinite(prefHeight) && prefHeight > 0d) {
                return prefHeight;
            }
        }
        return 0d;
    }

    private static void addImagePage(PDDocument pdf, BufferedImage pageImage) throws IOException {
        addImagePage(pdf, pageImage, getSettings());
    }

    private static void addImagePage(PDDocument pdf, BufferedImage pageImage, CompanySettings cs) throws IOException {
        float imgWidth = pageImage.getWidth();
        float imgHeight = pageImage.getHeight();
        if (imgWidth <= 0 || imgHeight <= 0) {
            return;
        }
        float imgAspect = imgHeight / imgWidth;

        String paperSize = cs != null && cs.getPaperSize() != null ? cs.getPaperSize().trim() : "A4";

        if ("A5".equalsIgnoreCase(paperSize)) {
            // A5 Landscape (210mm wide x 148.5mm high = 595.28pt x 420.95pt)
            float targetW = PDRectangle.A4.getWidth();
            float targetH = PDRectangle.A4.getHeight() / 2.0f;
            PDPage page = new PDPage(new PDRectangle(targetW, targetH));
            pdf.addPage(page);

            float drawW = targetW;
            float drawH = drawW * imgAspect;
            if (drawH > targetH) {
                drawH = targetH;
                drawW = drawH / imgAspect;
            }
            float x = (targetW - drawW) / 2.0f;
            float y = targetH - drawH; // top-aligned
            try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                content.drawImage(LosslessFactory.createFromImage(pdf, pageImage), x, y, drawW, drawH);
            }
        } else {
            // Standard A4 Portrait (595.28pt x 841.89pt)
            float targetW = PDRectangle.A4.getWidth();
            float targetH = PDRectangle.A4.getHeight();
            PDPage page = new PDPage(PDRectangle.A4);
            pdf.addPage(page);

            // An A4 sheet aspect ratio is 841.89 / 595.28 = 1.414.
            // Half-A4 sheet (top half) aspect ratio is (841.89 / 2) / 595.28 = 0.707.
            // If the image aspect ratio is < 0.9, it is designed for half of an A4 sheet.
            if (imgAspect < 0.9f) {
                float halfPageH = targetH / 2.0f; // 420.9449 pt
                float drawW = targetW;
                float drawH = drawW * imgAspect;
                if (drawH > halfPageH) {
                    drawH = halfPageH;
                    drawW = drawH / imgAspect;
                }
                float x = (targetW - drawW) / 2.0f;
                // PDF coordinates: (0,0) is bottom-left, y=targetH is top-left.
                // To position on the top half of the A4 page:
                float y = targetH - drawH;
                try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                    content.drawImage(LosslessFactory.createFromImage(pdf, pageImage), x, y, drawW, drawH);
                }
            } else {
                // Full page document (like multi-row reports)
                float drawW = targetW;
                float drawH = drawW * imgAspect;
                if (drawH > targetH) {
                    drawH = targetH;
                    drawW = drawH / imgAspect;
                }
                float x = (targetW - drawW) / 2.0f;
                float y = targetH - drawH;
                try (PDPageContentStream content = new PDPageContentStream(pdf, page)) {
                    content.drawImage(LosslessFactory.createFromImage(pdf, pageImage), x, y, drawW, drawH);
                }
            }
        }
    }

    private static <T> T runOnFxThread(Callable<T> task) throws IOException {
        if (javafx.application.Platform.isFxApplicationThread()) {
            try {
                return task.call();
            } catch (IOException e) {
                throw e;
            } catch (RuntimeException e) {
                throw e;
            } catch (Exception e) {
                throw new IOException("JavaFX rendering failed.", e);
            }
        }

        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<T> result = new AtomicReference<>();
        AtomicReference<Throwable> failure = new AtomicReference<>();
        javafx.application.Platform.runLater(() -> {
            try {
                result.set(task.call());
            } catch (Throwable t) {
                failure.set(t);
            } finally {
                latch.countDown();
            }
        });

        try {
            latch.await();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while waiting for JavaFX rendering.", e);
        }

        Throwable error = failure.get();
        if (error == null) {
            return result.get();
        }
        if (error instanceof IOException ioException) {
            throw ioException;
        }
        if (error instanceof RuntimeException runtimeException) {
            throw runtimeException;
        }
        throw new IOException("JavaFX rendering failed.", error);
    }

    @FunctionalInterface
    private interface PreviewPagesSupplier {
        List<Node> build();
    }

    // ─── Helpers ──────────────────────────────────────────────────────────

    private static File choosePdfFile(String jobName) {
        if (isTestMode()) {
            return buildTempPdfFallback(jobName);
        }
        javafx.stage.FileChooser fc = new javafx.stage.FileChooser();
        fc.setTitle("Save " + jobName + " as PDF");
        fc.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF Files", "*.pdf"));
        fc.setInitialFileName(safeFileName(jobName, "Document") + ".pdf");
        return fc.showSaveDialog(null);
    }

    private static File buildTempPdfFallback(String jobName) {
        String sanitizedName = jobName.replaceAll("[^a-zA-Z0-9._-]", "_");
        return new File(System.getProperty("java.io.tmpdir"), sanitizedName + ".pdf");
    }

    private static File namedPdfFile(String documentNumber) {
        File file = new File(System.getProperty("java.io.tmpdir"), safeFileName(documentNumber, "Document") + ".pdf");
        if (file.exists() && !file.delete()) {
            log.warn("Could not replace existing PDF attachment {}", file);
        }
        return file;
    }

    private static String safeFileName(String value, String fallback) {
        String safe = value == null ? "" : value.trim().replaceAll("[^a-zA-Z0-9._-]", "_");
        return safe.isBlank() ? fallback : safe;
    }

    private static void complete(Consumer<Boolean> cb, boolean success) {
        if (cb != null) javafx.application.Platform.runLater(() -> cb.accept(success));
    }

    private static void deleteTmp(File f) {
        if (f != null) {
            TMP_DELETER.schedule(() -> {
                try {
                    Files.deleteIfExists(f.toPath());
                } catch (Exception ignored) {
                }
            }, 8, TimeUnit.SECONDS);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════
    //  Barcode Label Printing
    // ═══════════════════════════════════════════════════════════════════════

    public static void printBarcodes(com.saitech.pos.model.Item item, String barcodeText, String name, String priceStr, String batchNo, String expiryStr, String sizeColorStr, int copies, String labelSize) {
        CompanySettings cs = getSettings();
        com.saitech.pos.util.print.PdfExportRuntime.executeExport("Barcode_Print", () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("barcode_print_", ".pdf");
                generateBarcodePdf(item, barcodeText, name, priceStr, batchNo, expiryStr, sizeColorStr, copies, labelSize, tmp);
                sendToPrinter(tmp, cs, "Barcode_Labels_" + barcodeText);
            } catch (Exception e) {
                log.error("Barcode print failed", e);
            } finally {
                deleteTmp(tmp);
            }
        });
    }

    /**
     * Saves barcode labels using the same layout that the print action uses.
     * Thermal/label sizes are exported as one label per PDF page; A4 layouts
     * use the selected adhesive-sheet grid. Keeping this in the print gateway
     * prevents the save and print paths from drifting apart.
     */
    public static void generateBarcodeLabelsPdf(BulkPrintItem item, String labelSize, File outFile) throws IOException {
        if (labelSize != null && labelSize.startsWith("A4 Sheet")) {
            generateA4GridPdf(List.of(item), labelSize, outFile);
            return;
        }
        generateBarcodePdf(item.getItem(), item.getBarcode(), item.getName(), item.getPriceStr(),
                item.getBatchNo(), item.getExpiryStr(), item.getSizeColorStr(), item.getCopies(), labelSize, outFile);
    }

    /** Saves multiple thermal/label-size items as one PDF, one label per page. */
    public static void generateLabelSizePdf(List<BulkPrintItem> items, String labelSize, File outFile) throws IOException {
        if (items == null || items.isEmpty()) throw new IOException("No barcode labels to export");
        if (items.size() == 1) {
            generateBarcodeLabelsPdf(items.get(0), labelSize, outFile);
            return;
        }

        java.util.List<File> parts = new java.util.ArrayList<>();
        try {
            org.apache.pdfbox.multipdf.PDFMergerUtility merger = new org.apache.pdfbox.multipdf.PDFMergerUtility();
            for (BulkPrintItem item : items) {
                File part = File.createTempFile("barcode_labels_part_", ".pdf");
                parts.add(part);
                generateBarcodeLabelsPdf(item, labelSize, part);
                merger.addSource(part);
            }
            merger.setDestinationFileName(outFile.getAbsolutePath());
            merger.mergeDocuments(null);
        } finally {
            for (File part : parts) {
                try { Files.deleteIfExists(part.toPath()); } catch (IOException ignored) { }
            }
        }
    }

    /** Sends an A4 barcode sheet to the configured/selected operating-system printer. */
    public static void printA4Grid(List<BulkPrintItem> items, String layoutType) {
        CompanySettings cs = getSettings();
        com.saitech.pos.util.print.PdfExportRuntime.executeExport("Barcode_Print_A4", () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("barcode_a4_print_", ".pdf");
                generateA4GridPdf(items, layoutType, tmp);
                sendToPrinter(tmp, cs, "Barcode_A4_Labels");
            } catch (Exception e) {
                log.error("A4 barcode print failed", e);
                throw new RuntimeException("Could not print A4 barcode labels", e);
            } finally {
                deleteTmp(tmp);
            }
        });
    }

    private static void generateBarcodePdf(com.saitech.pos.model.Item item, String barcodeText, String name, String priceStr, String batchNo, String expiryStr, String sizeColorStr, int copies, String labelSize, File outFile) throws IOException {
        CompanySettings cs = getSettings();
        String shopName = (cs != null && cs.getBusinessName() != null) ? cs.getBusinessName().trim() : "";

        try (PDDocument doc = new PDDocument()) {
            float widthPoints = 141.73f; // 50mm
            float heightPoints = 70.86f; // 25mm
            boolean compactJewelleryTag = false;
            if ("38mm x 25mm".equalsIgnoreCase(labelSize)) {
                widthPoints = 107.71f;
            } else if ("Jewellery Rat-Tail (38mm x 15mm)".equalsIgnoreCase(labelSize)) {
                widthPoints = 107.71f;
                heightPoints = 42.52f;
                compactJewelleryTag = true;
            } else if ("Jewellery Tag (25mm x 15mm)".equalsIgnoreCase(labelSize)) {
                widthPoints = 70.87f;
                heightPoints = 42.52f;
                compactJewelleryTag = true;
            }

            String gs1Payload = Gs1BarcodeUtil.buildDataMatrixPayload(barcodeText, batchNo, expiryStr).orElse(null);
            boolean gs1 = gs1Payload != null;
            BufferedImage barcodeImage = gs1
                    ? generateGs1DataMatrixImage(gs1Payload, 120)
                    : generateBarcodeImage(barcodeText, 180, 36);
            org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject pdBarcodeImage = null;
            if (barcodeImage != null) {
                pdBarcodeImage = LosslessFactory.createFromImage(doc, barcodeImage);
            }

            for (int i = 0; i < copies; i++) {
                PDPage page = new PDPage(new PDRectangle(widthPoints, heightPoints));
                doc.addPage(page);

                try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                    // Start 3pt from top (tight medical/jewellery label margin)
                    float cursorY = heightPoints - 3f;

                    // 1. Business Name (top, 5pt bold, centered) — omitted on 15mm compact jewellery tags
                    if (!compactJewelleryTag && !shopName.isBlank()) {
                        String sn = shopName.length() > 26 ? shopName.substring(0, 24) + ".." : shopName;
                        content.beginText();
                        content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5f);
                        float snW = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(sn) / 1000f * 5f;
                        content.newLineAtOffset((widthPoints - snW) / 2f, cursorY);
                        content.showText(sn);
                        content.endText();
                        cursorY -= 5.5f;
                    }

                    // 2. Product Name (bold, centered; compact 5pt & truncated on 15mm jewellery tags)
                    String displayName = name != null ? name : "";
                    if (!displayName.isBlank()) {
                        int maxLen = compactJewelleryTag ? (widthPoints < 80f ? 12 : 18) : 22;
                        float fontSize = compactJewelleryTag ? 5f : 6.5f;
                        if (displayName.length() > maxLen) {
                            displayName = displayName.substring(0, Math.max(1, maxLen - 2)) + "..";
                        }
                        content.beginText();
                        content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, fontSize);
                        float nameWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(displayName) / 1000f * fontSize;
                        content.newLineAtOffset((widthPoints - nameWidth) / 2f, cursorY);
                        content.showText(displayName);
                        content.endText();
                        cursorY -= (fontSize + 0.5f);
                    }

                    // 3. Details (Batch/Expiry or Size/Color), 5.5pt
                    String details = "";
                    if (batchNo != null && !batchNo.isBlank()) {
                        details += "B: " + batchNo;
                        if (expiryStr != null && !expiryStr.isBlank()) {
                            details += "  E: " + expiryStr;
                        }
                    } else if (sizeColorStr != null && !sizeColorStr.isBlank()) {
                        details = sizeColorStr;
                    }
                    if (!details.isBlank()) {
                        content.beginText();
                        content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5.5f);
                        float dw = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(details) / 1000f * 5.5f;
                        content.newLineAtOffset((widthPoints - dw) / 2f, cursorY);
                        content.showText(details);
                        content.endText();
                        cursorY -= 5.5f;
                    }

                    // 4. Barcode image: fill all remaining space above the bottom text row.
                    // Bottom text sits at y=3.5pt, font height ≈5pt → top of bottom text ≈8.5pt.
                    // Leave 1pt gap below barcode → barcode bottom = 9.5pt.
                    float bottomRowTop = 8.5f; // top of bottom text band
                    if (pdBarcodeImage != null) {
                        float maxImgHeight = Math.max(8f, cursorY - bottomRowTop - 2f);
                        float imgHeight = gs1 ? Math.min(22f, maxImgHeight) : Math.min(maxImgHeight, maxImgHeight);
                        float imgWidth = gs1 ? Math.min(24f, widthPoints * 0.38f) : widthPoints * 0.88f;
                        float imgY = bottomRowTop + 1f; // pin barcode just above bottom text
                        content.drawImage(pdBarcodeImage, (widthPoints - imgWidth) / 2f, imgY, imgWidth, imgHeight);
                    }

                    // 5. Barcode digits + Price (bottom row, 5pt, one line)
                    content.beginText();
                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5f);
                    String bottomText = formatBarcodeBottomText(barcodeText, priceStr);
                    float bottomWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(bottomText) / 1000f * 5f;
                    content.newLineAtOffset((widthPoints - bottomWidth) / 2f, 3.5f);
                    content.showText(bottomText);
                    content.endText();
                }
            }
            doc.save(outFile);
        }
    }

    private static String formatBarcodeBottomText(String barcodeText, String priceStr) {
        String base = barcodeText != null ? barcodeText : "";
        if (priceStr == null || priceStr.isBlank()) {
            return base;
        }
        if (priceStr.contains("MRP:") || priceStr.contains("Sale:") || priceStr.contains("Price:")) {
            return base + "   " + priceStr;
        }
        return base + "   MRP: Rs." + priceStr;
    }

    private static BufferedImage generateBarcodeImage(String data, int width, int height) {
        if (data == null || data.isBlank()) {
            return null;
        }
        try {
            com.google.zxing.common.BitMatrix matrix = new com.google.zxing.MultiFormatWriter().encode(
                    data, com.google.zxing.BarcodeFormat.CODE_128, width, height);
            return com.google.zxing.client.j2se.MatrixToImageWriter.toBufferedImage(matrix);
        } catch (Exception e) {
            log.error("Failed to generate barcode image", e);
            return null;
        }
    }

    private static BufferedImage generateGs1DataMatrixImage(String elementString, int size) {
        if (elementString == null || elementString.isBlank()) return null;
        try {
            java.util.Map<com.google.zxing.EncodeHintType, Object> hints = new java.util.HashMap<>();
            hints.put(com.google.zxing.EncodeHintType.MARGIN, 1);
            hints.put(com.google.zxing.EncodeHintType.GS1_FORMAT, Boolean.TRUE);
            com.google.zxing.common.BitMatrix matrix = new com.google.zxing.MultiFormatWriter().encode(
                    elementString, com.google.zxing.BarcodeFormat.DATA_MATRIX, size, size, hints);
            return com.google.zxing.client.j2se.MatrixToImageWriter.toBufferedImage(matrix);
        } catch (Exception e) {
            log.error("Failed to generate GS1 DataMatrix", e);
            return null;
        }
    }

    public static class BulkPrintItem {
        private com.saitech.pos.model.Item item;
        private String barcode;
        private String name;
        private String priceStr;
        private String batchNo;
        private String expiryStr;
        private String sizeColorStr;
        private int copies;

        public BulkPrintItem(com.saitech.pos.model.Item item, String barcode, String name, String priceStr, String batchNo, String expiryStr, String sizeColorStr, int copies) {
            this.item = item;
            this.barcode = barcode;
            this.name = name;
            this.priceStr = priceStr;
            this.batchNo = batchNo;
            this.expiryStr = expiryStr;
            this.sizeColorStr = sizeColorStr;
            this.copies = copies;
        }

        public com.saitech.pos.model.Item getItem() { return item; }
        public String getBarcode() { return barcode; }
        public String getName() { return name; }
        public String getPriceStr() { return priceStr; }
        public String getBatchNo() { return batchNo; }
        public String getExpiryStr() { return expiryStr; }
        public String getSizeColorStr() { return sizeColorStr; }
        public int getCopies() { return copies; }
    }

    public static void printBulkBarcodes(List<BulkPrintItem> items, String labelSize) {
        CompanySettings cs = getSettings();
        com.saitech.pos.util.print.PdfExportRuntime.executeExport("Barcode_Print_Bulk", () -> {
            File tmp = null;
            try {
                tmp = File.createTempFile("barcode_bulk_print_", ".pdf");
                try (PDDocument doc = new PDDocument()) {
                    float widthPoints = 141.73f; // 50mm
                    float heightPoints = 70.86f; // 25mm
                    if ("38mm x 25mm".equalsIgnoreCase(labelSize)) {
                        widthPoints = 107.71f;
                    }

                    String shopName = (cs != null && cs.getBusinessName() != null) ? cs.getBusinessName().trim() : "";
                    for (BulkPrintItem pi : items) {
                        if (pi.getCopies() <= 0) continue;

                        String gs1Payload = Gs1BarcodeUtil.buildDataMatrixPayload(
                                pi.getBarcode(), pi.getBatchNo(), pi.getExpiryStr()).orElse(null);
                        boolean gs1 = gs1Payload != null;
                        BufferedImage barcodeImage = gs1
                                ? generateGs1DataMatrixImage(gs1Payload, 120)
                                : generateBarcodeImage(pi.getBarcode(), 180, 36);
                        org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject pdBarcodeImage = null;
                        if (barcodeImage != null) {
                            pdBarcodeImage = LosslessFactory.createFromImage(doc, barcodeImage);
                        }

                        for (int i = 0; i < pi.getCopies(); i++) {
                            PDPage page = new PDPage(new PDRectangle(widthPoints, heightPoints));
                            doc.addPage(page);

                            try (PDPageContentStream content = new PDPageContentStream(doc, page)) {
                                // 3pt top margin (medical standard)
                                float cursorY = heightPoints - 3f;

                                // 1. Business Name (top, small, centered)
                                if (!shopName.isBlank()) {
                                    String sn = shopName.length() > 26 ? shopName.substring(0, 24) + ".." : shopName;
                                    content.beginText();
                                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5f);
                                    float snW = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(sn) / 1000f * 5f;
                                    content.newLineAtOffset((widthPoints - snW) / 2f, cursorY);
                                    content.showText(sn);
                                    content.endText();
                                    cursorY -= 5.5f;
                                }

                                // 2. Product Name (bold, centered)
                                String displayName = pi.getName() != null ? pi.getName() : "";
                                if (!displayName.isBlank()) {
                                    if (displayName.length() > 22) displayName = displayName.substring(0, 20) + "..";
                                    content.beginText();
                                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 6.5f);
                                    float nameWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(displayName) / 1000f * 6.5f;
                                    content.newLineAtOffset((widthPoints - nameWidth) / 2f, cursorY);
                                    content.showText(displayName);
                                    content.endText();
                                    cursorY -= 6.5f;
                                }

                                // 3. Details (Batch/Expiry or Size/Color)
                                String details = "";
                                if (pi.getBatchNo() != null && !pi.getBatchNo().isBlank()) {
                                    details += "B: " + pi.getBatchNo();
                                    if (pi.getExpiryStr() != null && !pi.getExpiryStr().isBlank()) {
                                        details += "  E: " + pi.getExpiryStr();
                                    }
                                } else if (pi.getSizeColorStr() != null && !pi.getSizeColorStr().isBlank()) {
                                    details = pi.getSizeColorStr();
                                }
                                if (!details.isBlank()) {
                                    content.beginText();
                                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5.5f);
                                    if (details.length() > 26) details = details.substring(0, 24) + "..";
                                    float dw = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(details) / 1000f * 5.5f;
                                    content.newLineAtOffset((widthPoints - dw) / 2f, cursorY);
                                    content.showText(details);
                                    content.endText();
                                    cursorY -= 5.5f;
                                }

                                // 4. Barcode image: fill space above bottom text row
                                float bottomRowTop = 8.5f;
                                if (pdBarcodeImage != null) {
                                    float maxImgHeight = Math.max(8f, cursorY - bottomRowTop - 2f);
                                    float imgWidth = gs1 ? Math.min(24f, widthPoints * 0.38f) : widthPoints * 0.82f;
                                    float imgHeight = gs1 ? Math.min(22f, maxImgHeight) : Math.min(maxImgHeight, maxImgHeight);
                                    float imgY = bottomRowTop + 1f;
                                    content.drawImage(pdBarcodeImage, (widthPoints - imgWidth) / 2f, imgY, imgWidth, imgHeight);
                                }

                                // 5. Barcode digits + Price (bottom, one line)
                                content.beginText();
                                content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5f);
                                String bottomText = formatBarcodeBottomText(pi.getBarcode(), pi.getPriceStr());
                                float bottomWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(bottomText) / 1000f * 5f;
                                content.newLineAtOffset((widthPoints - bottomWidth) / 2f, 3.5f);
                                content.showText(bottomText);
                                content.endText();
                            }
                        }
                    }
                    doc.save(tmp);
                }
                sendToPrinter(tmp, cs, "Bulk_Barcode_Labels");
            } catch (Exception e) {
                log.error("Bulk Barcode print failed", e);
            } finally {
                deleteTmp(tmp);
            }
        });
    }

    public static void generateA4GridPdf(List<BulkPrintItem> printItems, String layoutType, File outFile) throws IOException {
        int cols = 3;
        int rows = 10;
        float topMargin = 36f;
        float bottomMargin = 36f;
        float leftMargin = 24f;
        float rightMargin = 24f;

        if (layoutType != null) {
            if (layoutType.contains("3x8") || layoutType.contains("24")) {
                cols = 3;
                rows = 8;
            } else if (layoutType.contains("3x10") || layoutType.contains("30")) {
                cols = 3;
                rows = 10;
            } else if (layoutType.contains("4x10") || layoutType.contains("40")) {
                cols = 4;
                rows = 10;
                leftMargin = 20f;
                rightMargin = 20f;
            } else if (layoutType.contains("4x12") || layoutType.contains("48")) {
                cols = 4;
                rows = 12;
                leftMargin = 20f;
                rightMargin = 20f;
            } else if (layoutType.contains("5x12") || layoutType.contains("60")) {
                cols = 5;
                rows = 12;
                leftMargin = 16f;
                rightMargin = 16f;
            }
        }

        float pageWidth = PDRectangle.A4.getWidth();
        float pageHeight = PDRectangle.A4.getHeight();
        float usableWidth = pageWidth - leftMargin - rightMargin;
        float usableHeight = pageHeight - topMargin - bottomMargin;
        float colWidth = usableWidth / cols;
        float rowHeight = usableHeight / rows;

        CompanySettings csA4 = getSettings();
        String shopName = (csA4 != null && csA4.getBusinessName() != null) ? csA4.getBusinessName().trim() : "";

        try (PDDocument doc = new PDDocument()) {
            PDPage page = null;
            PDPageContentStream content = null;
            
            // Cache generated barcode images to avoid regenerating for multiple copies
            java.util.Map<String, org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject> barcodeImages = new java.util.HashMap<>();

            int totalCellsPerPage = cols * rows;
            int cellIndex = 0;

            for (BulkPrintItem pi : printItems) {
                if (pi.getCopies() <= 0) continue;

                // Load or generate barcode image
                org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject pdBarcodeImage = null;
                String barcodeText = pi.getBarcode() != null ? pi.getBarcode() : "890000000000";
                String gs1Payload = Gs1BarcodeUtil.buildDataMatrixPayload(
                        barcodeText, pi.getBatchNo(), pi.getExpiryStr()).orElse(null);
                boolean gs1 = gs1Payload != null;
                String imageKey = gs1 ? gs1Payload : barcodeText;
                if (!barcodeImages.containsKey(imageKey)) {
                    BufferedImage barcodeImage = gs1
                            ? generateGs1DataMatrixImage(gs1Payload, 140)
                            : generateBarcodeImage(barcodeText, 200, 45);
                    if (barcodeImage != null) {
                        pdBarcodeImage = LosslessFactory.createFromImage(doc, barcodeImage);
                        barcodeImages.put(imageKey, pdBarcodeImage);
                    }
                } else {
                    pdBarcodeImage = barcodeImages.get(imageKey);
                }

                for (int copy = 0; copy < pi.getCopies(); copy++) {
                    int pageCellIndex = cellIndex % totalCellsPerPage;
                    if (pageCellIndex == 0) {
                        if (content != null) {
                            content.close();
                        }
                        page = new PDPage(PDRectangle.A4);
                        doc.addPage(page);
                        content = new PDPageContentStream(doc, page);
                    }

                    int r = pageCellIndex / cols;
                    int c = pageCellIndex % cols;

                    float cellX = leftMargin + c * colWidth;
                    float cellY = pageHeight - topMargin - (r + 1) * rowHeight;

                    // Light cut guides make dense A4 sheets practical to trim
                    // without wasting space inside each label.
                    content.setStrokingColor(215, 215, 215);
                    content.setLineWidth(0.3f);
                    content.addRect(cellX, cellY, colWidth, rowHeight);
                    content.stroke();

                    // Label padding
                    float padLeft = 5f;
                    float padRight = 5f;
                    float labelUsableWidth = colWidth - padLeft - padRight;

                    float labelCursorY = cellY + rowHeight - 9f;

                    // 0. Business Name (top of each label, small bold, centered)
                    if (!shopName.isBlank()) {
                        String sn = shopName;
                        float snMaxChars = labelUsableWidth / 3.3f;
                        if (sn.length() > snMaxChars) sn = sn.substring(0, Math.max(5, (int) snMaxChars - 2)) + "..";
                        content.beginText();
                        content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5.5f);
                        float snW = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(sn) / 1000f * 5.5f;
                        content.newLineAtOffset(cellX + (colWidth - snW) / 2f, labelCursorY);
                        content.showText(sn);
                        content.endText();
                        labelCursorY -= 7f;
                    }

                    // 1. Draw Name (Centered)
                    String name = pi.getName() != null ? pi.getName() : "";
                    if (!name.isBlank()) {
                        float maxChars = labelUsableWidth / 4.2f;
                        if (name.length() > maxChars) {
                            name = name.substring(0, Math.max(5, (int) maxChars - 3)) + "...";
                        }
                        content.beginText();
                        content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 7f);
                        float nameWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(name) / 1000f * 7f;
                        content.newLineAtOffset(cellX + (colWidth - nameWidth) / 2f, labelCursorY);
                        content.showText(name);
                        content.endText();
                        labelCursorY -= 8f;
                    }

                    // 2. Draw Details (Centered)
                    String details = "";
                    if (pi.getBatchNo() != null && !pi.getBatchNo().isBlank()) {
                        details += "B: " + pi.getBatchNo();
                        if (pi.getExpiryStr() != null && !pi.getExpiryStr().isBlank()) {
                            details += "  Exp: " + pi.getExpiryStr();
                        }
                    } else if (pi.getSizeColorStr() != null && !pi.getSizeColorStr().isBlank()) {
                        details = pi.getSizeColorStr();
                    }

                    if (!details.isEmpty()) {
                        float maxCharsD = labelUsableWidth / 3.6f;
                        if (details.length() > maxCharsD) {
                            details = details.substring(0, Math.max(5, (int) maxCharsD - 3)) + "...";
                        }
                        content.beginText();
                        content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 6f);
                        float detailsWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(details) / 1000f * 6f;
                        content.newLineAtOffset(cellX + (colWidth - detailsWidth) / 2f, labelCursorY);
                        content.showText(details);
                        content.endText();
                        labelCursorY -= 7f;
                    }

                    // 3. Draw Barcode Image directly below the text block.
                    if (pdBarcodeImage != null) {
                        float imgWidth = gs1
                                ? Math.min(25f, labelUsableWidth * 0.42f)
                                : labelUsableWidth * 0.92f;
                        float imgHeight = gs1 ? imgWidth : Math.min(21f, rowHeight * 0.32f);
                        float imgY = Math.max(cellY + 11f, labelCursorY - imgHeight - 1f);
                        content.drawImage(pdBarcodeImage, cellX + (colWidth - imgWidth) / 2f, imgY, imgWidth, imgHeight);
                    }

                    // 4. Draw Barcode text & Price (Centered, bottom of cell)
                    content.beginText();
                    content.setFont(org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD, 5.5f);
                    String bottomText = formatBarcodeBottomText(barcodeText, pi.getPriceStr());
                    float maxCharsB = labelUsableWidth / 3.3f;
                    if (bottomText.length() > maxCharsB) {
                        bottomText = bottomText.substring(0, Math.max(5, (int) maxCharsB - 3)) + "...";
                    }
                    float bottomWidth = org.apache.pdfbox.pdmodel.font.PDType1Font.HELVETICA_BOLD.getStringWidth(bottomText) / 1000f * 5.5f;
                    content.newLineAtOffset(cellX + (colWidth - bottomWidth) / 2f, cellY + 5f);
                    content.showText(bottomText);
                    content.endText();

                    cellIndex++;
                }
            }

            if (content != null) {
                content.close();
            }
            doc.save(outFile);
        }
    }
}
