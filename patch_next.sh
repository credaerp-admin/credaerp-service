cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/GstFilingController.java
+++ src/main/java/com/saitech/pos/controller/GstFilingController.java
@@ -316,6 +316,21 @@
         String p = periodSelector.getValue();
         if (p.length() >= 7) return p.substring(5, 7) + p.substring(0, 4);
         return p;
+    }
+
+    private String getNextPeriod(String current) {
+        if (current.endsWith("-Q1")) return current.substring(0,4) + "-Q2";
+        if (current.endsWith("-Q2")) return current.substring(0,4) + "-Q3";
+        if (current.endsWith("-Q3")) return current.substring(0,4) + "-Q4";
+        if (current.endsWith("-Q4")) return (Integer.parseInt(current.substring(0,4)) + 1) + "-Q1";
+        if (current.endsWith("-FY")) return (Integer.parseInt(current.substring(0,4)) + 1) + "-FY";
+        try {
+            java.time.YearMonth ym = java.time.YearMonth.parse(current);
+            return ym.plusMonths(1).toString();
+        } catch (Exception e) {
+            if (periodStart != null) return periodStart.plusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
+            return current;
+        }
     }
 
     private void setupValidationTable() {
@@ -1115,7 +1130,7 @@
                 BigDecimal excessItc = netLiability.compareTo(BigDecimal.ZERO) < 0 ? netLiability.abs()
                         : BigDecimal.ZERO;
 
-                String nextPeriod = periodStart.plusMonths(1).format(DateTimeFormatter.ofPattern("yyyy-MM"));
+                String nextPeriod = getNextPeriod(period);
 
                 // 3. Update Database Status & Save ARN
INNER
patch src/main/java/com/saitech/pos/controller/GstFilingController.java < patch.diff
