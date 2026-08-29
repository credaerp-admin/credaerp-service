cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/GstFilingController.java
+++ src/main/java/com/saitech/pos/controller/GstFilingController.java
@@ -255,21 +255,59 @@
 
     private void setupPeriodSelector() {
         List<String> periods = new ArrayList<>();
         YearMonth current = YearMonth.now();
+        
+        // 1. Monthly (last 12 months)
         for (int i = 0; i < 12; i++) {
             periods.add(current.minusMonths(i).toString());
         }
+        
+        // 2. Quarterly (last 4 quarters)
+        int year = current.getYear();
+        for (int i = 0; i < 4; i++) {
+            periods.add(year + "-Q1");
+            periods.add(year + "-Q2");
+            periods.add(year + "-Q3");
+            periods.add(year + "-Q4");
+            year--;
+        }
+        
+        // 3. Yearly (last 2 FY)
+        year = current.getYear();
+        periods.add(year + "-FY");
+        periods.add((year - 1) + "-FY");
+
         periodSelector.setItems(FXCollections.observableArrayList(periods));
+        
+        periodSelector.setConverter(new javafx.util.StringConverter<String>() {
+            @Override
+            public String toString(String object) {
+                if (object == null) return null;
+                if (object.endsWith("-Q1")) return object + " (Apr-Jun)";
+                if (object.endsWith("-Q2")) return object + " (Jul-Sep)";
+                if (object.endsWith("-Q3")) return object + " (Oct-Dec)";
+                if (object.endsWith("-Q4")) return object.substring(0,4) + "-Q4 (Jan-Mar)";
+                if (object.endsWith("-FY")) return "FY " + object.substring(0,4) + "-" + (Integer.parseInt(object.substring(0,4))+1);
+                return object;
+            }
+            @Override
+            public String fromString(String string) {
+                return string;
+            }
+        });
+
         periodSelector.valueProperty().addListener((obs, oldVal, newVal) -> {
             if (newVal != null) {
-                YearMonth ym = YearMonth.parse(newVal);
-                periodStart = ym.atDay(1);
-                periodEnd = ym.atEndOfMonth();
-                loadPeriodData(newVal);
+                updatePeriodDates(newVal);
+                if (periodStart != null && periodEnd != null) {
+                    loadPeriodData(newVal);
+                }
             }
         });
         // Select current month by default
         periodSelector.setValue(periods.get(0));
     }
+
+    private void updatePeriodDates(String newVal) {
+        if (newVal.endsWith("-Q1")) {
+            int y = Integer.parseInt(newVal.substring(0,4));
+            periodStart = LocalDate.of(y, 4, 1);
+            periodEnd = LocalDate.of(y, 6, 30);
+        } else if (newVal.endsWith("-Q2")) {
+            int y = Integer.parseInt(newVal.substring(0,4));
+            periodStart = LocalDate.of(y, 7, 1);
+            periodEnd = LocalDate.of(y, 9, 30);
+        } else if (newVal.endsWith("-Q3")) {
+            int y = Integer.parseInt(newVal.substring(0,4));
+            periodStart = LocalDate.of(y, 10, 1);
+            periodEnd = LocalDate.of(y, 12, 31);
+        } else if (newVal.endsWith("-Q4")) {
+            int y = Integer.parseInt(newVal.substring(0,4));
+            periodStart = LocalDate.of(y+1, 1, 1);
+            periodEnd = LocalDate.of(y+1, 3, 31);
+        } else if (newVal.endsWith("-FY")) {
+            int y = Integer.parseInt(newVal.substring(0,4));
+            periodStart = LocalDate.of(y, 4, 1);
+            periodEnd = LocalDate.of(y+1, 3, 31);
+        } else {
+            YearMonth ym = YearMonth.parse(newVal);
+            periodStart = ym.atDay(1);
+            periodEnd = ym.atEndOfMonth();
+        }
+    }
+
+    private String getFp() {
+        if (periodEnd != null) {
+            return periodEnd.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
+        }
+        return periodSelector.getValue().replace("-", "");
+    }
+
+    private String getFpLegacy() {
+        if (periodEnd != null) {
+            return periodEnd.format(java.time.format.DateTimeFormatter.ofPattern("MMyyyy"));
+        }
+        String p = periodSelector.getValue();
+        if (p.length() >= 7) return p.substring(5, 7) + p.substring(0, 4);
+        return p;
+    }
 
     private void setupValidationTable() {
@@ -384,8 +422,8 @@
             return;
         }
-        String fp = period.replace("-", ""); // YYYYMM (e.g., 202605)
-        String fpLegacy = period.substring(5, 7) + period.substring(0, 4); // MMYYYY (e.g., 052026)
+        String fp = getFp(); // YYYYMM (e.g., 202605)
+        String fpLegacy = getFpLegacy(); // MMYYYY (e.g., 052026)
 
         AppExecutor.execute(() -> {
@@ -416,7 +454,7 @@
         dialog.setContentText("Please enter the Application Reference Number (ARN):");
         dialog.showAndWait().ifPresent(arn -> {
             AppExecutor.execute(() -> {
-                String fp = period.replace("-", "");
+                String fp = getFp();
                 
                 gstFilingPeriodDAO.updateStatuses(period, "FILED", "FILED");
@@ -851,7 +889,7 @@
             return;
 
         String period = periodSelector.getValue();
-        String fp = period.replace("-", "");
+        String fp = getFp();
 
         AppExecutor.execute(() -> {
@@ -886,7 +924,7 @@
     private void handleUploadToGst() {
         if (periodStart == null) return;
         String period = periodSelector.getValue();
-        String fp = period.replace("-", "");
+        String fp = getFp();
 
         TextInputDialog dialog = new TextInputDialog();
@@ -954,7 +992,7 @@
             return;
 
         String period = periodSelector.getValue();
-        String fp = period.replace("-", "");
+        String fp = getFp();
 
         AppExecutor.execute(() -> {
@@ -1001,7 +1039,7 @@
     @FXML
     private void handleMarkFiled() {
         String period = periodSelector.getValue();
-        String fp = period.replace("-", "");
+        String fp = getFp();
 
         // 1. Prompt for ARN (Application Reference Number) - Audit Requirement
INNER
patch src/main/java/com/saitech/pos/controller/GstFilingController.java < patch.diff
