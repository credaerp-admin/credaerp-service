cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/PurchaseOrderHistoryController.java
+++ src/main/java/com/saitech/pos/controller/PurchaseOrderHistoryController.java
@@ -204,6 +204,55 @@
         });
     }
 
+    @FXML
+    private void handlePrintPO() {
+        Shortage selected = orderTable.getSelectionModel().getSelectedItem();
+        if (selected == null) {
+            showAlert("Please select a PO row first.", Alert.AlertType.WARNING);
+            return;
+        }
+        String orderRef = selected.getOrderRef();
+        if (orderRef == null || orderRef.isEmpty()) {
+            showAlert("Selected item has no PO reference.", Alert.AlertType.WARNING);
+            return;
+        }
+        
+        List<Shortage> poItems = shortageDAO.getShortagesByOrderRef(orderRef);
+        com.saitech.pos.model.Vendor vendor = null;
+        if (selected.getVendorId() > 0) {
+            vendor = new com.saitech.pos.dao.VendorDAO().getVendorById(selected.getVendorId());
+        }
+        
+        String vendorName = vendor != null ? vendor.getName() : "Unknown Vendor";
+        String title = "Purchase Order: " + orderRef;
+        String desc = "Vendor: " + vendorName + "\nDate: " + selected.getOrderedAt();
+        
+        List<String> headers = List.of("Item Name", "Requested Qty", "Status");
+        List<List<String>> rows = new java.util.ArrayList<>();
+        for (Shortage s : poItems) {
+            rows.add(List.of(s.getItemName(), String.valueOf(Math.max(0, s.getRequestedQty() - s.getFulfilledQty())), s.getStatus()));
+        }
+        
+        com.saitech.pos.util.print.ReportPrintDocument reportDoc = new com.saitech.pos.util.print.ReportPrintDocument(
+            title, desc, "Procurement", "STANDARD", "", "", 
+            "Total Items: " + poItems.size(), 
+            com.saitech.pos.util.TenantContext.getCurrentUser(), java.time.LocalDateTime.now(), "", headers, rows
+        );
+        
+        com.saitech.pos.util.PrinterUtil.printReport(reportDoc, success -> {});
+    }
+
+    @FXML
+    private void handleRevertItem() {
+        Shortage selected = orderTable.getSelectionModel().getSelectedItem();
+        if (selected == null) {
+            showAlert("Please select an item to revert.", Alert.AlertType.WARNING);
+            return;
+        }
+        if (shortageDAO.revertShortageToPending(selected.getId())) {
+            showAlert("Item reverted to Pending Shortage successfully.", Alert.AlertType.INFORMATION);
+            loadOrdersAsync(currentPage);
+        } else {
+            showAlert("Failed to revert item.", Alert.AlertType.ERROR);
+        }
+    }
+
     @FXML
     private void handleReceiveAgainstPO() {
         Shortage selected = orderTable.getSelectionModel().getSelectedItem();
INNER
patch src/main/java/com/saitech/pos/controller/PurchaseOrderHistoryController.java < patch.diff
