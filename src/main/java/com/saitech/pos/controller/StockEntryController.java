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
import java.time.YearMonth;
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
    private TextField expiryField;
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
    private boolean itemSearchInternalUpdate = false;

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.STOCK_ADJUSTMENT)) return;
        expiryField.setText(formatExpiry(YearMonth.now().plusYears(1)));
        expiryField.setTextFormatter(new TextFormatter<>(change ->
                change.getControlNewText().matches("[0-9/]{0,5}") ? change : null));
        setupAutoCompletion();
    }

    private static class ItemSuggestion {
        Item item;
        String displayText;
        ItemSuggestion(Item item, String displayText) {
            this.item = item;
            this.displayText = displayText;
        }
        @Override
        public String toString() {
            return displayText;
        }
    }

    private void setupAutoCompletion() {
        itemSearchField.textProperty().addListener((obs, oldText, newText) -> {
            if (itemSearchInternalUpdate || selectedItem == null) return;
            if (!itemSearchField.isFocused()) return;
            if (newText == null || !newText.trim().equals(selectedItem.getName())) {
                selectedItem = null;
                clearSelectedItemDisplay();
            }
        });

        org.controlsfx.control.textfield.AutoCompletionBinding<ItemSuggestion> binding = org.controlsfx.control.textfield.TextFields
                .bindAutoCompletion(itemSearchField, param -> {
                    return itemDAO.searchItems(param.getUserText()).stream()
                            .map(item -> {
                                StringBuilder sb = new StringBuilder(item.getName());
                                if (item.getGenericName() != null && !item.getGenericName().trim().isEmpty()) {
                                    sb.append(" [").append(item.getGenericName().trim()).append("]");
                                }
                                return new ItemSuggestion(item, sb.toString());
                            })
                            .collect(java.util.stream.Collectors.toList());
                });

        binding.setOnAutoCompleted(event -> {
            ItemSuggestion suggestion = event.getCompletion();
            selectedItem = suggestion.item;
            itemSearchInternalUpdate = true;
            itemSearchField.setText(selectedItem.getName());
            itemSearchInternalUpdate = false;
            
            itemNameField.setText(selectedItem.getName());
            currentStockField.setText(String.valueOf(selectedItem.getCurrentStock()));
            purchaseRateField.setText(selectedItem.getPurchaseRate() != null ? selectedItem.getPurchaseRate().toString() : "0.00");
            mrpField.setText(selectedItem.getMrp() != null ? selectedItem.getMrp().toString() : "0.00");
            sellingRateField.setText(selectedItem.getSellingRate() != null ? selectedItem.getSellingRate().toString() : "0.00");
            batchNoField.requestFocus();
        });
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
        quantityField.setPromptText("Net Qty to add");

        // Auto-fill selling rate from item master
        if (item.getSellingRate() != null) {
            sellingRateField.setText(item.getSellingRate().toString());
        }
    }

    private void clearSelectedItemDisplay() {
        selectedItem = null;
        itemNameField.clear();
        currentStockField.clear();
        quantityField.setPromptText("Net Qty to add");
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

        final LocalDate expiryDate;
        try {
            expiryDate = parseExpiryMonthYear(expiryField.getText());
        } catch (IllegalArgumentException e) {
            showAlert("Invalid Expiry", e.getMessage());
            return;
        }
        if (expiryDate.isBefore(LocalDate.now())) {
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

        PurchaseItem purchaseItem = new PurchaseItem();
        purchaseItem.setItemId(selectedItem.getId());
        purchaseItem.setItemName(selectedItem.getName());
        purchaseItem.setBatchNo(batchNoField.getText().trim());
        purchaseItem.setExpiryDate(expiryDate);
        
        // The user entered the Net Quantity (pieces/tablets).
        // e.g. User enters 45 -> 45 net tablets (which is internally 3 strips of 15).
        BigDecimal packSize = selectedItem.getEffectivePackSize();
        purchaseItem.setQuantity(quantity);
        purchaseItem.setPackSize(packSize);
        purchaseItem.setUnitRatio(packSize);
        
        purchaseItem.setPurchaseRate(purchaseRate);
        purchaseItem.setMrp(mrp);
        
        // If packSize > 1, purchaseRate is per-pack, so financials are packCount * purchaseRate
        BigDecimal packCount = (packSize != null && packSize.compareTo(BigDecimal.ONE) > 0)
                ? new BigDecimal(quantity).divide(packSize, 4, java.math.RoundingMode.HALF_UP)
                : new BigDecimal(quantity);
        purchaseItem.setNetAmount(purchaseRate.multiply(packCount));
        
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
                            // Targeted SQL update to avoid wiping out the freshly imported stock!
                            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                                    "UPDATE item SET selling_rate = ? WHERE id = ? AND tenant_id = ?")) {
                                ps.setBigDecimal(1, sellingRate);
                                ps.setInt(2, selectedItem.getId());
                                ps.setInt(3, com.saitech.pos.util.TenantContext.getCurrentTenantId());
                                ps.executeUpdate();
                            }
                        }
                        conn.commit();
                        return 1;
                    } catch (Exception ex) {
                        conn.rollback();
                        throw ex;
                    }
                }
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue() > 0) {
                    com.saitech.pos.util.CacheManager.removeByPrefix("item_search_" + com.saitech.pos.util.TenantContext.getCurrentTenantId() + "_");
                    com.saitech.pos.util.CacheManager.remove("item_all_" + com.saitech.pos.util.TenantContext.getCurrentTenantId());
                    showAlert("Success", "Opening stock saved successfully.\n" );
                    clearForm();
                } else {
                    showAlert("Error", "Failed to add stock. Please try again.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                Throwable failure = getException();
                logger.error("Failed to add stock", failure);
                showAlert("Stock Entry Blocked", describeStockSaveFailure(failure));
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
                                        // CSV Column Layout (all after col 6 are optional):
                                        // 0:ItemCode  1:BatchNo  2:Expiry (MM/YY)  3:NetQty
                                        // 4:PurchaseRate  5:MRP  6:SellingRate
                                        // 7:ItemName  8:GenericName  9:HSNCode  10:GSTPercent
                                        // 11:PackSize  12:NetContent  13:Manufacturer
                                        // 14:Category  15:DrugSchedule  16:ReorderLevel  17:LooseSale
                                        String itemCode    = data[0].trim();
                                        String batchNo     = data[1].trim();
                                        LocalDate expiryDate = parseExpiryMonthYear(data[2].trim());
                                        int quantity       = Integer.parseInt(data[3].trim());
                                        BigDecimal purchaseRate = new BigDecimal(data[4].trim());
                                        BigDecimal mrp     = new BigDecimal(data[5].trim());
                                        BigDecimal sellingRate  = data.length > 6 && !data[6].trim().isEmpty() ? new BigDecimal(data[6].trim()) : mrp;
                                        // Auto-create fields (all optional)
                                        String itemName    = data.length > 7  && !data[7].trim().isEmpty()  ? data[7].trim()  : null;
                                        String genericName = data.length > 8  && !data[8].trim().isEmpty()  ? data[8].trim()  : null;
                                        String hsnCode     = data.length > 9  && !data[9].trim().isEmpty()  ? data[9].trim()  : null;
                                        BigDecimal gstPct  = data.length > 10 && !data[10].trim().isEmpty() ? new BigDecimal(data[10].trim()) : null;
                                        BigDecimal packSize= data.length > 11 && !data[11].trim().isEmpty() ? new BigDecimal(data[11].trim()) : BigDecimal.ONE;
                                        String netContent  = data.length > 12 && !data[12].trim().isEmpty() ? data[12].trim() : null;
                                        String manufacturer= data.length > 13 && !data[13].trim().isEmpty() ? data[13].trim() : null;
                                        String category    = data.length > 14 && !data[14].trim().isEmpty() ? data[14].trim() : null;
                                        String schedule    = data.length > 15 && !data[15].trim().isEmpty() ? data[15].trim() : null;
                                        int reorderLevel   = data.length > 16 && !data[16].trim().isEmpty() ? Integer.parseInt(data[16].trim()) : 0;
                                        boolean looseSale  = data.length > 17 && data[17].trim().equalsIgnoreCase("true");

                                        // Find existing item first
                                        Item item = resolveBulkImportItem(
                                                itemCode,
                                                itemDAO.findByBarcode(itemCode),
                                                itemDAO.searchItems(itemCode)
                                        );

                                        // ── AUTO-CREATE during migration ──────────────────────────────
                                        // If not found but ItemName column is provided, create a minimal
                                        // item master record on-the-fly so migration can proceed without
                                        // requiring 1000 items to be entered manually first.
                                        if (item == null && itemName != null && !itemName.isEmpty()) {
                                            Item newItem = new Item();
                                            newItem.setName(itemName);
                                            newItem.setBarcode(itemCode.length() > 3 ? itemCode : null);
                                            newItem.setGenericName(genericName);
                                            newItem.setMrp(mrp);
                                            newItem.setPurchaseRate(purchaseRate);
                                            newItem.setSellingRate(sellingRate.compareTo(BigDecimal.ZERO) > 0 ? sellingRate : mrp);
                                            newItem.setHsnCode(hsnCode);
                                            newItem.setPackSize(packSize);
                                            newItem.setRatio(packSize);         // ratio = packSize (tablets per strip)
                                            newItem.setNetContent(netContent);
                                            newItem.setCurrentStock(0);         // MigrationDAO will update this
                                            newItem.setReorderLevel(reorderLevel);
                                            newItem.setLooseSale(looseSale);
                                            if (gstPct != null) {
                                                int taxId = itemDAO.findTaxIdByPercent(gstPct);
                                                newItem.setTaxId(taxId);
                                            }
                                            if (manufacturer != null) {
                                                int mId = itemDAO.findOrCreateManufacturer(conn, manufacturer);
                                                newItem.setManufacturerId(mId);
                                            }
                                            if (category != null) {
                                                int cId = itemDAO.findOrCreateCategory(conn, category);
                                                newItem.setCategoryId(cId);
                                            }
                                            if (schedule != null) {
                                                int sId = itemDAO.findDrugScheduleId(conn, schedule);
                                                newItem.setDrugScheduleId(sId);
                                                newItem.setPrescriptionRequired(sId > 0);
                                            }
                                            if (itemDAO.saveItem(conn, newItem) && newItem.getId() > 0) {
                                                item = newItem;
                                                logger.info("Migration auto-created item '{}' (id={}, mfr={}, cat={}, schedule={})",
                                                        itemName, newItem.getId(), manufacturer, category, schedule);
                                            } else {
                                                errorCount++;
                                                errors.append("Could not auto-create item '").append(itemName).append("'\n");
                                                line = br.readLine();
                                                continue;
                                            }
                                        }
                                        // ─────────────────────────────────────────────────────────────

                                        if (item != null) {
                                            if (purchaseRate.compareTo(BigDecimal.ZERO) <= 0) {
                                                throw new IllegalArgumentException("Purchase Rate must be greater than zero.");
                                            }
                                            if (mrp.compareTo(BigDecimal.ZERO) <= 0) {
                                                throw new IllegalArgumentException("MRP must be greater than zero.");
                                            }

                                            com.saitech.pos.model.PurchaseItem pItem = new com.saitech.pos.model.PurchaseItem();
                                            pItem.setItemId(item.getId());
                                            pItem.setItemName(item.getName());
                                            pItem.setBatchNo(batchNo);
                                            pItem.setExpiryDate(expiryDate);
                                            pItem.setQuantity(quantity); // Number of strips/packs from CSV
                                            pItem.setUnitRatio(item.getEffectivePackSize()); // e.g. 15 tablets/strip
                                            pItem.setPackSize(item.getEffectivePackSize());
                                            pItem.setPurchaseRate(purchaseRate);
                                            pItem.setMrp(mrp);
                                            pItem.setNetAmount(purchaseRate.multiply(new BigDecimal(quantity)));

                                            com.saitech.pos.dao.MigrationDAO migrationDAO = new com.saitech.pos.dao.MigrationDAO();
                                            String uuid = "OPEN-IMP-" + System.currentTimeMillis() + "-" + successCount;
                                            if (migrationDAO.importOpeningStock(conn, uuid, java.util.List.of(pItem))) {
                                                if (sellingRate.compareTo(BigDecimal.ZERO) > 0 && sellingRate.compareTo(item.getSellingRate() != null ? item.getSellingRate() : BigDecimal.ZERO) != 0) {
                                                    try (java.sql.PreparedStatement psUpdateSelling = conn.prepareStatement("UPDATE item SET selling_rate = ? WHERE id = ?")) {
                                                        psUpdateSelling.setBigDecimal(1, sellingRate);
                                                        psUpdateSelling.setInt(2, item.getId());
                                                        psUpdateSelling.executeUpdate();
                                                    }
                                                }
                                                successCount++;
                                            } else {
                                                errorCount++;
                                                errors.append("Failed to save stock for: ").append(item.getName()).append("\n");
                                            }
                                        } else {
                                            errorCount++;
                                            errors.append("Item not found and ItemName column missing for: ").append(itemCode)
                                                  .append(" — add column 8 (ItemName) to auto-create during migration.\n");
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
        expiryField.setText(formatExpiry(YearMonth.now().plusYears(1)));
        quantityField.clear();
        purchaseRateField.clear();
        mrpField.clear();
        sellingRateField.clear();
    }

    static LocalDate parseExpiryMonthYear(String text) {
        if (text == null || !text.trim().matches("(?:0[1-9]|1[0-2])/[0-9]{2}")) {
            throw new IllegalArgumentException(
                    "Expiry must be entered in MM/YY format, for example 09/27.");
        }
        String[] parts = text.trim().split("/");
        return YearMonth.of(2000 + Integer.parseInt(parts[1]), Integer.parseInt(parts[0])).atEndOfMonth();
    }

    private static String formatExpiry(YearMonth month) {
        return String.format("%02d/%02d", month.getMonthValue(), month.getYear() % 100);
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

    private String describeStockSaveFailure(Throwable failure) {
        String message = null;
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                message = current.getMessage();
                if (message.contains("CLOSED_PERIOD_VIOLATION")) {
                    break;
                }
            }
            current = current.getCause();
        }

        if (message != null && message.contains("CLOSED_PERIOD_VIOLATION")) {
            java.util.regex.Matcher dayMatcher = java.util.regex.Pattern
                    .compile("Day\\s+(\\d{4}-\\d{2}-\\d{2})\\s+is already CLOSED")
                    .matcher(message);
            if (dayMatcher.find()) {
                return "Stock cannot be added because business day " + dayMatcher.group(1)
                        + " is already closed.\n\n"
                        + "Use an open business date or review the Day Closure screen before adding stock.";
            }
            return "Stock cannot be added because the selected transaction period is closed.\n\n"
                    + "Use an open business date or review the Day Closure screen.";
        }

        return "Failed to add stock. Please try again or contact an administrator if the problem continues.";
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
