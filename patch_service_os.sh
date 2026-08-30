cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/service/AutoUpdateService.java
+++ src/main/java/com/saitech/pos/service/AutoUpdateService.java
@@ -62,7 +62,17 @@
                 if (response.statusCode() == 200) {
                     JsonNode root = mapper.readTree(response.body());
                     String latestVersion = root.path("version").asText();
-                    String downloadUrl = root.path("downloadUrl").asText();
+                    
+                    String osName = System.getProperty("os.name").toLowerCase();
+                    String osArch = System.getProperty("os.arch").toLowerCase();
+                    String downloadUrl;
+                    if (osName.contains("win")) {
+                        downloadUrl = root.path("downloadUrlWindows").asText(root.path("downloadUrl").asText());
+                    } else if (osArch.contains("aarch64") || osArch.contains("arm")) {
+                        downloadUrl = root.path("downloadUrlMacSilicon").asText();
+                    } else {
+                        downloadUrl = root.path("downloadUrlMacIntel").asText();
+                    }
 
                     if (downloadUrl != null && !downloadUrl.isEmpty() && isNewerVersion(Constants.APP_VERSION, latestVersion)) {
                         logger.info("New version {} found. Downloading from {}", latestVersion, downloadUrl);
@@ -102,7 +112,8 @@
             HttpResponse<InputStream> response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
             if (response.statusCode() == 200) {
-                File tempFile = new File(System.getProperty("java.io.tmpdir"), "CredaERP-Setup-" + version + ".exe");
+                String extension = urlStr.endsWith(".dmg") ? ".dmg" : ".exe";
+                File tempFile = new File(System.getProperty("java.io.tmpdir"), "CredaERP-Setup-" + version + extension);
                 try (InputStream is = response.body(); FileOutputStream fos = new FileOutputStream(tempFile)) {
                     is.transferTo(fos);
                 }
@@ -118,7 +129,13 @@
         if (installer != null && installer.exists()) {
             try {
                 logger.info("Launching installer: {}", installer.getAbsolutePath());
-                new ProcessBuilder("cmd", "/c", installer.getAbsolutePath()).start();
+                String osName = System.getProperty("os.name").toLowerCase();
+                if (osName.contains("win")) {
+                    new ProcessBuilder("cmd", "/c", installer.getAbsolutePath()).start();
+                } else {
+                    // Mac: open the DMG and tell the user to drag to Applications
+                    new ProcessBuilder("open", installer.getAbsolutePath()).start();
+                }
                 System.exit(0);
             } catch (Exception e) {
                 logger.error("Failed to launch installer", e);
             }
         }
INNER
patch src/main/java/com/saitech/pos/service/AutoUpdateService.java < patch.diff
