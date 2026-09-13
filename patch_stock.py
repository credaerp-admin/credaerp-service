import re

with open('src/main/java/com/saitech/pos/controller/StockEntryController.java', 'r') as f:
    content = f.read()

# Replace the single item saving logic
old_single = """
        // Record opening/manual inward via the same batch/stock pipeline, but keep it distinct from vendor procurement.
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("OPEN-" + System.currentTimeMillis());
        invoice.setVendorId(0);
        invoice.setVendorName(null);
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setPaymentMode("Opening Stock");
        invoice.setPaymentStatus("Paid");
        invoice.setNotes("Opening stock entry / manual inward without vendor invoice");
        invoice.setCreatedBy(SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0);

        List<PurchaseItem> items = new ArrayList<>();
        PurchaseItem purchaseItem = new PurchaseItem();
        purchaseItem.setItemId(selectedItem.getId());
        purchaseItem.setItemName(selectedItem.getName());
        purchaseItem.setBatchNo(batchNoField.getText().trim());
        purchaseItem.setExpiryDate(expiryDatePicker.getValue());
        purchaseItem.setQuantity(quantity);
        purchaseItem.setPurchaseRate(purchaseRate);
        purchaseItem.setMrp(mrp);
        purchaseItem.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));
        items.add(purchaseItem);

        invoice.setItems(items);
        invoice.setTotalAmount(purchaseRate.multiply(new BigDecimal(quantity)));
        invoice.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));

        // Save to database
        setUIBusy(true);
        javafx.concurrent.Task<Integer> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Integer call() throws Exception {
                int invoiceId = purchaseDAO.savePurchase(invoice);
                if (invoiceId > 0 && sellingRate.compareTo(BigDecimal.ZERO) > 0) {
                    selectedItem.setSellingRate(sellingRate);
                    itemDAO.saveItem(selectedItem);
                }
                return invoiceId;
            }
"""
new_single = """
        PurchaseItem purchaseItem = new PurchaseItem();
        purchaseItem.setItemId(selectedItem.getId());
        purchaseItem.setItemName(selectedItem.getName());
        purchaseItem.setBatchNo(batchNoField.getText().trim());
        purchaseItem.setExpiryDate(expiryDatePicker.getValue());
        purchaseItem.setQuantity(quantity);
        purchaseItem.setPurchaseRate(purchaseRate);
        purchaseItem.setMrp(mrp);
        purchaseItem.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));
        
        List<PurchaseItem> items = new ArrayList<>();
        items.add(purchaseItem);

        // Save to database
        setUIBusy(true);
        javafx.concurrent.Task<Integer> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Integer call() throws Exception {
                try (java.sql.Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection()) {
                    conn.setAutoCommit(false);
                    try {
                        com.saitech.pos.dao.MigrationDAO migrationDAO = new com.saitech.pos.dao.MigrationDAO();
                        migrationDAO.importOpeningStock(conn, "OPEN-" + System.currentTimeMillis(), items);
                        if (sellingRate.compareTo(BigDecimal.ZERO) > 0) {
                            selectedItem.setSellingRate(sellingRate);
                            itemDAO.saveItem(conn, selectedItem);
                        }
                        conn.commit();
                        return 1;
                    } catch (Exception ex) {
                        conn.rollback();
                        throw ex;
                    }
                }
            }
"""

if old_single in content:
    content = content.replace(old_single, new_single)
else:
    print("Could not find old single item logic")

old_bulk = """
                                            // Create purchase invoice
                                            com.saitech.pos.model.PurchaseInvoice invoice = new com.saitech.pos.model.PurchaseInvoice();
                                            invoice.setInvoiceNo("OPEN-IMP-" + System.currentTimeMillis());
                                            invoice.setVendorId(0);
                                            invoice.setVendorName(null);
                                            invoice.setInvoiceDate(LocalDate.now());
                                            invoice.setPaymentMode("Opening Stock");
                                            invoice.setPaymentStatus("Paid");
                                            invoice.setNotes("Opening stock bulk import / manual inward without vendor invoice");

                                            com.saitech.pos.model.PurchaseItem pItem = new com.saitech.pos.model.PurchaseItem();
                                            pItem.setItemId(item.getId());
                                            pItem.setItemName(item.getName());
                                            pItem.setBatchNo(batchNo);
                                            pItem.setExpiryDate(expiryDate);
                                            pItem.setQuantity(quantity);
                                            pItem.setPurchaseRate(purchaseRate);
                                            pItem.setMrp(mrp);
                                            pItem.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));
                                            invoice.setItems(java.util.List.of(pItem));

                                            invoice.setTotalAmount(purchaseRate.multiply(new BigDecimal(quantity)));
                                            invoice.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));

                                            if (purchaseDAO.savePurchase(conn, invoice) > 0) {
                                                if (sellingRate.compareTo(BigDecimal.ZERO) > 0) {
                                                    item.setSellingRate(sellingRate);
                                                    itemDAO.saveItem(conn, item);
                                                }
                                                successCount++;
                                            } else {
                                                errorCount++;
                                                errors.append("Failed to save item: ").append(itemCode).append("\\n");
                                            }
"""
new_bulk = """
                                            com.saitech.pos.model.PurchaseItem pItem = new com.saitech.pos.model.PurchaseItem();
                                            pItem.setItemId(item.getId());
                                            pItem.setItemName(item.getName());
                                            pItem.setBatchNo(batchNo);
                                            pItem.setExpiryDate(expiryDate);
                                            pItem.setQuantity(quantity);
                                            pItem.setPurchaseRate(purchaseRate);
                                            pItem.setMrp(mrp);
                                            pItem.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));
                                            
                                            // Bulk logic: just accumulate items and save at once?
                                            // Currently this loop saves line by line, so we keep the exact line logic for now but use MigrationDAO.
                                            com.saitech.pos.dao.MigrationDAO migrationDAO = new com.saitech.pos.dao.MigrationDAO();
                                            String uuid = "OPEN-IMP-" + System.currentTimeMillis() + "-" + successCount;
                                            if (migrationDAO.importOpeningStock(conn, uuid, java.util.List.of(pItem))) {
                                                if (sellingRate.compareTo(BigDecimal.ZERO) > 0) {
                                                    item.setSellingRate(sellingRate);
                                                    itemDAO.saveItem(conn, item);
                                                }
                                                successCount++;
                                            } else {
                                                errorCount++;
                                                errors.append("Failed to save item: ").append(itemCode).append("\\n");
                                            }
"""

if old_bulk in content:
    content = content.replace(old_bulk, new_bulk)
else:
    print("Could not find old bulk logic")

with open('src/main/java/com/saitech/pos/controller/StockEntryController.java', 'w') as f:
    f.write(content)

