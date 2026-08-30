cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/MainController.java
+++ src/main/java/com/saitech/pos/controller/MainController.java
@@ -19,6 +19,7 @@
 import com.saitech.pos.util.TenantContext;
 import com.saitech.pos.model.BusinessProfile;
+import com.saitech.pos.service.AutoUpdateService;
 import javafx.animation.Animation;
 import javafx.animation.KeyFrame;
@@ -73,6 +74,8 @@
     @FXML private ToggleButton trainingModeToggle;
     @FXML private Label trainingModeBadge;
+    @FXML private Button updateBtn;
 
     private boolean trainingModeActive = false;
@@ -87,6 +90,14 @@
 
     @Override
     public void initialize(URL url, ResourceBundle rb) {
+        AutoUpdateService.getInstance().downloadedUpdateProperty().addListener((obs, oldV, newV) -> {
+            if (newV != null) {
+                updateBtn.setVisible(true);
+                updateBtn.setManaged(true);
+            }
+        });
+        AutoUpdateService.getInstance().checkForUpdatesAsync();
+
         if (TenantContext.getOptionalTenantId() == null) {
             logger.warn("MainController initialized without a bound tenant. Re-binding...");
@@ -432,6 +443,11 @@
         }
     }
+
+    @FXML
+    private void handleApplyUpdate() {
+        AutoUpdateService.getInstance().applyUpdateAndRestart();
+    }
 
 }
INNER
patch src/main/java/com/saitech/pos/controller/MainController.java < patch.diff
