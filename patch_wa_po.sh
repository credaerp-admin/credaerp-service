cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/util/WhatsAppUtil.java
+++ src/main/java/com/saitech/pos/util/WhatsAppUtil.java
@@ -95,4 +95,59 @@
             logger.error("Failed to open WhatsApp web URL", e);
         }
     }
+
+    public static void sendPOViaWhatsApp(com.saitech.pos.util.print.ReportPrintDocument poDoc, com.saitech.pos.model.Vendor vendor, String orderRef) {
+        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
+        if (cs == null || !cs.isWhatsappEnabled()) {
+            return;
+        }
+        
+        if (vendor == null) return;
+        String phone = vendor.getPhone();
+        if (phone == null || phone.trim().isEmpty()) {
+            return;
+        }
+        
+        new Thread(() -> {
+            if (!isInternetAvailable()) {
+                logger.info("No internet connection, skipping WhatsApp PO integration");
+                return;
+            }
+            Platform.runLater(() -> processPOWhatsAppForward(poDoc, vendor, orderRef, phone));
+        }).start();
+    }
+    
+    private static void processPOWhatsAppForward(com.saitech.pos.util.print.ReportPrintDocument poDoc, com.saitech.pos.model.Vendor vendor, String orderRef, String phone) {
+        String cleanPhone = phone.replaceAll("[^0-9]", "");
+        if (cleanPhone.length() == 10) {
+            cleanPhone = "91" + cleanPhone;
+        }
+        
+        File pdfFile = PrinterUtil.generateReportPdfTempFile(poDoc);
+        if (pdfFile == null) return;
+        
+        Clipboard clipboard = Clipboard.getSystemClipboard();
+        ClipboardContent content = new ClipboardContent();
+        content.putFiles(List.of(pdfFile));
+        clipboard.setContent(content);
+        
+        try {
+            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
+            String businessName = (cs != null && cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()) ? cs.getPharmacyName() : "Our Store";
+            
+            String text = "Dear " + (vendor.getName() != null ? vendor.getName() : "Vendor") + 
+                          ",\n\nPlease find attached our Purchase Order (" + orderRef + ").\n\nRegards,\n" + businessName;
+            String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
+            
+            String url = "https://web.whatsapp.com/send?phone=" + cleanPhone + "&text=" + encodedText;
+            
+            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
+                Desktop.getDesktop().browse(new URI(url));
+                
+                Alert alert = new Alert(Alert.AlertType.INFORMATION);
+                alert.setTitle("WhatsApp Web Opened");
+                alert.setHeaderText("PO PDF Copied to Clipboard!");
+                alert.setContentText("The PO PDF has been copied to your clipboard.\n\nIn WhatsApp Web, simply press Cmd+V (or Ctrl+V) and click Send to forward the PO.");
+                alert.show();
+            }
+        } catch (Exception e) {
+            logger.error("Failed to open WhatsApp web URL for PO", e);
+        }
+    }
 }
INNER
patch src/main/java/com/saitech/pos/util/WhatsAppUtil.java < patch.diff
