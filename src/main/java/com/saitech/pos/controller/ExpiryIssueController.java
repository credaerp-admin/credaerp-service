package com.saitech.pos.controller;

import com.saitech.pos.dao.ExpiryDAO;
import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.ExpiryItem;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.SessionManager;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import javafx.concurrent.Task;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

public class ExpiryIssueController {
    private static final int VENDOR_LOOKUP_LIMIT = 30;
    private static final int MIN_VENDOR_SEARCH_LENGTH = 2;

    @FXML
    private ComboBox<String> daysCombo;
    @FXML
    private TableView<ExpiryItem> expiryTable;
    @FXML
    private TableColumn<ExpiryItem, String> itemNameCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, String> batchNoCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, String> expiryDateCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, Integer> quantityCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, BigDecimal> mrpCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, String> valueCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, String> statusCol;
    @FXML
    private TableColumn<com.saitech.pos.model.ExpiryItem, Boolean> selectCol;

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

    private final ItemDAO itemDAO = new ItemDAO();
    private final VendorDAO vendorDAO = new VendorDAO();
    private final ExpiryDAO expiryDAO = new ExpiryDAO();
    private final ObservableList<ExpiryItem> expiryList = FXCollections.observableArrayList();
    private final List<ExpiryItem> selectedItems = new ArrayList<>();
    private final AtomicLong vendorSearchRequestVersion = new AtomicLong();
    private final PauseTransition vendorSearchDebounce = new PauseTransition(Duration.millis(250));
    private boolean vendorEditorInternalUpdate;

    @FXML
    public void initialize() {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.EXPIRY_MANAGEMENT)) return;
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
        vendorCombo.setEditable(true);
        vendorCombo.getEditor().setPromptText("Type vendor name or phone");
        vendorSearchDebounce.setOnFinished(event -> loadVendorOptions(vendorCombo.getEditor().getText()));

        loadVendorOptions("");

        vendorCombo.setConverter(new StringConverter<Vendor>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName();
            }

            @Override
            public Vendor fromString(String string) {
                if (string == null || string.trim().isEmpty()) {
                    return null;
                }
                return vendorCombo.getItems().stream()
                        .filter(v -> v.getName() != null && v.getName().equalsIgnoreCase(string.trim()))
                        .findFirst()
                        .orElse(null);
            }
        });

        vendorCombo.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Vendor item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName());
            }
        });

        vendorCombo.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                syncVendorEditorText(newVal.getName());
            }
        });

        vendorCombo.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (vendorEditorInternalUpdate) {
                return;
            }
            Vendor selected = vendorCombo.getValue();
            String trimmed = newText == null ? "" : newText.trim();
            if (selected != null && selected.getName() != null && selected.getName().equalsIgnoreCase(trimmed)) {
                return;
            }
            if (selected != null) {
                vendorCombo.getSelectionModel().clearSelection();
            }
            if (trimmed.isEmpty() || trimmed.length() >= MIN_VENDOR_SEARCH_LENGTH) {
                vendorSearchDebounce.playFromStart();
            }
            if (!vendorCombo.isShowing() && vendorCombo.getEditor().isFocused() && !vendorCombo.isDisabled()) {
                vendorCombo.show();
            }
        });

        vendorCombo.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                String text = vendorCombo.getEditor().getText();
                Vendor current = vendorCombo.getValue();
                if (text == null || text.trim().isEmpty()) {
                    vendorCombo.setValue(null);
                    syncVendorEditorText("");
                    return;
                }
                if (current != null && current.getName() != null && current.getName().equalsIgnoreCase(text.trim())) {
                    return;
                }
                Vendor match = findVendorMatch(vendorCombo.getItems(), text);
                if (match != null) {
                    selectVendor(match);
                } else if (current != null) {
                    // Stability Fix: Revert text to current selection instead of clearing
                    syncVendorEditorText(current.getName());
                } else {
                    vendorCombo.setValue(null);
                    syncVendorEditorText("");
                }
            }
        });
    }

    private void loadVendorOptions(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (!query.isEmpty() && query.length() < MIN_VENDOR_SEARCH_LENGTH) {
            return;
        }

        long requestVersion = vendorSearchRequestVersion.incrementAndGet();
        if (vendorCombo.getItems().isEmpty() && query.isEmpty()) {
            vendorCombo.setPromptText("Loading vendors...");
        }

        Task<List<Vendor>> loadVendorsTask = new Task<>() {
            @Override
            protected List<Vendor> call() throws Exception {
                if (query.isEmpty()) {
                    return vendorDAO.getVendorsPage(null, 0, VENDOR_LOOKUP_LIMIT);
                }
                return vendorDAO.searchVendors(query, VENDOR_LOOKUP_LIMIT);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != vendorSearchRequestVersion.get()) {
                    return;
                }
                Vendor currentSelection = vendorCombo.getValue();
                List<Vendor> options = new ArrayList<>(getValue());
                mergeVendorOption(options, currentSelection);
                vendorCombo.setItems(FXCollections.observableArrayList(options));
                if (currentSelection != null) {
                    selectVendor(currentSelection);
                }
                vendorCombo.setPromptText("Select Vendor");
                if (vendorCombo.getEditor().isFocused() && !vendorCombo.getItems().isEmpty() && !vendorCombo.isShowing()) {
                    vendorCombo.show();
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != vendorSearchRequestVersion.get()) {
                    return;
                }
                vendorCombo.setPromptText("Select Vendor");
                logger.error("Failed to load vendors for expiry issue processing", getException());
            }
        };
        AppExecutor.runTask(loadVendorsTask);
    }

    private void mergeVendorOption(List<Vendor> options, Vendor vendor) {
        if (vendor == null) {
            return;
        }
        boolean exists = options.stream().anyMatch(option -> option.getId() == vendor.getId());
        if (!exists) {
            options.add(0, vendor);
        }
    }

    private void selectVendor(Vendor vendor) {
        if (vendor == null) {
            return;
        }
        vendorCombo.getSelectionModel().select(vendor);
        syncVendorEditorText(vendor.getName());
    }

    private void syncVendorEditorText(String text) {
        vendorEditorInternalUpdate = true;
        try {
            vendorCombo.getEditor().setText(text == null ? "" : text);
            vendorCombo.getEditor().positionCaret(vendorCombo.getEditor().getText().length());
        } finally {
            vendorEditorInternalUpdate = false;
        }
    }

    private Vendor findVendorMatch(List<Vendor> vendors, String text) {
        if (text == null) {
            return null;
        }
        String trimmed = text.trim();
        if (trimmed.isEmpty()) {
            return null;
        }
        return vendors.stream()
                .filter(v -> v.getName() != null && v.getName().equalsIgnoreCase(trimmed))
                .findFirst()
                .orElse(null);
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

        statusCol.setCellFactory(column -> new TableCell<com.saitech.pos.model.ExpiryItem, String>() {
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
        selectCol.setCellFactory(column -> new TableCell<com.saitech.pos.model.ExpiryItem, Boolean>() {
            private final CheckBox checkBox = new CheckBox();

            {
                checkBox.setOnAction(event -> {
                    com.saitech.pos.model.ExpiryItem item = getTableView().getItems().get(getIndex());
                    item.setSelected(checkBox.isSelected());
                    if (checkBox.isSelected()) {
                        if (!selectedItems.contains(item)) {
                            selectedItems.add(item);
                        }
                    } else {
                        selectedItems.remove(item);
                    }
                    // ── Auto-select vendor based on batch procurement source ──
                    // Collect distinct vendorIds from all checked items
                    java.util.Set<Integer> vendorIds = selectedItems.stream()
                            .filter(i -> !i.isOpeningStock())
                            .map(com.saitech.pos.model.ExpiryItem::getVendorId)
                            .collect(java.util.stream.Collectors.toSet());

                    if (vendorIds.size() == 1) {
                        // All selected items from same vendor — auto-select it
                        int vid = vendorIds.iterator().next();
                        com.saitech.pos.model.ExpiryItem first = selectedItems.stream()
                                .filter(i -> i.getVendorId() == vid).findFirst().orElse(null);
                        if (first != null) {
                            // Try to find matching vendor in combo list
                            Vendor match = vendorCombo.getItems().stream()
                                    .filter(v -> v.getId() == vid).findFirst().orElse(null);
                            if (match != null) {
                                vendorEditorInternalUpdate = true;
                                vendorCombo.getSelectionModel().select(match);
                                syncVendorEditorText(match.getName());
                                vendorEditorInternalUpdate = false;
                            } else {
                                // Vendor not in current combo list — load it by name search
                                loadVendorOptions(first.getVendorName() != null ? first.getVendorName() : "");
                            }
                        }
                    } else if (vendorIds.size() > 1) {
                        // Multiple vendors — clear auto-selection, let user decide
                        vendorCombo.getSelectionModel().clearSelection();
                        vendorEditorInternalUpdate = true;
                        vendorCombo.getEditor().setText("");
                        vendorCombo.getEditor().setPromptText("Multiple vendors — select manually");
                        vendorEditorInternalUpdate = false;
                    } else if (vendorIds.isEmpty() && !selectedItems.isEmpty()) {
                        // All selected items are opening stock — no vendor tagged
                        vendorCombo.getSelectionModel().clearSelection();
                        vendorEditorInternalUpdate = true;
                        vendorCombo.getEditor().setText("");
                        vendorCombo.getEditor().setPromptText("Opening stock — select vendor if returning");
                        vendorEditorInternalUpdate = false;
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
                    com.saitech.pos.model.ExpiryItem item = new com.saitech.pos.model.ExpiryItem();
                    item.setBatchId(batch.getId());
                    item.setItemId(batch.getItemId());
                    item.setItemName(batch.getItemName());
                    item.setBatchNo(batch.getBatchNo());
                    item.setExpiryDate(batch.getExpiryDate());
                    item.setQuantity(batch.getQuantity());
                    item.setMrp(batch.getMrp());
                    item.setVendorId(batch.getVendorId());
                    item.setVendorName(batch.getVendorName());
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
                return expiryDAO.processExpiryReturn(vendorId, creditNoteNo, remarks, userId, new ArrayList<com.saitech.pos.model.ExpiryItem>(selectedItems));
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
}
