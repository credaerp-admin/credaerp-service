cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/GstFilingController.java
+++ src/main/java/com/saitech/pos/controller/GstFilingController.java
@@ -95,6 +95,10 @@
     @FXML
     private Label netLiabilityLabel;
     @FXML
+    private Label openingItcLabel;
+    @FXML
+    private Button adjustItcBtn;
+    @FXML
     private Button fixIssuesBtn;
     @FXML
     private Button exportJsonBtn;
INNER
patch src/main/java/com/saitech/pos/controller/GstFilingController.java < patch.diff
