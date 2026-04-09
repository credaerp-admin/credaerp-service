package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.util.SessionManager;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import com.saitech.pos.util.DatabaseUtil;
import java.io.File;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class StockEntryController {
    private static final Logger logger = LoggerFactory.getLogger(StockEntryController.class);

    @FXML
    private TextField itemSearchField;
    @FXML
    private TextField itemNameField;
    @FXML
    private TextField currentStockField;
    @FXML
    private TextField batchNoField;
    @FXML
    private DatePicker expiryDatePicker;
    @FXML
    private TextField quantityField;
    @FXML
    private TextField purchaseRateField;
    @FXML
    private TextField mrpField;
    @FXML
    private TextField sellingRateField;
    @FXML
    private Label fileNameLabel;
    @FXML
    private ProgressIndicator stockProgress;
    @FXML
    private Button addStockBtn; // Need this ID in FXML or handle by container
    @FXML
    private Button bulkImportBtn; // Need this ID in FXML or handle by container

    private ItemDAO itemDAO = new ItemDAO();
    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    private Item selectedItem;
    private File selectedFile;

    @FXML
    public void initialize() {
        expiryDatePicker.setValue(LocalDate.now().plusYears(1));
    }

    @FXML
    private void handleSearchItem() {
        String searchText = itemSearchField.getText().trim();
        if (searchText.isEmpty()) {
            showAlert("Search Required", "Please enter item name or barcode to search.");
            return;
        }

        clearSelectedItemDisplay();
        setUIBusy(true);
        javafx.concurrent.Task<Item> searchTask = new javafx.concurrent.Task<>() {
            private List<Item> matches = List.of();

            @Override
            protected Item call() throws Exception {
                // Try barcode first
                Item item = itemDAO.findByBarcode(searchText);
                if (item == null) {
                    // Search by name
                    matches = itemDAO.searchItems(searchText);
                    if (!matches.isEmpty()) {
                        if (matches.size() == 1) {
                            return matches.get(0);
                        } else {
                            // Needs to show dialog on UI thread later
                            return null; // Handle this case in succeeded
                        }
                    }
                }
                return item;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                Item item = getValue();
                if (item != null) {
                    selectItem(item);
                } else {
                    if (matches.isEmpty()) {
                        showAlert("Not Found", "No item found with the given search criteria.");
                    } else {
                        showItemSelectionDialog(matches);
                    }
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                showAlert("Error", "Failed to search for item.");
            }
        };
        AppExecutor.runTask(searchTask);
    }

    private void showItemSelectionDialog(List<Item> items) {
        ChoiceDialog<Item> dialog = new ChoiceDialog<>(items.get(0), items);
        dialog.setTitle("Select Item");
        dialog.setHeaderText("Multiple items found");
        dialog.setContentText("Choose the item:");

        Optional<Item> result = dialog.showAndWait();
        result.ifPresent(this::selectItem);
    }

    private void selectItem(Item item) {
        this.selectedItem = item;
        String barcode = item.getBarcode() != null && !item.getBarcode().isBlank()
                ? " (" + item.getBarcode() + ")"
                : "";
        itemNameField.setText(item.getName() + barcode);
        currentStockField.setText(String.valueOf(item.getCurrentStock()));

        // Auto-fill selling rate from item master
        if (item.getSellingRate() != null) {
            sellingRateField.setText(item.getSellingRate().toString());
        }
    }

    private void clearSelectedItemDisplay() {
        selectedItem = null;
        itemNameField.clear();
        currentStockField.clear();
    }

    @FXML
    private void handleAddToStock() {
        if (selectedItem == null) {
            showAlert("No Item Selected", "Please search and select an item first.");
            return;
        }

        // Validate inputs
        if (batchNoField.getText().trim().isEmpty()) {
            showAlert("Batch Required", "Please enter batch number.");
            return;
        }

        if (expiryDatePicker.getValue() == null) {
            showAlert("Expiry Required", "Please select expiry date.");
            return;
        }
        if (expiryDatePicker.getValue().isBefore(LocalDate.now())) {
            showAlert("Invalid Expiry", "Expiry date cannot be earlier than today for opening/manual inward entry.");
            return;
        }

        if (quantityField.getText().trim().isEmpty()) {
            showAlert("Quantity Required", "Please enter quantity.");
            return;
        }

        int quantity;
        try {
            quantity = Integer.parseInt(quantityField.getText().trim());
            if (quantity <= 0) throw new NumberFormatException();
        } catch (NumberFormatException e) {
            showAlert("Invalid Quantity", "Please enter a valid positive number.");
            return;
        }

        final BigDecimal purchaseRate;
        final BigDecimal mrp;
        final BigDecimal sellingRate;
        try {
            purchaseRate = parseRequiredPositiveAmount(purchaseRateField.getText(), "Purchase Rate");
            mrp = parseRequiredPositiveAmount(mrpField.getText(), "MRP");
            sellingRate = parseRequiredPositiveAmount(sellingRateField.getText(), "Selling Rate");
        } catch (IllegalArgumentException e) {
            showAlert("Validation Error", e.getMessage());
            return;
        }
        if (sellingRate.compareTo(mrp) > 0) {
            showAlert("Invalid Selling Rate", "Selling Rate cannot exceed MRP.");
            return;
        }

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

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue() > 0) {
                    showAlert("Success", "Opening stock saved successfully.\nReference No: " + invoice.getInvoiceNo());
                    clearForm();
                } else {
                    showAlert("Error", "Failed to add stock. Please try again.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                showAlert("Error", "Failed to add stock.");
            }
        };
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleChooseFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select Opening Stock / Import CSV File");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("CSV Files", "*.csv")
        );

        selectedFile = fileChooser.showOpenDialog(itemSearchField.getScene().getWindow());
        if (selectedFile != null) {
            fileNameLabel.setText(selectedFile.getName());
        }
    }

    @FXML
    private void handleBulkUpload() {
        if (selectedFile == null) {
            showAlert("No File Selected", "Please select a CSV file first.");
            return;
        }

        setUIBusy(true);
        javafx.concurrent.Task<String> bulkTask = new javafx.concurrent.Task<>() {
            @Override
            protected String call() throws Exception {
                int successCount = 0;
                int errorCount = 0;
                StringBuilder errors = new StringBuilder();

                try (Connection conn = DatabaseUtil.getConnection()) {
                    boolean previousAutoCommit = conn.getAutoCommit();
                    conn.setAutoCommit(false);
                    try {
                        try (java.io.BufferedReader br = new java.io.BufferedReader(new java.io.FileReader(selectedFile))) {
                            String line;
                            // Skip header if present
                            line = br.readLine();
                            if (line != null && line.toLowerCase().contains("item")) {
                                line = br.readLine(); // Read first data line
                            }

                            while (line != null) {
                                if (line.trim().isEmpty()) {
                                    line = br.readLine();
                                    continue;
                                }
                                try {
                                    String[] data = splitCsvLine(line);
                                    if (data.length >= 6) {
                                        // Parse CSV: ItemCode/Barcode, BatchNo, ExpiryDate, Quantity, PurchaseRate, MRP, SellingRate
                                        String itemCode = data[0].trim();
                                        String batchNo = data[1].trim();
                                        LocalDate expiryDate = LocalDate.parse(data[2].trim(), DateTimeFormatter.ofPattern("dd-MM-yyyy"));
                                        int quantity = Integer.parseInt(data[3].trim());
                                        BigDecimal purchaseRate = new BigDecimal(data[4].trim());
                                        BigDecimal mrp = new BigDecimal(data[5].trim());
                                        BigDecimal sellingRate = data.length > 6 ? new BigDecimal(data[6].trim()) : BigDecimal.ZERO;

                                        // Find item
                                        Item item = resolveBulkImportItem(
                                                itemCode,
                                                itemDAO.findByBarcode(itemCode),
                                                itemDAO.searchItems(itemCode)
                                        );

                                        if (item != null) {
                                            if (expiryDate.isBefore(LocalDate.now())) {
                                                throw new IllegalArgumentException("Expiry date cannot be in the past.");
                                            }
                                            if (purchaseRate.compareTo(BigDecimal.ZERO) <= 0) {
                                                throw new IllegalArgumentException("Purchase Rate must be greater than zero.");
                                            }
                                            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                                                throw new IllegalArgumentException("MRP must be greater than zero.");
                                            }
                                            if (sellingRate.compareTo(BigDecimal.ZERO) <= 0) {
                                                throw new IllegalArgumentException("Selling Rate must be greater than zero.");
                                            }
                                            if (sellingRate.compareTo(mrp) > 0) {
                                                throw new IllegalArgumentException("Selling Rate cannot exceed MRP.");
                                            }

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
                                                errors.append("Failed to save item: ").append(itemCode).append("\n");
                                            }
                                        } else {
                                            errorCount++;
                                            errors.append("Item not found with an exact barcode/name match: ").append(itemCode).append("\n");
                                        }
                                    }
                                } catch (Exception e) {
                                    errorCount++;
                                    errors.append("Error processing line: ").append(line).append(" - ").append(e.getMessage()).append("\n");
                                }
                                line = br.readLine();
                            }
                        }
                        conn.commit();
                    } catch (Exception e) {
                        try {
                            conn.rollback();
                        } catch (Exception ex) {
                            logger.error("Bulk upload rollback failed", ex);
                        }
                        logger.error("Bulk upload transaction failed", e);
                        throw e;
                    } finally {
                        try {
                            conn.setAutoCommit(previousAutoCommit);
                        } catch (Exception e) {
                            logger.warn("Could not restore auto-commit after bulk upload", e);
                        }
                    }
                } catch (Exception e) {
                    throw e;
                }

                String resultMsg = String.format("Bulk upload completed.\nSuccessful: %d\nFailed: %d", successCount, errorCount);
                if (errorCount > 0) {
                    resultMsg += "\n\nErrors:\n" + (errors.length() > 500 ? errors.substring(0, 500) + "..." : errors.toString());
                }
                return resultMsg;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                showAlert("Bulk Upload Result", getValue());
                fileNameLabel.setText("No file selected");
                selectedFile = null;
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                showAlert("Error", "Failed to process bulk upload file.");
            }
        };
        AppExecutor.runTask(bulkTask);
    }

    @FXML
    private void clearForm() {
        itemSearchField.clear();
        clearSelectedItemDisplay();
        batchNoField.clear();
        expiryDatePicker.setValue(LocalDate.now().plusYears(1));
        quantityField.clear();
        purchaseRateField.clear();
        mrpField.clear();
        sellingRateField.clear();
    }

    @FXML
    private void handleClose() {
        ((Stage) itemSearchField.getScene().getWindow()).close();
    }

    private void setUIBusy(boolean busy) {
        if (stockProgress != null) stockProgress.setVisible(busy);
        itemSearchField.setDisable(busy);
        batchNoField.setDisable(busy);
        quantityField.setDisable(busy);
        purchaseRateField.setDisable(busy);
        mrpField.setDisable(busy);
        sellingRateField.setDisable(busy);
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    static BigDecimal parseRequiredPositiveAmount(String text, String fieldName) {
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) <= 0) {
                throw new IllegalArgumentException(fieldName + " must be greater than zero.");
            }
            return value;
        } catch (Exception e) {
            throw new IllegalArgumentException(fieldName + " must be a valid number.");
        }
    }

    static Item resolveBulkImportItem(String itemCode, Item barcodeMatch, List<Item> searchResults) {
        if (barcodeMatch != null) {
            return barcodeMatch;
        }
        if (itemCode == null || itemCode.trim().isEmpty() || searchResults == null || searchResults.isEmpty()) {
            return null;
        }
        String normalizedCode = itemCode.trim();
        List<Item> exactMatches = searchResults.stream()
                .filter(item -> item != null && item.getName() != null)
                .filter(item -> item.getName().trim().equalsIgnoreCase(normalizedCode))
                .toList();
        return exactMatches.size() == 1 ? exactMatches.get(0) : null;
    }

    static String[] splitCsvLine(String line) {
        return line.split(",(?=(?:[^\"]*\"[^\"]*\")*[^\"]*$)", -1);
    }
}
