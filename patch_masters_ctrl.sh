cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/MastersController.java
+++ src/main/java/com/saitech/pos/controller/MastersController.java
@@ -87,6 +87,13 @@
     }
 
     @FXML
+    private void handleCheckForUpdates() {
+        AlertUtil.showInfo("Checking for Updates", "ArogyaPOS is connecting to GitHub to find the latest release. Please wait...");
+        com.saitech.pos.service.AutoUpdateService.getInstance().checkForUpdates(true, null);
+    }
+
+    @FXML
     private void handleMedicineMaster() {
         if (!SessionManager.hasPermission("MASTER_MEDICINE")) {
             AlertUtil.showError("Access Denied", "You do not have permission to access Medicine Master.");
INNER
patch src/main/java/com/saitech/pos/controller/MastersController.java < patch.diff
