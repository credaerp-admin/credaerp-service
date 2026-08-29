cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/CompanyProfileController.java
+++ src/main/java/com/saitech/pos/controller/CompanyProfileController.java
@@ -70,6 +70,8 @@
     private CheckBox showGstOnBillCheck;
     @FXML
     private CheckBox showLicenseOnBillCheck;
+    @FXML
+    private CheckBox whatsappEnabledCheck;
 
     @FXML
     private TitledPane pedSettingsPane;
@@ -200,6 +202,9 @@
         if (showLicenseOnBillCheck != null) {
             showLicenseOnBillCheck.setSelected(settings.isPrintLicense());
         }
+        if (whatsappEnabledCheck != null) {
+            whatsappEnabledCheck.setSelected(settings.isWhatsappEnabled());
+        }
 
         if (pedEnabledCheck != null) pedEnabledCheck.setSelected(settings.isPedEnabled());
         if (pedProviderCombo != null && settings.getPedProvider() != null) {
@@ -250,6 +255,7 @@
         if (footerMessageField != null) footerMessageField.setDisable(busy);
         if (showGstOnBillCheck != null) showGstOnBillCheck.setDisable(busy);
         if (showLicenseOnBillCheck != null) showLicenseOnBillCheck.setDisable(busy);
+        if (whatsappEnabledCheck != null) whatsappEnabledCheck.setDisable(busy);
         if (pedEnabledCheck != null) pedEnabledCheck.setDisable(busy);
         if (pedProviderCombo != null) pedProviderCombo.setDisable(busy);
         if (pedModeCombo != null) pedModeCombo.setDisable(busy);
@@ -377,6 +383,7 @@
         snapshot.setShowGstOnBill(showGstOnBillCheck != null && showGstOnBillCheck.isSelected());
         snapshot.setPrintLicense(showLicenseOnBillCheck != null && showLicenseOnBillCheck.isSelected());
         snapshot.setShowLicenseOnBill(showLicenseOnBillCheck != null && showLicenseOnBillCheck.isSelected());
+        snapshot.setWhatsappEnabled(whatsappEnabledCheck != null && whatsappEnabledCheck.isSelected());
 
         snapshot.setPedEnabled(pedEnabledCheck != null && pedEnabledCheck.isSelected());
         if (pedProviderCombo != null) snapshot.setPedProvider(pedProviderCombo.getValue());
INNER
patch src/main/java/com/saitech/pos/controller/CompanyProfileController.java < patch.diff
