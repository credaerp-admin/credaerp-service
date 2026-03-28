package com.saitech.pos.util;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.*;
import com.saitech.pos.util.print.PurchaseInvoicePrintLayout;
import com.saitech.pos.util.print.PurchaseReturnPrintLayout;
import com.saitech.pos.util.print.CustomerPaymentPrintLayout;
import com.saitech.pos.util.ExportStatusPopup;
import com.saitech.pos.util.print.ReportPrintDocument;
import com.saitech.pos.util.print.ReportPrintLayout;
import com.saitech.pos.util.print.ReportPdfExporter;
import com.saitech.pos.util.print.SaleCreditNotePrintLayout;
import com.saitech.pos.util.print.SaleInvoicePrintLayout;
import com.saitech.pos.util.print.PdfExportRuntime;
import com.saitech.pos.util.print.TransactionPdfExporter;
import com.saitech.pos.util.print.TransactionPrintDocument;
import javafx.print.Printer;
import javafx.print.PrinterJob;
import javafx.scene.Node;
import javafx.scene.text.Font;
import javafx.scene.text.Text;

import java.io.File;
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
        CompanySettings settings = getCompanySettings();
        if (settings == null) {
            settings = new CompanySettings();
        }
        TransactionPrintDocument document = SaleInvoicePrintLayout.document(invoice, settings);
        List<Node> pages = SaleInvoicePrintLayout.buildPages(invoice, settings);
        printStructuredDocument(pages, document, settings, "Sales Invoice", null);
    }

    /**
     * Prints a test page to verify printer settings
     */
    public static void printTestPage(String testContent, java.util.function.Consumer<Boolean> onComplete) {
        printTestPage(testContent, null, onComplete);
    }

    public static void printTestPage(String testContent, CompanySettings settingsOverride, java.util.function.Consumer<Boolean> onComplete) {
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

        printContent(sb.toString(), settingsOverride, onComplete);
    }

    /**
     * Prints a simple text message
     */
    public static void printMessage(String message, java.util.function.Consumer<Boolean> onComplete) {
        printContent(message, null, onComplete);
    }

    /**
     * Internal method to handle actual printing
     */
    private static void printContent(String content, CompanySettings settingsOverride, java.util.function.Consumer<Boolean> onComplete) {
        CompanySettings cs = settingsOverride != null ? settingsOverride : getCompanySettings();
        if (cs == null) {
            logger.error("Company settings are unavailable. Cannot print content.");
            if (onComplete != null) javafx.application.Platform.runLater(() -> onComplete.accept(false));
            return;
        }
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());
        
        if (printer == null) {
            logger.warn("No printer found on the system. Falling back to PDF export.");
            javafx.scene.text.Text printNode = new javafx.scene.text.Text(content);
            int fontSize = cs.getPrintFontSize() > 0 ? cs.getPrintFontSize() : 10;
            printNode.setFont(javafx.scene.text.Font.font("Monospaced", fontSize));
            exportToPdfFallback(List.of(printNode), "Text_Print", onComplete);
            return;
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

                AppExecutor.execute(() -> {
                    boolean success = job.printPage(printNode);
                    if (success) {
                        job.endJob();
                        logger.info("Print job completed successfully (Silent: " + cs.isSilentPrint() + ")");
                    } else {
                        logger.error("Failed to print job.");
                    }
                    if (onComplete != null) {
                        final boolean finalSuccess = success;
                        javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
                    }
                });
            } else {
                logger.debug("Print job cancelled by user or dialog.");
                if (onComplete != null) javafx.application.Platform.runLater(() -> onComplete.accept(false));
            }
        } else {
            logger.warn("Unable to create printer job. Falling back to PDF export.");
            javafx.scene.text.Text printNode = new javafx.scene.text.Text(content);
            int fontSize = cs.getPrintFontSize() > 0 ? cs.getPrintFontSize() : 10;
            printNode.setFont(javafx.scene.text.Font.font("Monospaced", fontSize));
            exportToPdfFallback(List.of(printNode), "Text_Print", onComplete);
        }
    }

    /**
     * Creates a printable node from invoice content (for print preview)
     */
    @SuppressWarnings("unchecked")
    public static Node createInvoiceContent(SaleInvoice invoice) {
        return SaleInvoicePrintLayout.build(invoice, getCompanySettings());
    }

    public static void printCreditNote(com.saitech.pos.model.SaleReturn sr, String customerName) {
        CompanySettings settings = getCompanySettings();
        if (settings == null) {
            settings = new CompanySettings();
        }
        TransactionPrintDocument document = SaleCreditNotePrintLayout.document(sr, customerName, settings);
        List<Node> pages = SaleCreditNotePrintLayout.buildPages(sr, customerName, settings);
        printStructuredDocument(pages, document, settings, "Credit Note", null);
    }

    @SuppressWarnings("unchecked")
    public static Node createCreditNoteContent(com.saitech.pos.model.SaleReturn sr, String customerName) {
        return SaleCreditNotePrintLayout.build(sr, customerName, getCompanySettings());
    }

    public static void printPurchaseInvoice(PurchaseInvoice invoice) {
        CompanySettings settings = getCompanySettings();
        if (settings == null) {
            settings = new CompanySettings();
        }
        TransactionPrintDocument document = PurchaseInvoicePrintLayout.document(invoice, settings);
        List<Node> pages = PurchaseInvoicePrintLayout.buildPages(invoice, settings);
        printStructuredDocument(pages, document, settings, "Purchase Invoice", null);
    }


    @SuppressWarnings("unchecked")
    public static Node createPurchaseInvoiceContent(PurchaseInvoice invoice) {
        return PurchaseInvoicePrintLayout.build(invoice, getCompanySettings());
    }

    public static void printPurchaseReturn(PurchaseReturn returnNote) {
        CompanySettings settings = getCompanySettings();
        if (settings == null) {
            settings = new CompanySettings();
        }
        TransactionPrintDocument document = PurchaseReturnPrintLayout.document(returnNote, settings);
        List<Node> pages = PurchaseReturnPrintLayout.buildPages(returnNote, settings);
        String jobName = returnNote != null && returnNote.isDebitNote() ? "Debit Note" : "Purchase Return";
        printStructuredDocument(pages, document, settings, jobName, null);
    }

    @SuppressWarnings("unchecked")
    public static Node createPurchaseReturnContent(PurchaseReturn sr) {
        return PurchaseReturnPrintLayout.build(sr, getCompanySettings());
    }

    public static void printCustomerPaymentReceipt(CustomerPayment payment, Customer customer, SaleInvoice invoice) {
        CompanySettings settings = getCompanySettings();
        if (settings == null) {
            settings = new CompanySettings();
        }
        TransactionPrintDocument document = CustomerPaymentPrintLayout.document(payment, customer, invoice, settings);
        List<Node> pages = CustomerPaymentPrintLayout.buildPages(payment, customer, invoice, settings);
        printStructuredDocument(pages, document, settings, "Customer Payment Receipt", null);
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

    public static void printReport(ReportPrintDocument document, java.util.function.Consumer<Boolean> onComplete) {
        if (document == null) {
            if (onComplete != null) javafx.application.Platform.runLater(() -> onComplete.accept(false));
            return;
        }
        String jobName = document.title() != null && !document.title().isBlank()
                ? document.title() + " Report"
                : "Operational Report";
        CompanySettings cs = getCompanySettings();
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());

        if (printer == null) {
            logger.warn("No printer found on the system for {}. Falling back to structured PDF export.", jobName);
            exportReportToPdfFallback(document, cs, jobName, onComplete);
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job == null) {
            logger.warn("Unable to create printer job for {}. Falling back to structured PDF export.", jobName);
            exportReportToPdfFallback(document, cs, jobName, onComplete);
            return;
        }

        boolean proceed = true;
        if (!cs.isSilentPrint()) {
            proceed = job.showPrintDialog(null);
        }

        if (!proceed) {
            logger.debug("{} print job cancelled.", jobName);
            if (onComplete != null) javafx.application.Platform.runLater(() -> onComplete.accept(false));
            return;
        }

        List<Node> pages = createReportPages(document);
        AppExecutor.execute(() -> {
            boolean success = true;
            for (Node node : pages) {
                success = job.printPage(node);
                if (!success) {
                    break;
                }
            }
            if (success) {
                job.endJob();
                logger.info("{} print job completed successfully.", jobName);
            } else {
                logger.error("Failed to print {}", jobName);
            }
            if (onComplete != null) {
                final boolean finalSuccess = success;
                javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
            }
        });
    }

    /**
     * Internal helper to print a visual node respecting silent mode settings
     */
    private static void printVisualNode(Node node, String jobName) {
        printVisualNodes(List.of(node), jobName, null);
    }

    private static void printVisualNode(Node node, String jobName, java.util.function.Consumer<Boolean> onComplete) {
        printVisualNodes(List.of(node), jobName, onComplete);
    }

    private static void printStructuredDocument(List<? extends Node> pages,
                                                TransactionPrintDocument document,
                                                CompanySettings settings,
                                                String jobName,
                                                java.util.function.Consumer<Boolean> onComplete) {
        Printer printer = findPrinterByName(settings.getDefaultPrinterName());
        if (printer == null) {
            logger.warn("No printer found on the system for {}. Falling back to structured PDF export.", jobName);
            exportTransactionToPdfFallback(document, settings, jobName, onComplete);
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job == null) {
            logger.warn("Unable to create printer job for {}. Falling back to structured PDF export.", jobName);
            exportTransactionToPdfFallback(document, settings, jobName, onComplete);
            return;
        }

        boolean proceed = true;
        if (!settings.isSilentPrint()) {
            proceed = job.showPrintDialog(null);
        }

        if (!proceed) {
            logger.debug("{} print job cancelled.", jobName);
            if (onComplete != null) javafx.application.Platform.runLater(() -> onComplete.accept(false));
            return;
        }

        AppExecutor.execute(() -> {
            boolean success = true;
            for (Node node : pages) {
                success = job.printPage(node);
                if (!success) {
                    break;
                }
            }
            if (success) {
                job.endJob();
                logger.info("{} print job completed successfully.", jobName);
            } else {
                logger.error("Failed to print {}", jobName);
            }
            if (onComplete != null) {
                final boolean finalSuccess = success;
                javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
            }
        });
    }

    private static void printVisualNodes(List<? extends Node> nodes, String jobName, java.util.function.Consumer<Boolean> onComplete) {
        CompanySettings cs = getCompanySettings();
        Printer printer = findPrinterByName(cs.getDefaultPrinterName());
        
        if (printer == null) {
            logger.warn("No printer found on the system for " + jobName + ". Falling back to PDF export.");
            exportToPdfFallback(nodes, jobName, onComplete);
            return;
        }

        PrinterJob job = PrinterJob.createPrinterJob(printer);
        if (job != null) {
            boolean proceed = true;
            if (!cs.isSilentPrint()) {
                proceed = job.showPrintDialog(null);
            }

            if (proceed) {
                AppExecutor.execute(() -> {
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
                    } else {
                        logger.error("Failed to print " + jobName);
                    }
                    if (onComplete != null) {
                        final boolean finalSuccess = success;
                        javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
                    }
                });
            } else {
                logger.debug(jobName + " print job cancelled.");
                if (onComplete != null) javafx.application.Platform.runLater(() -> onComplete.accept(false));
            }
        } else {
            logger.warn("Unable to create printer job. Falling back to PDF export.");
            exportToPdfFallback(nodes, jobName, onComplete);
        }
    }

    private static void exportReportToPdfFallback(ReportPrintDocument document,
                                                  CompanySettings settings,
                                                  String jobName,
                                                  java.util.function.Consumer<Boolean> onComplete) {
        javafx.application.Platform.runLater(() -> {
            File file = choosePdfFile(jobName);
            if (file == null) {
                if (onComplete != null) onComplete.accept(false);
                return;
            }

            ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                    "Preparing PDF",
                    "Saving " + jobName + " as a PDF. You can continue using the application.");
            PdfExportRuntime.executeExport(jobName, () -> {
                boolean success = false;
                try {
                    ReportPdfExporter.export(document, settings, file);
                    success = true;
                    logger.info("Successfully exported {} to searchable PDF: {}", jobName, file.getAbsolutePath());
                    javafx.application.Platform.runLater(() ->
                            status.success("PDF Saved", jobName + " was saved to " + file.getName()));
                } catch (Exception e) {
                    logger.error("Error creating report PDF fallback", e);
                    javafx.application.Platform.runLater(() ->
                            status.error("PDF Export Failed", "Could not save " + jobName + " as PDF."));
                } finally {
                    if (onComplete != null) {
                        final boolean finalSuccess = success;
                        javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
                    }
                }
            });
        });
    }

    private static void exportTransactionToPdfFallback(TransactionPrintDocument document,
                                                       CompanySettings settings,
                                                       String jobName,
                                                       java.util.function.Consumer<Boolean> onComplete) {
        javafx.application.Platform.runLater(() -> {
            File file = choosePdfFile(jobName);
            if (file == null) {
                if (onComplete != null) onComplete.accept(false);
                return;
            }

            ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                    "Preparing PDF",
                    "Saving " + jobName + " as a PDF. You can continue using the application.");
            PdfExportRuntime.executeExport(jobName, () -> {
                boolean success = false;
                try {
                    TransactionPdfExporter.export(document, settings, file);
                    success = true;
                    logger.info("Successfully exported {} to searchable PDF: {}", jobName, file.getAbsolutePath());
                    javafx.application.Platform.runLater(() ->
                            status.success("PDF Saved", jobName + " was saved to " + file.getName()));
                } catch (Exception e) {
                    logger.error("Error creating structured PDF fallback for {}", jobName, e);
                    javafx.application.Platform.runLater(() ->
                            status.error("PDF Export Failed", "Could not save " + jobName + " as PDF."));
                } finally {
                    if (onComplete != null) {
                        final boolean finalSuccess = success;
                        javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
                    }
                }
            });
        });
    }

    /**
     * Fallback method to generate a PDF when no physical printer is available.
     * Visual nodes are exported as high-resolution images fitted into A4 pages.
     */
    private static void exportToPdfFallback(List<? extends Node> nodes, String jobName, java.util.function.Consumer<Boolean> onComplete) {
        javafx.application.Platform.runLater(() -> {
            try {
                // 1. Snapshot all nodes to Images on the FX Thread
                List<javafx.scene.image.Image> images = new java.util.ArrayList<>();
                for (Node node : nodes) {
                    // Temporarily ensure node is laid out if it isn't in a scene
                    if (node.getScene() == null) {
                        javafx.scene.layout.StackPane wrapper = new javafx.scene.layout.StackPane(node);
                        wrapper.setStyle("-fx-background-color: white;");
                        new javafx.scene.Scene(wrapper, 820, javafx.scene.layout.Region.USE_COMPUTED_SIZE);
                        node.applyCss();
                        if (node instanceof javafx.scene.Parent) {
                            ((javafx.scene.Parent) node).layout();
                        }
                    }
                    javafx.scene.SnapshotParameters params = new javafx.scene.SnapshotParameters();
                    params.setFill(javafx.scene.paint.Color.WHITE);
                    params.setTransform(new javafx.scene.transform.Scale(2.5, 2.5));
                    javafx.scene.image.WritableImage snapshot = node.snapshot(params, null);
                    images.add(snapshot);
                }

                // 2. Prompt user for save location
                File file = choosePdfFile(jobName);
                if (file == null) {
                    if (onComplete != null) onComplete.accept(false);
                    return;
                }

                ExportStatusPopup.Handle status = ExportStatusPopup.showProgress(
                        "Preparing PDF",
                        "Saving " + jobName + " as a PDF. You can continue using the application.");
                // 3. Generate PDF in background thread
                PdfExportRuntime.executeExport(jobName, () -> {
                    boolean success = false;
                    try (org.apache.pdfbox.pdmodel.PDDocument document = new org.apache.pdfbox.pdmodel.PDDocument()) {
                        for (javafx.scene.image.Image fxImage : images) {
                            java.awt.image.BufferedImage bImage = javafx.embed.swing.SwingFXUtils.fromFXImage(fxImage, null);
                            if (bImage == null) continue;

                            org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject pdImage = 
                                org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory.createFromImage(document, bImage);

                            org.apache.pdfbox.pdmodel.common.PDRectangle pageRect = org.apache.pdfbox.pdmodel.common.PDRectangle.A4;
                            org.apache.pdfbox.pdmodel.PDPage page = new org.apache.pdfbox.pdmodel.PDPage(pageRect);
                            document.addPage(page);

                            try (org.apache.pdfbox.pdmodel.PDPageContentStream contentStream = 
                                 new org.apache.pdfbox.pdmodel.PDPageContentStream(document, page)) {
                                float margin = 24f;
                                float maxWidth = pageRect.getWidth() - (margin * 2);
                                float maxHeight = pageRect.getHeight() - (margin * 2);
                                float scale = Math.min(maxWidth / pdImage.getWidth(), maxHeight / pdImage.getHeight());
                                float drawWidth = pdImage.getWidth() * scale;
                                float drawHeight = pdImage.getHeight() * scale;
                                float drawX = (pageRect.getWidth() - drawWidth) / 2f;
                                float drawY = pageRect.getHeight() - margin - drawHeight;
                                contentStream.drawImage(pdImage, drawX, drawY, drawWidth, drawHeight);
                            }
                        }

                        document.save(file);
                        success = true;
                        logger.info("Successfully exported " + jobName + " to PDF: " + file.getAbsolutePath());

                        javafx.application.Platform.runLater(() -> {
                            status.success("PDF Saved", jobName + " was saved to " + file.getName());
                        });

                    } catch (Exception e) {
                        logger.error("Error creating fallback PDF", e);
                        javafx.application.Platform.runLater(() -> {
                            status.error("PDF Export Failed", "Could not save " + jobName + " as PDF.");
                        });
                    } finally {
                        if (onComplete != null) {
                            final boolean finalSuccess = success;
                            javafx.application.Platform.runLater(() -> onComplete.accept(finalSuccess));
                        }
                    }
                });

            } catch (Exception e) {
                logger.error("Error creating snapshots for PDF fallback", e);
                if (onComplete != null) onComplete.accept(false);
            }
        });
    }

    private static File choosePdfFile(String jobName) {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle("Save " + jobName + " as PDF");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("PDF Files", "*.pdf"));
        String defaultFileName = jobName.replaceAll("[^a-zA-Z0-9.-]", "_") + "_" + System.currentTimeMillis() + ".pdf";
        fileChooser.setInitialFileName(defaultFileName);
        return fileChooser.showSaveDialog(null);
    }

}
