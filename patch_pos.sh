cat << 'INNER' > patch.diff
--- src/main/java/com/saitech/pos/controller/POSController.java
+++ src/main/java/com/saitech/pos/controller/POSController.java
@@ -3351,6 +3351,46 @@
         }
     }
 
+    private void handleNoSellableBatches(Item item, boolean isBarcodeScanner) {
+        List<ItemBatch> allBatches = itemDAO.getBatchesForItem(item.getId());
+        List<ItemBatch> physicalSellable = filterSellableBatches(allBatches, LocalDate.now());
+        
+        if (!physicalSellable.isEmpty()) {
+            com.saitech.pos.dao.UnblockResult result = advanceOrderDAO.findBlockingOrder(item.getId());
+            if (result != null && result.success) {
+                Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
+                alert.setTitle("Stock Blocked by Advance Order");
+                alert.setHeaderText("Qty already blocked in advance order");
+                alert.setContentText(String.format(
+                        "The stock for '%s' is blocked by Advance Order #%s (Customer: %s).\n\n" +
+                        "No payment has been made on this order yet.\n\n" +
+                        "Would you like to unblock this stock (which will mark the advance order item as out-of-stock and create a shortage ticket) and proceed with this POS sale?",
+                        item.getName(), result.orderNo, result.customerName));
+                        
+                Optional<ButtonType> opt = alert.showAndWait();
+                if (opt.isPresent() && opt.get() == ButtonType.OK) {
+                    if (advanceOrderDAO.unblockOrder(item.getId(), result.aoId, result.aoiId, result.unblockedQty)) {
+                        List<ItemBatch> newBatches = itemDAO.getBatchesForSale(item.getId(), activeAdvanceOrderId);
+                        List<ItemBatch> newSellable = filterSellableBatches(newBatches, LocalDate.now());
+                        if (!newSellable.isEmpty()) {
+                            if (newSellable.size() == 1) {
+                                addItemToBill(item, newSellable.get(0), null);
+                            } else {
+                                showBatchSelectionDialog(item, newSellable);
+                            }
+                        } else {
+                            showAlert("Error", "Could not resolve stock after unblocking.", Alert.AlertType.ERROR);
+                        }
+                    } else {
+                        showAlert("Error", "Failed to unblock order in database.", Alert.AlertType.ERROR);
+                    }
+                }
+                if (isBarcodeScanner) rearmBarcodeScanner(true);
+                return;
+            } else {
+                Alert alert = new Alert(Alert.AlertType.WARNING);
+                alert.setTitle("Stock Blocked");
+                alert.setHeaderText("Stock is completely blocked by paid Advance Orders.");
+                alert.setContentText("You cannot sell this item unless you fulfill or cancel the advance order.");
+                alert.showAndWait();
+                if (isBarcodeScanner) rearmBarcodeScanner(true);
+                return;
+            }
+        }
+        
+        if (allBatches.isEmpty() || physicalSellable.isEmpty()) {
+            showStockOutAlert(item);
+        } else {
+            showExpiredBatchUnavailableAlert(item);
+        }
+        if (isBarcodeScanner) rearmBarcodeScanner(true);
+    }
+
     private void showStockOutAlert(Item item) {
         Alert alert = new Alert(Alert.AlertType.WARNING);
INNER
patch src/main/java/com/saitech/pos/controller/POSController.java < patch.diff
