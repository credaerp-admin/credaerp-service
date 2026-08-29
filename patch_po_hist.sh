cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/PurchaseOrderHistoryController.java
+++ src/main/java/com/saitech/pos/controller/PurchaseOrderHistoryController.java
@@ -244,6 +244,47 @@
         com.saitech.pos.util.PrinterUtil.printReport(reportDoc, success -> {});
     }
 
+    @FXML
+    private void handleWhatsAppPO() {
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
+        if (vendor == null) {
+            showAlert("Vendor not found for this PO.", Alert.AlertType.WARNING);
+            return;
+        }
+        
+        String title = "Purchase Order: " + orderRef;
+        String desc = "Vendor: " + vendor.getName() + "\nDate: " + selected.getOrderedAt();
+        
+        List<String> headers = List.of("Item Name", "Requested Qty", "Status");
+        List<List<String>> rows = new java.util.ArrayList<>();
+        for (Shortage s : poItems) {
+            rows.add(List.of(s.getItemName(), String.valueOf(Math.max(0, s.getRequestedQty() - s.getFulfilledQty())), s.getStatus()));
+        }
+        
+        String currentUser = com.saitech.pos.util.SessionManager.getCurrentUser() != null ? com.saitech.pos.util.SessionManager.getCurrentUser().getUsername() : "System";
+        com.saitech.pos.util.print.ReportPrintDocument reportDoc = new com.saitech.pos.util.print.ReportPrintDocument(
+            title, desc, "Procurement", "STANDARD", "", "", 
+            "Total Items: " + poItems.size(), 
+            currentUser, java.time.LocalDateTime.now(), "", headers, rows
+        );
+        
+        com.saitech.pos.util.WhatsAppUtil.sendPOViaWhatsApp(reportDoc, vendor, orderRef);
+    }
+
     @FXML
     private void handleRevertItem() {
         Shortage selected = orderTable.getSelectionModel().getSelectedItem();
INNER
patch src/main/java/com/saitech/pos/controller/PurchaseOrderHistoryController.java < patch.diff
