package com.saitech.pos.util;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.AdvanceOrder;
import java.awt.Desktop;
import java.io.File;
import java.net.URI;
import java.net.URLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import javafx.application.Platform;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import java.util.Optional;

public class WhatsAppUtil {
    private static final Logger logger = LoggerFactory.getLogger(WhatsAppUtil.class);

    public static boolean isInternetAvailable() {
        try {
            URLConnection connection = new URL("https://web.whatsapp.com").openConnection();
            connection.setConnectTimeout(2000);
            connection.connect();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    public static void sendInvoiceViaWhatsApp(SaleInvoice invoice) {
        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (cs == null || !cs.isWhatsappEnabled()) {
            return;
        }

        String phone = invoice.getCustomerPhone();
        if (phone == null || phone.trim().isEmpty()) {
            return;
        }

        // Execute network check in background to not block UI
        new Thread(() -> {
            if (!isInternetAvailable()) {
                logger.info("No internet connection, skipping WhatsApp integration");
                return;
            }
            
            Platform.runLater(() -> processWhatsAppForward(invoice, phone));
        }).start();
    }

    public static void sendCreditNoteViaWhatsApp(SaleReturn creditNote, String customerName, String phone) {
        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (creditNote == null) {
            logger.warn("Skipping credit note WhatsApp delivery because credit note is missing");
            return;
        }
        if (cs == null || !cs.isWhatsappEnabled()) {
            logger.info("Skipping credit note WhatsApp delivery because WhatsApp is disabled in settings");
            return;
        }
        if (phone == null || phone.trim().isEmpty()) {
            logger.warn("Skipping credit note WhatsApp delivery for {} because customer phone is missing",
                    creditNote.getReturnNo());
            return;
        }

        new Thread(() -> {
            if (!isInternetAvailable()) {
                logger.info("No internet connection, skipping credit note WhatsApp integration");
                return;
            }
            Platform.runLater(() -> processCreditNoteWhatsAppForward(creditNote, customerName, phone));
        }, "credit-note-whatsapp").start();
    }

    public static void sendAdvanceOrderViaWhatsApp(AdvanceOrder order) {
        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (order == null || cs == null || !cs.isWhatsappEnabled()) {
            logger.info("Skipping advance order WhatsApp delivery because WhatsApp is disabled or order is missing");
            return;
        }
        String phone = order.getCustomerPhone();
        if (phone == null || phone.trim().isEmpty()) {
            logger.warn("Skipping advance order WhatsApp delivery for {} because customer phone is missing", order.getOrderNo());
            return;
        }
        new Thread(() -> {
            if (!isInternetAvailable()) {
                logger.info("No internet connection, skipping advance order WhatsApp integration");
                return;
            }
            Platform.runLater(() -> processAdvanceOrderWhatsAppForward(order, phone));
        }, "advance-order-whatsapp").start();
    }
    
    private static void processWhatsAppForward(SaleInvoice invoice, String phone) {
        String cleanPhone = normalizePhone(phone);
        if (cleanPhone == null) {
            logger.warn("Skipping invoice WhatsApp delivery because customer phone is invalid");
            return;
        }
        
        File pdfFile = PrinterUtil.generateInvoicePdfTempFile(invoice);
        if (pdfFile == null) {
            return;
        }
        
        try {
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            String businessName = "Us";
            if (cs != null) {
                businessName = (cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()) ? cs.getPharmacyName() : "Our Store";
            }
            String text = "Dear " + (invoice.getCustomerName() != null ? invoice.getCustomerName() : "Customer") + 
                          ",\n\nThank you for your purchase at *" + businessName + "*. Please find your invoice attached.\n\nTotal Amount: Rs. " + 
                          invoice.getNetAmount() + "\nInvoice No: " + invoice.getInvoiceNo() + "\n\nRegards,\n" + businessName;
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
            
            offerWhatsAppShare(pdfFile, cleanPhone, text, "Invoice " + invoice.getInvoiceNo());
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp web URL", e);
        }
    }

    private static void processCreditNoteWhatsAppForward(SaleReturn creditNote, String customerName, String phone) {
        String cleanPhone = normalizePhone(phone);
        if (cleanPhone == null) {
            logger.warn("Skipping credit note WhatsApp delivery because customer phone is invalid");
            return;
        }

        File pdfFile = PrinterUtil.generateCreditNotePdfTempFile(creditNote, customerName);
        if (pdfFile == null) {
            return;
        }

        try {
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                    ? cs.getPharmacyName() : "Our Store";
            String text = "Dear " + (customerName != null && !customerName.isBlank() ? customerName : "Customer")
                    + ",\n\nPlease find your credit note attached from *" + businessName + "*.\n\n"
                    + "Credit Note No: " + creditNote.getReturnNo() + "\n"
                    + "Credit Amount: Rs. " + creditNote.getNetAmount() + "\n\nRegards,\n" + businessName;
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
            offerWhatsAppShare(pdfFile, cleanPhone, text, "Credit Note " + creditNote.getReturnNo());
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp web URL for credit note", e);
        }
    }

    private static void processAdvanceOrderWhatsAppForward(AdvanceOrder order, String phone) {
        String cleanPhone = normalizePhone(phone);
        if (cleanPhone == null) {
            logger.warn("Skipping advance order WhatsApp delivery because customer phone is invalid");
            return;
        }

        File pdfFile = PrinterUtil.generateAdvanceOrderPdfTempFile(order);
        if (pdfFile == null) return;
        try {
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            String businessName = cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()
                    ? cs.getPharmacyName() : "Our Store";
            String text = "Dear " + (order.getCustomerName() != null && !order.getCustomerName().isBlank()
                    ? order.getCustomerName() : "Customer")
                    + ",\n\nPlease find your advance order receipt attached from *" + businessName + "*.\n\n"
                    + "Order No: " + order.getOrderNo() + "\n"
                    + "Amount Paid: Rs. " + order.getAdvanceAmountPaid() + "\n\nRegards,\n" + businessName;
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
            offerWhatsAppShare(pdfFile, cleanPhone, text, "Advance Order " + order.getOrderNo());
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp web URL for advance order", e);
        }
    }
    
    public static void sendPOViaWhatsApp(com.saitech.pos.util.print.ReportPrintDocument poDoc, com.saitech.pos.model.Vendor vendor, String orderRef) {
        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
        if (cs == null || !cs.isWhatsappEnabled()) {
            return;
        }
        
        if (vendor == null) return;
        String phone = vendor.getPhone();
        if (phone == null || phone.trim().isEmpty()) {
            return;
        }
        
        new Thread(() -> {
            if (!isInternetAvailable()) {
                logger.info("No internet connection, skipping WhatsApp PO integration");
                return;
            }
            Platform.runLater(() -> processPOWhatsAppForward(poDoc, vendor, orderRef, phone));
        }).start();
    }

    public static void sendPOViaWhatsApp(List<com.saitech.pos.model.Shortage> items,
                                         com.saitech.pos.model.Vendor vendor,
                                         String orderRef,
                                         String createdBy) {
        new Thread(() -> {
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            if (cs == null) {
                cs = new com.saitech.pos.dao.CompanySettingsDAO().loadSettings();
            }
            if (cs != null && !cs.isWhatsappEnabled()) {
                Platform.runLater(() -> AlertUtil.showWarning("WhatsApp Disabled",
                        "WhatsApp integration is disabled in Company Settings. Please enable it in Company Profile."));
                return;
            }
            if (vendor == null) {
                Platform.runLater(() -> AlertUtil.showWarning("Missing Vendor",
                        "No vendor is assigned to this Purchase Order."));
                return;
            }
            if (vendor.getPhone() == null || vendor.getPhone().trim().isEmpty()) {
                Platform.runLater(() -> AlertUtil.showWarning("Missing Phone Number",
                        "Vendor '" + vendor.getName() + "' does not have a phone number configured in Vendor Master."));
                return;
            }

            String cleanPhone = normalizePhone(vendor.getPhone());
            if (cleanPhone == null) {
                Platform.runLater(() -> AlertUtil.showWarning("Invalid Phone Number",
                        "Vendor '" + vendor.getName() + "' has an invalid WhatsApp phone number. "
                                + "The PO PDF can still be shared manually."));
                return;
            }

            File pdfFile = PrinterUtil.generatePurchaseOrderPdfTempFile(orderRef, items, vendor, createdBy);
            if (pdfFile == null) {
                Platform.runLater(() -> AlertUtil.showError("PDF Export Failed",
                        "Could not generate Purchase Order PDF for WhatsApp."));
                return;
            }

            final String phone = cleanPhone;
            final com.saitech.pos.model.CompanySettings finalSettings = cs;
            Platform.runLater(() -> {
                try {
                    String businessName = finalSettings != null
                            && finalSettings.getPharmacyName() != null
                            && !finalSettings.getPharmacyName().isBlank()
                            ? finalSettings.getPharmacyName() : "Our Store";
                    String text = "Dear " + (vendor.getName() != null ? vendor.getName() : "Vendor")
                            + ",\n\nPlease find attached our Purchase Order (" + orderRef + ").\n\nRegards,\n" + businessName;
                    offerWhatsAppShare(pdfFile, phone, text, "Purchase Order " + orderRef);
                } catch (Exception e) {
                    logger.error("Failed to prepare WhatsApp message for purchase order", e);
                    Alert alert = new Alert(Alert.AlertType.ERROR);
                    alert.setTitle("WhatsApp Error");
                    alert.setHeaderText(null);
                    alert.setContentText("Could not prepare WhatsApp message: " + e.getMessage());
                    alert.show();
                }
            });
        }, "po-whatsapp-thread").start();
    }
    
    private static void processPOWhatsAppForward(com.saitech.pos.util.print.ReportPrintDocument poDoc, com.saitech.pos.model.Vendor vendor, String orderRef, String phone) {
        String cleanPhone = normalizePhone(phone);
        if (cleanPhone == null) {
            logger.warn("Skipping purchase order WhatsApp delivery because vendor phone is invalid");
            return;
        }
        
        File pdfFile = PrinterUtil.generateReportPdfTempFile(poDoc);
        if (pdfFile == null) return;
        
        try {
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            String businessName = (cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()) ? cs.getPharmacyName() : "Our Store";
            
            String text = "Dear " + (vendor.getName() != null ? vendor.getName() : "Vendor") + 
                          ",\n\nPlease find attached our Purchase Order (" + orderRef + ").\n\nRegards,\n" + businessName;
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
            
            offerWhatsAppShare(pdfFile, cleanPhone, text, "Purchase Order " + orderRef);
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp web URL for PO", e);
        }
    }

    /** Normalize a local or international number to WhatsApp's country-code format. */
    static String normalizePhone(String phone) {
        if (phone == null || phone.isBlank()) {
            return null;
        }
        String digits = phone.replaceAll("[^0-9]", "");
        if (digits.length() == 10) {
            digits = "91" + digits;
        } else if (digits.length() == 11 && digits.startsWith("0")) {
            digits = "91" + digits.substring(1);
        }
        return digits.length() >= 11 && digits.length() <= 15 ? digits : null;
    }

    /**
     * WhatsApp Web cannot reliably tell a desktop application whether a number
     * is registered. Keep the document and message available and let the user
     * choose whether to open WhatsApp or use the fallback clipboard share.
     */
    private static void offerWhatsAppShare(File pdfFile, String cleanPhone,
                                            String message, String documentTitle) {
        copySharePayloadToClipboard(pdfFile, message);
        String encodedText = URLEncoder.encode(message, StandardCharsets.UTF_8)
                .replace("+", "%20");
        String url = "https://web.whatsapp.com/send?phone=" + cleanPhone + "&text=" + encodedText;

        ButtonType openWebButton = new ButtonType("WhatsApp Web", ButtonBar.ButtonData.OK_DONE);
        ButtonType openAppButton = new ButtonType("WhatsApp Desktop App", ButtonBar.ButtonData.OTHER);
        ButtonType copyButton = new ButtonType("Copy PDF + Message", ButtonBar.ButtonData.HELP);
        ButtonType cancelButton = new ButtonType("Cancel", ButtonBar.ButtonData.CANCEL_CLOSE);
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Share via WhatsApp");
        alert.setHeaderText(documentTitle);
        alert.setContentText("Choose how to share with " + cleanPhone + ":\n\n"
                + "• WhatsApp Web: Opens in browser\n"
                + "• WhatsApp Desktop App: Launches installed desktop app\n"
                + "• Copy PDF + Message: Ready in clipboard for manual paste\n\n"
                + "The PDF and message are already copied to your clipboard.");
        alert.getButtonTypes().setAll(openWebButton, openAppButton, copyButton, cancelButton);

        Optional<ButtonType> choice = alert.showAndWait();
        if (choice.isEmpty() || choice.get() == cancelButton) {
            return;
        }
        if (choice.get() == copyButton) {
            Alert copied = new Alert(Alert.AlertType.INFORMATION, "The PDF and message are ready in your clipboard.", ButtonType.OK);
            copied.setTitle("Share Ready");
            copied.setHeaderText(null);
            copied.showAndWait();
            return;
        }

        String targetUrl = (choice.get() == openAppButton)
                ? "whatsapp://send?phone=" + cleanPhone + "&text=" + encodedText
                : "https://web.whatsapp.com/send?phone=" + cleanPhone + "&text=" + encodedText;

        try {
            if (!openWhatsAppUrl(targetUrl)) {
                showBrowserFallback(targetUrl, documentTitle);
            }
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp URL for {}", documentTitle, e);
            showBrowserFallback(targetUrl, documentTitle);
        }
    }

    private static void copySharePayloadToClipboard(File pdfFile, String message) {
        try {
            ClipboardContent content = new ClipboardContent();
            content.putFiles(List.of(pdfFile));
            content.putString(message);
            Clipboard.getSystemClipboard().setContent(content);
        } catch (Exception e) {
            logger.warn("Could not copy WhatsApp share payload to clipboard: {}", e.getMessage());
        }
    }

    private static void showBrowserFallback(String url, String documentTitle) {
        Alert alert = new Alert(Alert.AlertType.WARNING,
                "Could not open WhatsApp automatically. The PDF and message are already copied.\n\n"
                        + "You can open a browser and use this link:\n" + url,
                ButtonType.OK);
        alert.setTitle("WhatsApp Unavailable");
        alert.setHeaderText(documentTitle);
        alert.showAndWait();
    }

    /** Reuses the active WhatsApp Web tab on macOS instead of opening a new tab per document. */
    private static boolean openWhatsAppUrl(String url) throws Exception {
        if (url.startsWith("whatsapp://")) {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                return true;
            }
        }
        if (System.getProperty("os.name", "").toLowerCase().contains("mac")) {
            String scriptUrl = url.replace("\\", "\\\\").replace("\"", "\\\"");
            String chromeScript = "tell application \"Google Chrome\"\n"
                    + "if (count of windows) = 0 then make new window\n"
                    + "set URL of active tab of front window to \"" + scriptUrl + "\"\n"
                    + "activate\nend tell";
            Process chrome = new ProcessBuilder("osascript", "-e", chromeScript).start();
            if (chrome.waitFor() == 0) return true;

            String safariScript = "tell application \"Safari\"\n"
                    + "if (count of windows) = 0 then make new document\n"
                    + "set URL of front document to \"" + scriptUrl + "\"\n"
                    + "activate\nend tell";
            Process safari = new ProcessBuilder("osascript", "-e", safariScript).start();
            if (safari.waitFor() == 0) return true;
        }

        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            Desktop.getDesktop().browse(new URI(url));
            return true;
        }
        return false;
    }
}
