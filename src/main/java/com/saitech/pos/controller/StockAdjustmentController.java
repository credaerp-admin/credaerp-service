package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.SessionManager;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.controlsfx.control.textfield.TextFields;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

public class StockAdjustmentController {

    private static final Logger logger = LoggerFactory.getLogger(StockAdjustmentController.class);
    private static final int SEARCH_RESULT_LIMIT = 250;

    @FXML
    private TextField searchField;
    @FXML
    private TableView<AdjustmentItem> stockTable;
    @FXML
    private TableColumn<AdjustmentItem, String> itemNameCol;
    @FXML
    private TableColumn<AdjustmentItem, String> batchNoCol;
    @FXML
    private TableColumn<AdjustmentItem, String> expiryCol;
    @FXML
    private TableColumn<AdjustmentItem, String> systemStockCol;
    @FXML
    private TableColumn<AdjustmentItem, String> physicalStockCol;
    @FXML
    private TableColumn<AdjustmentItem, String> differenceCol;
    @FXML
    private TableColumn<AdjustmentItem, Void> actionCol;
    @FXML
    private TextField reasonField;
    @FXML
    private TextField referenceField;
    @FXML
    private ProgressIndicator adjustmentProgress;
    @FXML
    private Button saveBtn;

    private final ItemDAO itemDAO = new ItemDAO();
    private final ObservableList<AdjustmentItem> adjustmentList = FXCollections.observableArrayList();
    private final Map<String, AdjustmentItem> changedAdjustments = new HashMap<>();
    private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(250));
    private final AtomicLong loadRequestVersion = new AtomicLong();

    @FXML private javafx.scene.layout.VBox rootPane;

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.STOCK_ADJUSTMENT, rootPane)) return;
        setupTable();
        setupSearch();
        loadBatches();
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName()));
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();
        batchNoCol.setVisible(isPharmacy);
        expiryCol.setVisible(isPharmacy);

        batchNoCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getBatchNo()));

        expiryCol.setCellValueFactory(cellData -> {
            LocalDate date = cellData.getValue().getExpiryDate();
            return new SimpleStringProperty(date != null
                    ? date.format(DateTimeFormatter.ofPattern("MM/yy"))
                    : "");
        });

        systemStockCol.setCellValueFactory(new PropertyValueFactory<>("systemDisplay"));

        physicalStockCol.setCellValueFactory(new PropertyValueFactory<>("physicalInputDisplay"));
        physicalStockCol.setCellFactory(TextFieldTableCell.forTableColumn());
        physicalStockCol.setOnEditCommit(event -> {
            AdjustmentItem item = event.getRowValue();
            boolean valid = item.applyPhysicalStockInput(event.getNewValue());
            updateChangedAdjustment(item);
            stockTable.refresh();
            if (!valid) {
                showAlert("Invalid Stock", "Physical stock cannot be negative.");
            }
        });

        differenceCol.setCellValueFactory(new PropertyValueFactory<>("differenceDisplay"));

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button resetBtn = new Button("Reset");
            {
                resetBtn.setStyle("-fx-background-color: #3498db; -fx-text-fill: white; -fx-cursor: hand;");
                resetBtn.setOnAction(event -> {
                    AdjustmentItem item = getTableView().getItems().get(getIndex());
                    item.setPhysicalStock(item.getSystemStock());
                    updateChangedAdjustment(item);
                    stockTable.refresh();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : resetBtn);
            }
        });

        if (FeatureFlags.isVariantsEnabled()) {
            TableColumn<AdjustmentItem, String> variantCol = new TableColumn<>("Variant");
            variantCol.setCellValueFactory(cellData ->
                    new SimpleStringProperty(cellData.getValue().getVariantName()));
            variantCol.setPrefWidth(120);
            stockTable.getColumns().add(2, variantCol);
        }

        stockTable.setItems(adjustmentList);
        stockTable.setEditable(true);
    }

    private void setupSearch() {
        // Live table filter via debounce — fires 300ms after last keystroke
        searchDebounce.setOnFinished(event -> loadBatches());
        searchField.textProperty().addListener((obs, oldVal, newVal) -> searchDebounce.playFromStart());

        // ── Autocomplete dropdown (ControlsFX) ──────────────────────────────
        // Suggestion objects carry the real Item so we can set just the name
        // in the field without the [generic] suffix confusing the DB query.
        TextFields.bindAutoCompletion(searchField, param -> {
            String query = param.getUserText();
            if (query == null || query.trim().length() < 2) return java.util.Collections.emptyList();
            return itemDAO.searchItems(query.trim()).stream()
                    .map(item -> new ItemNameSuggestion(
                            item.getName(),
                            item.getGenericName()))
                    .collect(java.util.stream.Collectors.toList());
        }).setOnAutoCompleted(event -> {
            if (event.getCompletion() instanceof ItemNameSuggestion suggestion) {
                // Put only the plain item name in the field so loadBatches can match it
                searchField.setText(suggestion.name);
                searchDebounce.stop();
                loadBatches();
            }
        });
        // NOTE: do NOT set searchField.setOnAction — ControlsFX fires it
        // internally when completing a suggestion, which caused 1-letter
        // enter-simulation. The debounce listener above handles live search;
        // Enter key is handled naturally by the debounce firing.
    }

    /** Lightweight suggestion holder for the autocomplete popup. */
    private static final class ItemNameSuggestion {
        final String name;
        final String generic;
        ItemNameSuggestion(String name, String generic) {
            this.name = name != null ? name : "";
            this.generic = generic;
        }
        @Override public String toString() {
            if (generic != null && !generic.isBlank()) {
                return name + " [" + generic.trim() + "]";
            }
            return name;
        }
    }


    private void loadBatches() {
        String query = searchField.getText() != null ? searchField.getText().trim() : "";
        long requestVersion = loadRequestVersion.incrementAndGet();

        stockTable.setPlaceholder(new Label(query.isEmpty()
                ? "Loading stock batches..."
                : "Searching stock batches..."));
        setUIBusy(true);

        Task<List<AdjustmentItem>> loadTask = new Task<>() {
            @Override
            protected List<AdjustmentItem> call() {
                return itemDAO.getBatchesForAdjustment(query, SEARCH_RESULT_LIMIT);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != loadRequestVersion.get()) {
                    setUIBusy(false);
                    return;
                }

                setUIBusy(false);
                List<AdjustmentItem> items = getValue();
                adjustmentList.clear();
                for (AdjustmentItem item : items) {
                    applyChangedAdjustment(item);
                    adjustmentList.add(item);
                }

                if (items.isEmpty()) {
                    stockTable.setPlaceholder(new Label(query.isEmpty()
                            ? "No batches found for adjustment."
                            : "No matching batches found."));
                } else if (query.isEmpty() && items.size() >= SEARCH_RESULT_LIMIT) {
                    stockTable.setPlaceholder(new Label(
                            "Showing the first " + SEARCH_RESULT_LIMIT + " batches. Search by item or batch to narrow results."));
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != loadRequestVersion.get()) {
                    setUIBusy(false);
                    return;
                }

                setUIBusy(false);
                logger.error("Failed to load batches for adjustment", getException());
                stockTable.setPlaceholder(new Label("Error loading data."));
            }
        };

        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleSearch() {
        searchDebounce.stop();
        loadBatches();
    }

    @FXML
    private void handleRefresh() {
        searchDebounce.stop();
        searchField.clear();
        loadBatches();
    }

    @FXML
    private void handleSaveAdjustments() {
        List<AdjustmentItem> changedItems = new ArrayList<>(changedAdjustments.values());
        for (AdjustmentItem item : changedItems) {
            if (item.getPhysicalStock() < 0) {
                showAlert("Invalid Stock", "Physical stock cannot be negative.");
                return;
            }
        }

        if (changedItems.isEmpty()) {
            showAlert("No Changes", "No adjustments were made.");
            return;
        }

        if (reasonField.getText().trim().isEmpty()) {
            showAlert("Reason Required", "Please enter a reason for the adjustment.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Adjustment");
        confirm.setHeaderText("Save Stock Adjustments");
        confirm.setContentText("Are you sure you want to save these adjustments?\n\n" +
                "This will update the stock quantities in the database.");

        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }

        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        String reason = reasonField.getText().trim();
        String reference = referenceField.getText().trim();

        setUIBusy(true);

        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return itemDAO.saveStockAdjustments(changedItems, reason, reference, userId);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue()) {
                    changedAdjustments.clear();
                    showAlert("Success", "Adjustments saved successfully!\n" + changedItems.size() + " items adjusted.");
                    loadBatches();
                    reasonField.clear();
                    referenceField.clear();
                } else {
                    showAlert("Error", "Failed to save adjustments. Please check logs.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error saving stock adjustments", getException());
                showAlert("Error", "An unexpected error occurred: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(saveTask);
    }

    private void setUIBusy(boolean busy) {
        if (adjustmentProgress != null) adjustmentProgress.setVisible(busy);
        if (saveBtn != null) saveBtn.setDisable(busy);
        // searchField intentionally NOT disabled during busy — disabling it
        // causes JavaFX to drop keyboard focus after every debounced search,
        // making the user re-click the field after each keystroke.
        if (stockTable != null) stockTable.setDisable(busy);
        reasonField.setDisable(busy);
        referenceField.setDisable(busy);
    }

    @FXML
    private void handleClose() {
        if (!changedAdjustments.isEmpty()) {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Unsaved Changes");
            confirm.setHeaderText("You have unsaved adjustments");
            confirm.setContentText("Are you sure you want to exit without saving?");

            Optional<ButtonType> result = confirm.showAndWait();
            if (result.isEmpty() || result.get() != ButtonType.OK) {
                return;
            }
        }

        ((Stage) stockTable.getScene().getWindow()).close();
    }

    private void applyChangedAdjustment(AdjustmentItem item) {
        String key = item.getBatchId() + "_" + (item.getVariantId() != null ? item.getVariantId() : "0");
        AdjustmentItem changedItem = changedAdjustments.get(key);
        if (changedItem != null) {
            item.setPhysicalStock(changedItem.getPhysicalStock());
        } else {
            item.setPhysicalStock(item.getSystemStock());
        }
    }

    private void updateChangedAdjustment(AdjustmentItem item) {
        if (item == null) {
            return;
        }
        String key = item.getBatchId() + "_" + (item.getVariantId() != null ? item.getVariantId() : "0");
        if (item.getDifference() == 0) {
            changedAdjustments.remove(key);
            return;
        }
        AdjustmentItem copy = item.clone();
        if (copy != null) {
            changedAdjustments.put(key, copy);
        }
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

    public static class AdjustmentItem implements Cloneable {
        private int batchId;
        private int itemId;
        private Integer variantId;
        private String itemName;
        private String variantName;
        private String batchNo;
        private LocalDate expiryDate;
        private BigDecimal unitRatio = BigDecimal.ONE;
        private String unitCode;
        private int systemStock;
        private int physicalStock;
        private int difference;

        public int getBatchId() { return batchId; }
        public void setBatchId(int batchId) { this.batchId = batchId; }

        public int getItemId() { return itemId; }
        public void setItemId(int itemId) { this.itemId = itemId; }

        public Integer getVariantId() { return variantId; }
        public void setVariantId(Integer variantId) { this.variantId = variantId; }

        public String getItemName() { return itemName; }
        public void setItemName(String itemName) { this.itemName = itemName; }

        public String getVariantName() { return variantName; }
        public void setVariantName(String variantName) { this.variantName = variantName; }

        public String getBatchNo() { return batchNo; }
        public void setBatchNo(String batchNo) { this.batchNo = batchNo; }

        public LocalDate getExpiryDate() { return expiryDate; }
        public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }

        public BigDecimal getUnitRatio() { return unitRatio; }
        public void setUnitRatio(BigDecimal unitRatio) {
            this.unitRatio = unitRatio != null && unitRatio.compareTo(BigDecimal.ZERO) > 0
                    ? unitRatio
                    : BigDecimal.ONE;
        }

        public String getUnitCode() { return unitCode; }
        public void setUnitCode(String unitCode) { this.unitCode = unitCode; }

        public boolean isDecimalMeasurement() {
            return com.saitech.pos.util.PharmacyQuantityUtil.isDecimalMeasurementRatio(unitRatio);
        }

        public String getSystemDisplay() {
            return com.saitech.pos.util.PharmacyQuantityUtil.formatStockWithUnit(systemStock, unitRatio, unitCode);
        }

        public String getPhysicalInputDisplay() {
            if (isDecimalMeasurement()) {
                return com.saitech.pos.util.PharmacyQuantityUtil.formatBaseUnitsAsPacks(physicalStock, unitRatio);
            }
            return String.valueOf(physicalStock);
        }

        public String getDifferenceDisplay() {
            return com.saitech.pos.util.PharmacyQuantityUtil.formatSignedStockDifference(difference, unitRatio, unitCode);
        }

        /**
         * Parses edited physical stock input into base sub-units.
         *
         * @return {@code false} if a negative value was entered (reverts to system stock)
         */
        public boolean applyPhysicalStockInput(String rawInput) {
            String trimmed = rawInput != null ? rawInput.trim().replaceAll("\\s*[a-zA-Z]+$", "").trim() : "";
            if (trimmed.isEmpty()) {
                setPhysicalStock(systemStock);
                return true;
            }
            try {
                BigDecimal parsed = new BigDecimal(trimmed);
                if (parsed.compareTo(BigDecimal.ZERO) < 0) {
                    setPhysicalStock(systemStock);
                    return false;
                }
                int baseUnits = isDecimalMeasurement()
                        ? com.saitech.pos.util.PharmacyQuantityUtil.parsePacksInputToBaseUnits(trimmed, unitRatio)
                        : parsed.setScale(0, java.math.RoundingMode.HALF_UP).intValue();
                setPhysicalStock(baseUnits);
                return true;
            } catch (NumberFormatException ignored) {
                setPhysicalStock(systemStock);
                return true;
            }
        }

        public int getSystemStock() { return systemStock; }
        public void setSystemStock(int systemStock) { this.systemStock = systemStock; }

        public int getPhysicalStock() { return physicalStock; }
        public void setPhysicalStock(int physicalStock) {
            this.physicalStock = physicalStock;
            this.difference = physicalStock - systemStock;
        }

        public int getDifference() { return difference; }
        public void setDifference(int difference) { this.difference = difference; }

        @Override
        public AdjustmentItem clone() {
            try {
                return (AdjustmentItem) super.clone();
            } catch (CloneNotSupportedException e) {
                return null;
            }
        }
    }
}
