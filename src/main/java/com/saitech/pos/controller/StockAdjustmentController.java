package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.SessionManager;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.stage.Stage;
import javafx.util.converter.IntegerStringConverter;
import javafx.concurrent.Task;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

public class StockAdjustmentController {

    private static final Logger logger = LoggerFactory.getLogger(StockAdjustmentController.class);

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
    private TableColumn<AdjustmentItem, Integer> systemStockCol;
    @FXML
    private TableColumn<AdjustmentItem, Integer> physicalStockCol;
    @FXML
    private TableColumn<AdjustmentItem, Integer> differenceCol;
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

    private ItemDAO itemDAO = new ItemDAO();
    private ObservableList<AdjustmentItem> adjustmentList = FXCollections.observableArrayList();
    private List<AdjustmentItem> originalList = new ArrayList<>();

    @FXML
    public void initialize() {
        setupTable();
        loadAllBatches();
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName()));
        batchNoCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getBatchNo()));

        expiryCol.setCellValueFactory(cellData -> {
            LocalDate date = cellData.getValue().getExpiryDate();
            return new SimpleStringProperty(date != null ?
                    date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "");
        });

        systemStockCol.setCellValueFactory(new PropertyValueFactory<>("systemStock"));

        physicalStockCol.setCellValueFactory(new PropertyValueFactory<>("physicalStock"));
        physicalStockCol.setCellFactory(TextFieldTableCell.forTableColumn(new IntegerStringConverter()));
        physicalStockCol.setOnEditCommit(event -> {
            AdjustmentItem item = event.getRowValue();
            int newValue = event.getNewValue() != null ? event.getNewValue() : item.getSystemStock();
            if (newValue < 0) {
                item.setPhysicalStock(item.getSystemStock());
                stockTable.refresh();
                showAlert("Invalid Stock", "Physical stock cannot be negative.");
                return;
            }
            item.setPhysicalStock(newValue);
            item.setDifference(newValue - item.getSystemStock());
            stockTable.refresh();
        });

        differenceCol.setCellValueFactory(new PropertyValueFactory<>("difference"));

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button resetBtn = new Button("Reset");
            {
                resetBtn.setStyle("-fx-background-color: #3498db; -fx-text-fill: white; -fx-cursor: hand;");
                resetBtn.setOnAction(event -> {
                    AdjustmentItem item = getTableView().getItems().get(getIndex());
                    item.setPhysicalStock(item.getSystemStock());
                    item.setDifference(0);
                    stockTable.refresh();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : resetBtn);
            }
        });

        stockTable.setItems(adjustmentList);
        stockTable.setEditable(true);
    }

    private void loadAllBatches() {
        stockTable.setPlaceholder(new Label("Loading batches..."));
        setUIBusy(true);
        adjustmentList.clear();
        originalList.clear();

        Task<List<AdjustmentItem>> loadTask = new Task<>() {
            @Override
            protected List<AdjustmentItem> call() throws Exception {
                return itemDAO.getAllBatchesForAdjustment();
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                List<AdjustmentItem> items = getValue();
                for (AdjustmentItem item : items) {
                    adjustmentList.add(item);
                    originalList.add(item.clone());
                }
                if (items.isEmpty()) {
                    stockTable.setPlaceholder(new Label("No batches found for adjustment."));
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Failed to load batches for adjustment", getException());
                stockTable.setPlaceholder(new Label("Error loading data."));
            }
        };

        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleSearch() {
        String query = searchField.getText().trim().toLowerCase();
        if (query.isEmpty()) {
            stockTable.setItems(adjustmentList);
            return;
        }

        ObservableList<AdjustmentItem> filtered = FXCollections.observableArrayList();
        for (AdjustmentItem item : adjustmentList) {
            if (item.getItemName().toLowerCase().contains(query) ||
                    item.getBatchNo().toLowerCase().contains(query)) {
                filtered.add(item);
            }
        }
        stockTable.setItems(filtered);
    }

    @FXML
    private void handleRefresh() {
        loadAllBatches();
        searchField.clear();
    }

    @FXML
    private void handleSaveAdjustments() {
        // Check if any adjustments were made
        boolean hasChanges = false;
        List<AdjustmentItem> changedItems = new ArrayList<>();
        for (AdjustmentItem item : adjustmentList) {
            if (item.getDifference() != 0) {
                if (item.getPhysicalStock() < 0) {
                    showAlert("Invalid Stock", "Physical stock cannot be negative.");
                    return;
                }
                hasChanges = true;
                changedItems.add(item);
            }
        }

        if (!hasChanges) {
            showAlert("No Changes", "No adjustments were made.");
            return;
        }

        if (reasonField.getText().trim().isEmpty()) {
            showAlert("Reason Required", "Please enter a reason for the adjustment.");
            return;
        }

        // Confirm with user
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
            protected Boolean call() throws Exception {
                return itemDAO.saveStockAdjustments(changedItems, reason, reference, userId);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue()) {
                    showAlert("Success", "Adjustments saved successfully!\n" + changedItems.size() + " items adjusted.");
                    loadAllBatches();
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
        reasonField.setDisable(busy);
        referenceField.setDisable(busy);
    }

    @FXML
    private void handleClose() {
        // Check for unsaved changes
        boolean hasChanges = false;
        for (AdjustmentItem item : adjustmentList) {
            if (item.getDifference() != 0) {
                hasChanges = true;
                break;
            }
        }

        if (hasChanges) {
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

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    // Inner class for adjustment items
    public static class AdjustmentItem implements Cloneable {
        private int batchId;
        private int itemId;
        private String itemName;
        private String batchNo;
        private LocalDate expiryDate;
        private int systemStock;
        private int physicalStock;
        private int difference;

        public int getBatchId() { return batchId; }
        public void setBatchId(int batchId) { this.batchId = batchId; }

        public int getItemId() { return itemId; }
        public void setItemId(int itemId) { this.itemId = itemId; }

        public String getItemName() { return itemName; }
        public void setItemName(String itemName) { this.itemName = itemName; }

        public String getBatchNo() { return batchNo; }
        public void setBatchNo(String batchNo) { this.batchNo = batchNo; }

        public LocalDate getExpiryDate() { return expiryDate; }
        public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }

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
