cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/GstFilingController.java
+++ src/main/java/com/saitech/pos/controller/GstFilingController.java
@@ -876,6 +876,26 @@
         });
     }
 
+    @FXML
+    private void handleAdjustItc() {
+        String period = periodSelector.getValue();
+        if (period == null || period.isEmpty()) return;
+        
+        TextInputDialog dialog = new TextInputDialog("0.00");
+        dialog.setTitle("Set Opening ITC");
+        dialog.setHeaderText("Opening ITC Balance for " + period);
+        dialog.setContentText("Enter opening ITC amount:");
+        
+        dialog.showAndWait().ifPresent(amountStr -> {
+            try {
+                java.math.BigDecimal amount = new java.math.BigDecimal(amountStr);
+                gstFilingPeriodDAO.setOpeningItc(period, amount);
+                loadPeriodData(period); // Reload to reflect changes
+            } catch (Exception e) {
+                AlertUtil.showError("Invalid Amount", "Please enter a valid number.");
+            }
+        });
+    }
+
     @FXML
     private void handleRunValidations() {
         if (periodStart == null)
INNER
patch src/main/java/com/saitech/pos/controller/GstFilingController.java < patch.diff
