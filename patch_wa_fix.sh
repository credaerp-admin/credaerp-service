cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/util/WhatsAppUtil.java
+++ src/main/java/com/saitech/pos/util/WhatsAppUtil.java
@@ -73,7 +73,7 @@
             com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
             String businessName = "Us";
             if (cs != null) {
-                businessName = (cs.getLegalName() != null && !cs.getLegalName().isBlank()) ? cs.getLegalName() : (cs.getPharmacyName() != null ? cs.getPharmacyName() : "ArogyaPOS Store");
+                businessName = (cs.getPharmacyName() != null && !cs.getPharmacyName().isBlank()) ? cs.getPharmacyName() : "Our Store";
             }
             String text = "Dear " + (invoice.getCustomerName() != null ? invoice.getCustomerName() : "Customer") + 
                           ",\n\nThank you for your purchase at *" + businessName + "*. Please find your invoice attached.\n\nTotal Amount: Rs. " + 
INNER
patch src/main/java/com/saitech/pos/util/WhatsAppUtil.java < patch.diff
