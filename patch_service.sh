cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/service/AutoUpdateService.java
+++ src/main/java/com/saitech/pos/service/AutoUpdateService.java
@@ -46,7 +46,7 @@
     }
 
-    public void checkForUpdatesAsync() {
+    public void checkForUpdatesAsync(boolean manual, Runnable onComplete) {
         AppExecutor.execute(() -> {
             try {
                 HttpRequest request = HttpRequest.newBuilder()
@@ -74,7 +74,13 @@
                         logger.info("New version {} found. Downloading from {}", latestVersion, downloadUrl);
                         downloadUpdate(latestVersion, downloadUrl);
                     } else {
                         logger.info("App is up to date (current: {}, remote: {})", Constants.APP_VERSION, latestVersion);
+                        if (manual) {
+                            Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showInfo("Up to date", "ArogyaPOS is already on the latest version."));
+                        }
                     }
+                    if (onComplete != null) Platform.runLater(onComplete);
                 } else {
+                    if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showError("Update Check Failed", "Server returned: " + response.statusCode()));
+                    if (onComplete != null) Platform.runLater(onComplete);
                 }
             } catch (Exception e) {
                 logger.warn("Failed to check for updates from GitHub: {}", e.getMessage());
+                if (manual) Platform.runLater(() -> com.saitech.pos.util.AlertUtil.showError("Update Check Failed", e.getMessage()));
+                if (onComplete != null) Platform.runLater(onComplete);
             }
         });
     }
INNER
patch src/main/java/com/saitech/pos/service/AutoUpdateService.java < patch.diff
