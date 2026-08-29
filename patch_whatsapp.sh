cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/util/WhatsAppUtil.java
+++ src/main/java/com/saitech/pos/util/WhatsAppUtil.java
@@ -32,6 +32,11 @@
     }
 
     public static void sendInvoiceViaWhatsApp(SaleInvoice invoice) {
+        com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
+        if (cs == null || !cs.isWhatsappEnabled()) {
+            return;
+        }
+
         String phone = invoice.getCustomerPhone();
         if (phone == null || phone.trim().isEmpty()) {
             return;
@@ -65,9 +70,14 @@
         clipboard.setContent(content);
         
         try {
+            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
+            String businessName = "Us";
+            if (cs != null) {
+                businessName = (cs.getLegalName() != null && !cs.getLegalName().isBlank()) ? cs.getLegalName() : (cs.getPharmacyName() != null ? cs.getPharmacyName() : "ArogyaPOS Store");
+            }
             String text = "Dear " + (invoice.getCustomerName() != null ? invoice.getCustomerName() : "Customer") + 
-                          ",\n\nThank you for your purchase. Please find your invoice attached.\n\nTotal Amount: Rs. " + 
-                          invoice.getNetAmount() + "\nInvoice No: " + invoice.getInvoiceNo();
+                          ",\n\nThank you for your purchase at *" + businessName + "*. Please find your invoice attached.\n\nTotal Amount: Rs. " + 
+                          invoice.getNetAmount() + "\nInvoice No: " + invoice.getInvoiceNo() + "\n\nRegards,\n" + businessName;
             String encodedText = URLEncoder.encode(text, StandardCharsets.UTF_8.toString()).replace("+", "%20");
             
             String url = "https://web.whatsapp.com/send?phone=" + cleanPhone + "&text=" + encodedText;
INNER
patch src/main/java/com/saitech/pos/util/WhatsAppUtil.java < patch.diff
