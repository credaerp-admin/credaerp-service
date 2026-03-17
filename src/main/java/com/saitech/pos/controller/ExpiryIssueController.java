package com.saitech.pos.controller;

import com.saitech.pos.dao.ExpiryDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.SessionManager;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.concurrent.Task;
import javafx.application.Platform;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
public class ExpiryIssueController {

    @FXML
    private ComboBox<String> daysCombo;
    @FXML
    private TableView<ExpiryItem> expiryTable;
    @FXML
    private TableColumn<ExpiryItem, String> itemNameCol;
    @FXML
    private TableColumn<ExpiryItem, String> batchNoCol;
    @FXML
    private TableColumn<ExpiryItem, String> expiryDateCol;
    @FXML
    private TableColumn<ExpiryItem, Integer> quantityCol;
    @FXML
    private TableColumn<ExpiryItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<ExpiryItem, String> valueCol;
    @FXML
    private TableColumn<ExpiryItem, String> statusCol;
    @FXML
    private TableColumn<ExpiryItem, Boolean> selectCol;

    @FXML
    private ComboBox<Vendor> vendorCombo;
    @FXML
    private TextField creditNoteField;
    @FXML
    private TextArea remarksArea;
    @FXML
    private ProgressIndicator expiryProgress;
    @FXML
    private Button processBtn;

    private static final Logger logger = LoggerFactory.getLogger(ExpiryIssueController.class);

    private ItemDAO itemDAO = new ItemDAO();
    private VendorDAO vendorDAO = new VendorDAO();
    private ExpiryDAO expiryDAO = new ExpiryDAO();
    private ObservableList<ExpiryItem> expiryList = FXCollections.observableArrayList();
    private List<ExpiryItem> selectedItems = new ArrayList<>();

    @FXML
    public void initialize() {
        setupDaysCombo();
        setupVendorCombo();
        setupTable();
        loadExpiryData(30);
    }

    private void setupDaysCombo() {
        daysCombo.setItems(FXCollections.observableArrayList("30 days", "60 days", "90 days"));
        daysCombo.setValue("30 days");
    }

    private void setupVendorCombo() {
        Task<List<Vendor>> loadVendorsTask = new Task<>() {
            @Override
            protected List<Vendor> call() throws Exception {
                return vendorDAO.getAllVendors();
            }

            @Override
            protected void succeeded() {
                vendorCombo.setItems(FXCollections.observableArrayList(getValue()));
            }
        };
        AppExecutor.runTask(loadVendorsTask);

        vendorCombo.setConverter(new StringConverter<Vendor>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName();
            }

            @Override
            public Vendor fromString(String string) {
                return null;
            }
        });
    }

    private void setupTable() {
        itemNameCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getItemName()));
        batchNoCol.setCellValueFactory(cellData ->
                new SimpleStringProperty(cellData.getValue().getBatchNo()));

        expiryDateCol.setCellValueFactory(cellData -> {
            LocalDate date = cellData.getValue().getExpiryDate();
            return new SimpleStringProperty(date != null ?
                    date.format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "");
        });

        quantityCol.setCellValueFactory(new PropertyValueFactory<>("quantity"));

        mrpCol.setCellValueFactory(new PropertyValueFactory<>("mrp"));
        mrpCol.setCellFactory(column -> new TableCell<ExpiryItem, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(String.format("Rs. %,.2f", item));
                }
            }
        });

        valueCol.setCellValueFactory(cellData -> {
            BigDecimal value = cellData.getValue().getMrp()
                    .multiply(new BigDecimal(cellData.getValue().getQuantity()));
            return new SimpleStringProperty(String.format("Rs. %,.2f", value));
        });

        statusCol.setCellValueFactory(cellData -> {
            LocalDate expiry = cellData.getValue().getExpiryDate();
            String status;
            if (expiry.isBefore(LocalDate.now())) {
                status = "EXPIRED";
            } else if (expiry.isBefore(LocalDate.now().plusDays(15))) {
                status = "Critical";
            } else if (expiry.isBefore(LocalDate.now().plusDays(30))) {
                status = "Warning";
            } else {
                status = "Normal";
            }
            return new SimpleStringProperty(status);
        });

        statusCol.setCellFactory(column -> new TableCell<ExpiryItem, String>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(status);
                    switch (status) {
                        case "EXPIRED":
                            setStyle("-fx-text-fill: #EF4444; -fx-font-weight: bold;");
                            break;
                        case "Critical":
                            setStyle("-fx-text-fill: #F59E0B; -fx-font-weight: bold;");
                            break;
                        case "Warning":
                            setStyle("-fx-text-fill: #FBBF24; -fx-font-weight: bold;");
                            break;
                    }
                }
            }
        });

        selectCol.setCellValueFactory(new PropertyValueFactory<>("selected"));
        selectCol.setCellFactory(column -> new TableCell<ExpiryItem, Boolean>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(event -> {
                    ExpiryItem item = getTableView().getItems().get(getIndex());
                    item.setSelected(checkBox.isSelected());
                    if (checkBox.isSelected()) {
                        if (!selectedItems.contains(item)) {
                            selectedItems.add(item);
                        }
                    } else {
                        selectedItems.remove(item);
                    }
                });
            }

            @Override
            protected void updateItem(Boolean selected, boolean empty) {
                super.updateItem(selected, empty);
                if (empty) {
                    setGraphic(null);
                } else {
                    checkBox.setSelected(selected != null && selected);
                    setGraphic(checkBox);
                }
            }
        });

        expiryTable.setItems(expiryList);
    }

    public void loadExpiryData(int days) {
        setUIBusy(true);
        expiryList.clear();
        selectedItems.clear();

        Task<List<ItemBatch>> loadTask = new Task<>() {
            @Override
            protected List<ItemBatch> call() throws Exception {
                return itemDAO.getExpiringSoonBatches(days);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                List<ItemBatch> batches = getValue();
                for (ItemBatch batch : batches) {
                    ExpiryItem item = new ExpiryItem();
                    item.setBatchId(batch.getId());
                    item.setItemId(batch.getItemId());
                    item.setItemName(batch.getItemName());
                    item.setBatchNo(batch.getBatchNo());
                    item.setExpiryDate(batch.getExpiryDate());
                    item.setQuantity(batch.getQuantity());
                    item.setMrp(batch.getMrp());
                    item.setSelected(false);
                    expiryList.add(item);
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error loading expiry data", getException());
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleRefresh() {
        String selected = daysCombo.getValue();
        int days = Integer.parseInt(selected.split(" ")[0]);
        loadExpiryData(days);
    }

    @FXML
    private void handleProcessReturn() {
        if (selectedItems.isEmpty()) {
            showAlert("No Items Selected", "Please select items to return.");
            return;
        }

        if (vendorCombo.getValue() == null) {
            showAlert("Vendor Required", "Please select a vendor for the return.");
            return;
        }

        if (creditNoteField.getText().trim().isEmpty()) {
            showAlert("Credit Note Required", "Please enter credit note number from vendor.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Return");
        confirm.setHeaderText("Process Expiry Return");
        confirm.setContentText(String.format(
                "Are you sure you want to process return for %d items?\n\n" +
                        "This will remove the items from stock and create a return record.",
                selectedItems.size()));

        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isEmpty() || result.get() != ButtonType.OK) {
            return;
        }

        setUIBusy(true);

        int userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0;
        int vendorId = vendorCombo.getValue().getId();
        String creditNoteNo = creditNoteField.getText().trim();
        String remarks = remarksArea.getText().trim();

        Task<Boolean> processTask = new Task<>() {
            @Override
            protected Boolean call() throws Exception {
                return expiryDAO.processExpiryReturn(vendorId, creditNoteNo, remarks, userId, new ArrayList<>(selectedItems));
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (getValue()) {
                    showAlert("Success", "Expiry return processed successfully!");
                    handleRefresh();
                    vendorCombo.setValue(null);
                    creditNoteField.clear();
                    remarksArea.clear();
                } else {
                    showAlert("Error", "Failed to process return. Please check logs.");
                }
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Error processing expiry return", getException());
                showAlert("Error", "Error processing return: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(processTask);
    }

    private void setUIBusy(boolean busy) {
        if (expiryProgress != null) expiryProgress.setVisible(busy);
        if (processBtn != null) processBtn.setDisable(busy);
        expiryTable.setDisable(busy);
    }

    @FXML
    private void handleClose() {
        ((Stage) expiryTable.getScene().getWindow()).close();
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

    // Inner class for expiry items
    public static class ExpiryItem {
        private int batchId;
        private int itemId;
        private String itemName;
        private String batchNo;
        private LocalDate expiryDate;
        private int quantity;
        private BigDecimal mrp;
        private boolean selected;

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

        public int getQuantity() { return quantity; }
        public void setQuantity(int quantity) { this.quantity = quantity; }

        public BigDecimal getMrp() { return mrp; }
        public void setMrp(BigDecimal mrp) { this.mrp = mrp; }

        public boolean isSelected() { return selected; }
        public void setSelected(boolean selected) { this.selected = selected; }
    }
}