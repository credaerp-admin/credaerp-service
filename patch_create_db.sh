cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/util/PostgresManager.java
+++ src/main/java/com/saitech/pos/util/PostgresManager.java
@@ -8,6 +8,9 @@
 import java.nio.file.Path;
 import java.nio.file.Paths;
 import java.util.ArrayList;
+import java.sql.Connection;
+import java.sql.DriverManager;
+import java.sql.Statement;
 import java.util.List;
 import java.util.concurrent.atomic.AtomicBoolean;
 import java.util.concurrent.atomic.AtomicInteger;
@@ -124,6 +127,10 @@
             }
 
+            if (firstBoot) {
+                createPosDb(port);
+            }
+
             started.set(true);
             logger.info("PostgresManager: PostgreSQL is ready on port {}.", port);
 
@@ -361,4 +368,17 @@
     private static boolean isWindows() {
         return System.getProperty("os.name", "").toLowerCase().contains("win");
     }
+
+    private static void createPosDb(int port) {
+        logger.info("PostgresManager: Creating 'pos_db' database on first boot...");
+        String url = "jdbc:postgresql://127.0.0.1:" + port + "/postgres";
+        try (Connection conn = DriverManager.getConnection(url, "postgres", "");
+             Statement stmt = conn.createStatement()) {
+            stmt.executeUpdate("CREATE DATABASE pos_db");
+            logger.info("PostgresManager: 'pos_db' created successfully.");
+        } catch (Exception e) {
+            // Ignore if exists, but log if it fails
+            logger.warn("PostgresManager: Could not create 'pos_db' (might already exist): {}", e.getMessage());
+        }
+    }
 }
INNER
patch src/main/java/com/saitech/pos/util/PostgresManager.java < patch.diff
