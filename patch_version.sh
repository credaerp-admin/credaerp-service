cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/service/AutoUpdateService.java
+++ src/main/java/com/saitech/pos/service/AutoUpdateService.java
@@ -131,8 +131,10 @@
 
     private boolean isNewerVersion(String current, String remote) {
         try {
-            String[] currParts = current.split("\\.");
-            String[] remParts = remote.split("\\.");
+            String cleanCurrent = current.replaceAll("[^0-9.]", "");
+            String cleanRemote = remote.replaceAll("[^0-9.]", "");
+            String[] currParts = cleanCurrent.split("\\.");
+            String[] remParts = cleanRemote.split("\\.");
             int length = Math.max(currParts.length, remParts.length);
             for (int i = 0; i < length; i++) {
                 int currVal = i < currParts.length && !currParts[i].isEmpty() ? Integer.parseInt(currParts[i]) : 0;
INNER
patch src/main/java/com/saitech/pos/service/AutoUpdateService.java < patch.diff
