package com.saitech.pos.util;

import com.saitech.pos.model.SaleInvoice;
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
import javafx.scene.control.ButtonType;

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
    
    private static void processWhatsAppForward(SaleInvoice invoice, String phone) {
        String cleanPhone = phone.replaceAll("[^0-9]", "");
        if (cleanPhone.length() == 10) {
            cleanPhone = "91" + cleanPhone; // Default to India
        }
        
        File pdfFile = PrinterUtil.generateInvoicePdfTempFile(invoice);
        if (pdfFile == null) {
            return;
        }
        
        Clipboard clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putFiles(List.of(pdfFile));
        clipboard.setContent(content);
        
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
            
            String url = "https://web.whatsapp.com/send?phone=" + cleanPhone + "&text=" + encodedText;
            
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                
                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("WhatsApp Web Opened");
                alert.setHeaderText("PDF Invoice Copied to Clipboard!");
                alert.setContentText("The invoice PDF has been copied to your clipboard.\n\nIn WhatsApp Web, simply press Cmd+V (or Ctrl+V) and click Send to forward the invoice.");
                alert.show();
            }
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp web URL", e);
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
    
    private static void processPOWhatsAppForward(com.saitech.pos.util.print.ReportPrintDocument poDoc, com.saitech.pos.model.Vendor vendor, String orderRef, String phone) {
        String cleanPhone = phone.replaceAll("[^0-9]", "");
        if (cleanPhone.length() == 10) {
            cleanPhone = "91" + cleanPhone;
        }
        
        File pdfFile = PrinterUtil.generateReportPdfTempFile(poDoc);
        if (pdfFile == null) return;
        
        Clipboard clipboard = Clipboard.getSystemClipboard();
        ClipboardContent content = new ClipboardContent();
        content.putFiles(List.of(pdfFile));
        clipboard.setContent(content);
        
        try {
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            String businessName = (cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()) ? cs.getPharmacyName() : "Our Store";
            
            String text = "Dear " + (vendor.getName() != null ? vendor.getName() : "Vendor") + 
                          ",\n\nPlease find attached our Purchase Order (" + orderRef + ").\n\nRegards,\n" + businessName;
            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
            
            String url = "https://web.whatsapp.com/send?phone=" + cleanPhone + "&text=" + encodedText;
            
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
                Desktop.getDesktop().browse(new URI(url));
                
                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("WhatsApp Web Opened");
                alert.setHeaderText("PO PDF Copied to Clipboard!");
                alert.setContentText("The PO PDF has been copied to your clipboard.\n\nIn WhatsApp Web, simply press Cmd+V (or Ctrl+V) and click Send to forward the PO.");
                alert.show();
            }
        } catch (Exception e) {
            logger.error("Failed to open WhatsApp web URL for PO", e);
        }
    }
}
