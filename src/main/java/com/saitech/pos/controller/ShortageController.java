package com.saitech.pos.controller;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.ShortageDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import org.controlsfx.control.textfield.TextFields;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.concurrent.Task;
import javafx.scene.control.TableView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ListCell;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class ShortageController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(ShortageController.class);
    private static final int VENDOR_LOOKUP_LIMIT = 30;
    private static final int MIN_VENDOR_SEARCH_LENGTH = 2;

    @FXML private TableView<Shortage> shortageTable;
    @FXML private TableColumn<Shortage, String> itemNameCol;
    @FXML private TableColumn<Shortage, Integer> qtyCol;
    @FXML private TableColumn<Shortage, String> dateCol;
    @FXML private TableColumn<Shortage, Void> actionCol;
    @FXML private TableColumn<Shortage, Vendor> vendorSelectCol;
    @FXML private Button processBtn;
    @FXML private TextField itemSearchField;
    @FXML private TextField manualQtyField;

    private final java.util.Map<Shortage, Vendor> shortageVendorMap = new java.util.IdentityHashMap<>();
    private final ObservableList<Vendor> initialVendorOptions = FXCollections.observableArrayList();

    private final ShortageDAO shortageDAO = new ShortageDAO();
    private final VendorDAO vendorDAO = new VendorDAO();
    private final ItemDAO itemDAO = new ItemDAO();
    private final ObservableList<Shortage> shortages = FXCollections.observableArrayList();
    private int busyDepth;
    private Item selectedItem; // tracks the item chosen from autocomplete

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.PURCHASE)) return;
        setupTable();
        setupItemSearchAutocomplete();
        loadInitialVendorOptions();
        loadShortages();
    }

    private void setupItemSearchAutocomplete() {
        if (itemSearchField == null) return;

        var binding = TextFields.bindAutoCompletion(itemSearchField, param -> {
            String query = param.getUserText();
            if (query == null || query.trim().length() < 2) return java.util.Collections.emptyList();
            return itemDAO.searchItems(query.trim()).stream()
                    .map(item -> {
                        StringBuilder sb = new StringBuilder(item.getName());
                        if (item.getGenericName() != null && !item.getGenericName().isBlank()) {
                            sb.append(" [").append(item.getGenericName().trim()).append("]");
                        }
                        if (item.getBarcode() != null && !item.getBarcode().isBlank()) {
                            sb.append(" (").append(item.getBarcode().trim()).append(")");
                        }
                        return new ItemSuggestion(item, sb.toString());
                    })
                    .collect(java.util.stream.Collectors.toList());
        });

        binding.setOnAutoCompleted(event -> {
            if (event.getCompletion() != null) {
                selectedItem = event.getCompletion().item;
                itemSearchField.setText(selectedItem.getName());

                // Auto-fill qty with item's pack size (e.g. 15 for a strip of 15 tabs)
                int packQty = 1;
                java.math.BigDecimal ps = selectedItem.getEffectivePackSize();
                if (ps != null && ps.compareTo(java.math.BigDecimal.ONE) > 0) {
                    packQty = ps.intValue();
                }
                if (manualQtyField != null) {
                    manualQtyField.setText(String.valueOf(packQty));
                    // Focus the qty field so user can quickly edit it (e.g. change 15 to 45)
                    manualQtyField.requestFocus();
                    manualQtyField.selectAll();
                    // Pressing Enter in qty field adds the item directly
                    manualQtyField.setOnAction(e -> handleAddItem());
                }
            }
        });

        // Clear selection if user edits the text manually
        itemSearchField.textProperty().addListener((obs, old, newVal) -> {
            if (selectedItem != null && !selectedItem.getName().equals(newVal)) {
                selectedItem = null;
                if (manualQtyField != null) {
                    manualQtyField.setText("1");
                    manualQtyField.setOnAction(null);
                }
            }
        });

        // Pressing Enter in the search field adds the item directly
        itemSearchField.setOnAction(e -> handleAddItem());
    }

    private static class ItemSuggestion {
        final Item item;
        final String displayText;
        ItemSuggestion(Item item, String displayText) {
            this.item = item;
            this.displayText = displayText;
        }
        @Override public String toString() { return displayText; }
    }

    private void setupTable() {
        shortageTable.setPlaceholder(new Label("No shortage items found."));
        shortageTable.setEditable(true);

        itemNameCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getItemName()));
        
        qtyCol.setCellValueFactory(cell -> new SimpleIntegerProperty(cell.getValue().getRequestedQty()).asObject());
        qtyCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn(new javafx.util.converter.IntegerStringConverter()));
        qtyCol.setOnEditCommit(event -> {
            Shortage shortage = event.getRowValue();
            Integer newQty = event.getNewValue();
            if (newQty != null && newQty > 0) {
                shortage.setRequestedQty(newQty);
                shortageDAO.updateRequestedQty(shortage.getId(), newQty);
            } else {
                shortageTable.refresh();
                showAlert("Quantity must be greater than 0.", Alert.AlertType.WARNING);
            }
        });

        dateCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getCreatedAt().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))));

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button clearBtn = new Button("✖");
            {
                clearBtn.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-padding: 2 5;");
                clearBtn.setOnAction(event -> {
                    Shortage item = getTableView().getItems().get(getIndex());
                    clearShortage(item);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : clearBtn);
            }
        });

        vendorSelectCol.setCellFactory(param -> new SearchableVendorCell());
    }

    private void loadInitialVendorOptions() {
        Task<List<Vendor>> loadTask = new Task<>() {
            @Override
            protected List<Vendor> call() {
                return vendorDAO.getVendorsPage(null, 0, VENDOR_LOOKUP_LIMIT);
            }

            @Override
            protected void succeeded() {
                initialVendorOptions.setAll(getValue());
                shortageTable.refresh();
                updateProcessButtonState();
            }

            @Override
            protected void failed() {
                logger.error("Failed to load vendors for shortage processing", getException());
                updateProcessButtonState();
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private final class SearchableVendorCell extends TableCell<Shortage, Vendor> {
        private final ComboBox<Vendor> comboBox = new ComboBox<>();
        private final ObservableList<Vendor> options = FXCollections.observableArrayList();
        private final PauseTransition searchDebounce = new PauseTransition(Duration.millis(250));
        private final AtomicLong searchRequestVersion = new AtomicLong();
        private boolean editorInternalUpdate;

        private SearchableVendorCell() {
            comboBox.setEditable(true);
            comboBox.setMaxWidth(Double.MAX_VALUE);
            comboBox.setItems(options);
            comboBox.setConverter(new StringConverter<>() {
                @Override
                public String toString(Vendor vendor) {
                    return vendor == null ? "" : vendor.getName();
                }

                @Override
                public Vendor fromString(String string) {
                    return findVendorMatch(options, string);
                }
            });
            comboBox.setCellFactory(lv -> new ListCell<>() {
                @Override
                protected void updateItem(Vendor item, boolean empty) {
                    super.updateItem(item, empty);
                    setText(empty || item == null ? null : item.getName());
                }
            });
            searchDebounce.setOnFinished(event -> loadVendorOptions(comboBox.getEditor().getText()));

            comboBox.valueProperty().addListener((obs, oldVal, newVal) -> {
                if (editorInternalUpdate) {
                    return;
                }
                Shortage shortage = currentShortage();
                if (shortage == null) {
                    return;
                }
                if (newVal != null) {
                    shortageVendorMap.put(shortage, newVal);
                    shortage.setVendorId(newVal.getId());
                    shortage.setVendorName(newVal.getName());
                    ensureVendorPresent(options, newVal);
                    syncEditorText(newVal.getName());
                    final int sId = shortage.getId();
                    final int vId = newVal.getId();
                    AppExecutor.execute(() -> shortageDAO.updateVendor(sId, vId));
                } else {
                    shortageVendorMap.remove(shortage);
                    shortage.setVendorId(0);
                    shortage.setVendorName(null);
                    final int sId = shortage.getId();
                    AppExecutor.execute(() -> shortageDAO.updateVendor(sId, null));
                }
            });

            comboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
                if (editorInternalUpdate) {
                    return;
                }
                Vendor selected = comboBox.getValue();
                String trimmed = newText == null ? "" : newText.trim();
                if (selected != null && selected.getName() != null && selected.getName().equalsIgnoreCase(trimmed)) {
                    return;
                }
                if (selected != null) {
                    comboBox.getSelectionModel().clearSelection();
                }
                if (trimmed.isEmpty()) {
                    resetOptions();
                } else if (trimmed.length() >= MIN_VENDOR_SEARCH_LENGTH) {
                    searchDebounce.playFromStart();
                }
                if (!comboBox.isShowing() && comboBox.getEditor().isFocused()) {
                    comboBox.show();
                }
            });

            comboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
                if (!isFocused) {
                    reconcileEditorValue();
                }
            });

            comboBox.setOnShowing(event -> {
                if (options.isEmpty()) {
                    resetOptions();
                }
            });
        }

        @Override
        protected void updateItem(Vendor item, boolean empty) {
            super.updateItem(item, empty);
            Shortage shortage = currentShortage();
            if (empty || shortage == null) {
                setGraphic(null);
                return;
            }

            if (options.isEmpty()) {
                resetOptions();
            }

            Vendor assignedVendor = shortageVendorMap.get(shortage);
            if (assignedVendor == null && shortage.getVendorId() > 0) {
                assignedVendor = new Vendor();
                assignedVendor.setId(shortage.getVendorId());
                assignedVendor.setName(shortage.getVendorName());
                shortageVendorMap.put(shortage, assignedVendor);
            }
            ensureVendorPresent(options, assignedVendor);
            editorInternalUpdate = true;
            try {
                comboBox.setValue(assignedVendor);
                syncEditorText(assignedVendor != null ? assignedVendor.getName() : "");
            } finally {
                editorInternalUpdate = false;
            }
            setGraphic(comboBox);
        }

        private Shortage currentShortage() {
            int index = getIndex();
            if (index < 0 || getTableView() == null || index >= getTableView().getItems().size()) {
                return null;
            }
            return getTableView().getItems().get(index);
        }

        private void loadVendorOptions(String rawQuery) {
            String query = rawQuery == null ? "" : rawQuery.trim();
            if (query.isEmpty()) {
                resetOptions();
                return;
            }
            if (query.length() < MIN_VENDOR_SEARCH_LENGTH) {
                return;
            }

            long requestVersion = searchRequestVersion.incrementAndGet();
            Task<List<Vendor>> loadTask = new Task<>() {
                @Override
                protected List<Vendor> call() {
                    return vendorDAO.searchVendors(query, VENDOR_LOOKUP_LIMIT);
                }

                @Override
                protected void succeeded() {
                    if (requestVersion != searchRequestVersion.get()) {
                        return;
                    }
                    Vendor selectedVendor = comboBox.getValue();
                    options.setAll(getValue());
                    ensureVendorPresent(options, selectedVendor);
                    if (!comboBox.isShowing() && comboBox.getEditor().isFocused() && !options.isEmpty()) {
                        comboBox.show();
                    }
                }

                @Override
                protected void failed() {
                    if (requestVersion != searchRequestVersion.get()) {
                        return;
                    }
                    logger.error("Failed to search vendors for shortage assignment", getException());
                }
            };
            AppExecutor.runTask(loadTask);
        }

        private void resetOptions() {
            options.setAll(initialVendorOptions);
            ensureVendorPresent(options, comboBox.getValue());
        }

        private void reconcileEditorValue() {
            Shortage shortage = currentShortage();
            if (shortage == null) {
                return;
            }

            String text = comboBox.getEditor().getText();
            Vendor current = comboBox.getValue();
            if (text == null || text.trim().isEmpty()) {
                editorInternalUpdate = true;
                try {
                    comboBox.setValue(null);
                    syncEditorText("");
                } finally {
                    editorInternalUpdate = false;
                }
                shortageVendorMap.remove(shortage);
                return;
            }
            if (current != null && current.getName() != null && current.getName().equalsIgnoreCase(text.trim())) {
                return;
            }

            Vendor match = findVendorMatch(options, text);
            if (match != null) {
                editorInternalUpdate = true;
                try {
                    comboBox.setValue(match);
                    syncEditorText(match.getName());
                } finally {
                    editorInternalUpdate = false;
                }
                shortageVendorMap.put(shortage, match);
            } else if (current != null) {
                // Stability Fix: Revert text to current selection instead of clearing
                syncEditorText(current.getName());
            } else {
                editorInternalUpdate = true;
                try {
                    comboBox.setValue(null);
                    syncEditorText("");
                } finally {
                    editorInternalUpdate = false;
                }
                shortageVendorMap.remove(shortage);
            }
        }

        private void syncEditorText(String text) {
            comboBox.getEditor().setText(text == null ? "" : text);
            comboBox.getEditor().positionCaret(comboBox.getEditor().getText().length());
        }
    }

    private void loadShortages() {
        shortageTable.setPlaceholder(new Label("Loading pending shortages..."));
        setBusy(true);

        Task<List<Shortage>> loadTask = new Task<>() {
            @Override
            protected List<Shortage> call() {
                List<Shortage> list = shortageDAO.getPendingShortages();
                for (Shortage s : list) {
                    if (s.getVendorId() <= 0) {
                        Integer resolvedVendorId = shortageDAO.resolvePreferredVendorId(s.getItemId());
                        if (resolvedVendorId != null && resolvedVendorId > 0) {
                            s.setVendorId(resolvedVendorId);
                            Vendor v = vendorDAO.getVendorById(resolvedVendorId);
                            if (v != null) {
                                s.setVendorName(v.getName());
                            }
                            shortageDAO.updateVendor(s.getId(), resolvedVendorId);
                        }
                    }
                }
                return list;
            }

            @Override
            protected void succeeded() {
                List<Shortage> list = getValue();
                shortages.setAll(list);
                shortageVendorMap.clear();
                for (Shortage s : list) {
                    if (s.getVendorId() > 0) {
                        Vendor v = new Vendor();
                        v.setId(s.getVendorId());
                        v.setName(s.getVendorName());
                        shortageVendorMap.put(s, v);
                    }
                }
                shortageTable.setItems(shortages);
                shortageTable.refresh();
                if (list.isEmpty()) {
                    shortageTable.setPlaceholder(new Label("No pending shortages found."));
                }
                updateProcessButtonState();
                setBusy(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to load shortages", getException());
                shortageTable.setPlaceholder(new Label("Error loading shortages."));
                updateProcessButtonState();
                setBusy(false);
            }
        };

        AppExecutor.runTask(loadTask);
    }

    private void clearShortage(Shortage shortage) {
        if (shortage == null) {
            return;
        }

        setBusy(true);
        Task<Void> clearTask = new Task<>() {
            @Override
            protected Void call() {
                shortageDAO.updateStatus(shortage.getId(), "Cleared");
                return null;
            }

            @Override
            protected void succeeded() {
                shortageVendorMap.remove(shortage);
                loadShortages();
                setBusy(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to clear shortage {}", shortage.getId(), getException());
                showAlert("Could not clear the selected shortage item.", Alert.AlertType.ERROR);
                setBusy(false);
            }
        };
        AppExecutor.runTask(clearTask);
    }

    @FXML
    private void handleProcess() {
        if (shortages.isEmpty()) {
            showAlert("No pending shortages to process.", Alert.AlertType.INFORMATION);
            return;
        }

        java.util.Map<Vendor, java.util.List<Shortage>> groupedShortages =
                groupShortagesByVendor(shortages, shortageVendorMap);

        if (groupedShortages.isEmpty()) {
            showAlert("No vendors assigned. Please assign a vendor to at least one shortage item.", Alert.AlertType.WARNING);
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Process Orders");
        alert.setHeaderText("Create Procurement Orders?");
        alert.setContentText("This will generate " + groupedShortages.size() + " separate Purchase Order(s) for the selected vendors.");

        alert.showAndWait().ifPresent(type -> {
            if (type == ButtonType.OK) {
                processShortages(groupedShortages);
            }
        });
    }

    static java.util.Map<Vendor, java.util.List<Shortage>> groupShortagesByVendor(
            java.util.List<Shortage> shortages,
            java.util.Map<Shortage, Vendor> vendorMap) {
        java.util.Map<Integer, Vendor> vendorById = new java.util.LinkedHashMap<>();
        java.util.Map<Integer, java.util.List<Shortage>> itemsByVendorId = new java.util.LinkedHashMap<>();

        if (shortages != null) {
            for (Shortage s : shortages) {
                if (s == null) {
                    continue;
                }
                Vendor assigned = vendorMap != null ? vendorMap.get(s) : null;
                if (assigned == null && s.getVendorId() > 0) {
                    assigned = new Vendor();
                    assigned.setId(s.getVendorId());
                    assigned.setName(s.getVendorName());
                }
                if (assigned != null && assigned.getId() > 0) {
                    vendorById.putIfAbsent(assigned.getId(), assigned);
                    itemsByVendorId.computeIfAbsent(assigned.getId(), k -> new java.util.ArrayList<>()).add(s);
                }
            }
        }

        java.util.Map<Vendor, java.util.List<Shortage>> grouped = new java.util.LinkedHashMap<>();
        for (java.util.Map.Entry<Integer, java.util.List<Shortage>> entry : itemsByVendorId.entrySet()) {
            grouped.put(vendorById.get(entry.getKey()), entry.getValue());
        }
        return grouped;
    }

    private void processShortages(java.util.Map<Vendor, java.util.List<Shortage>> groupedShortages) {
        setBusy(true);

        Task<Integer> processTask = new Task<>() {
            @Override
            protected Integer call() {
                int successCount = 0;
                for (java.util.Map.Entry<Vendor, java.util.List<Shortage>> entry : groupedShortages.entrySet()) {
                    String orderRef = shortageDAO.markShortagesOrdered(entry.getValue(), entry.getKey().getId());
                    if (orderRef != null) {
                        successCount++;
                    }
                }
                return successCount;
            }

            @Override
            protected void succeeded() {
                int successCount = getValue();
                shortageVendorMap.clear();
                loadShortages();
                setBusy(false);

                if (successCount > 0) {
                    showAlert("Successfully generated " + successCount + " Procurement Order(s).", Alert.AlertType.INFORMATION);
                } else {
                    showAlert("Could not create the procurement orders.", Alert.AlertType.ERROR);
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to process shortage procurement orders", getException());
                showAlert("Could not create the procurement orders.", Alert.AlertType.ERROR);
                setBusy(false);
            }
        };
        AppExecutor.runTask(processTask);
    }

    private void setBusy(boolean busy) {
        if (busy) {
            busyDepth++;
        } else {
            busyDepth = Math.max(0, busyDepth - 1);
        }
        shortageTable.setDisable(busyDepth > 0);
        updateProcessButtonState();
    }

    private void updateProcessButtonState() {
        if (processBtn != null) {
            processBtn.setDisable(busyDepth > 0 || shortages.isEmpty());
        }
    }

    private void ensureVendorPresent(ObservableList<Vendor> options, Vendor vendor) {
        if (vendor == null) {
            return;
        }
        boolean exists = options.stream().anyMatch(option -> option.getId() == vendor.getId());
        if (!exists) {
            options.add(0, vendor);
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
                .filter(vendor -> vendor.getName() != null && vendor.getName().equalsIgnoreCase(trimmed))
                .findFirst()
                .orElse(null);
    }

    private void showAlert(String message, Alert.AlertType type) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(type);
            alert.setContentText(message);
            alert.showAndWait();
        });
    }

    @FXML
    private void handleAddItem() {
        String query = itemSearchField == null ? "" : itemSearchField.getText().trim();
        if (query.isEmpty()) {
            showAlert("Please enter a product name to search.", Alert.AlertType.WARNING);
            return;
        }

        int qty = 1;
        if (manualQtyField != null && !manualQtyField.getText().trim().isEmpty()) {
            try {
                qty = Integer.parseInt(manualQtyField.getText().trim());
                if (qty <= 0) {
                    showAlert("Quantity must be greater than zero.", Alert.AlertType.WARNING);
                    return;
                }
            } catch (NumberFormatException e) {
                showAlert("Invalid quantity. Please enter a whole number.", Alert.AlertType.WARNING);
                return;
            }
        }

        final int finalQty = qty;

        // Fast path: user picked from autocomplete — item already resolved
        if (selectedItem != null) {
            addItemToShortage(selectedItem, finalQty);
            return;
        }

        // Fallback: user typed without picking from dropdown — do a DB search
        setBusy(true);
        Task<List<Item>> searchTask = new Task<>() {
            @Override
            protected List<Item> call() {
                return itemDAO.searchItems(query);
            }

            @Override
            protected void succeeded() {
                setBusy(false);
                List<Item> results = getValue();
                if (results == null || results.isEmpty()) {
                    showAlert("No product found matching: " + query, Alert.AlertType.WARNING);
                    return;
                }
                if (results.size() == 1) {
                    addItemToShortage(results.get(0), finalQty);
                } else {
                    // Multiple matches — show a choice dialog
                    javafx.application.Platform.runLater(() -> {
                        javafx.scene.control.ChoiceDialog<Item> dialog = new javafx.scene.control.ChoiceDialog<>(results.get(0), results);
                        dialog.setTitle("Select Product");
                        dialog.setHeaderText("Multiple products matched. Select the one you want to order:");
                        dialog.setContentText("Product:");
                        javafx.scene.control.ComboBox<Item> combo = (javafx.scene.control.ComboBox<Item>)
                                dialog.getDialogPane().lookup(".combo-box");
                        if (combo != null) {
                            combo.setConverter(new javafx.util.StringConverter<>() {
                                @Override public String toString(Item i) { return i == null ? "" : i.getName(); }
                                @Override public Item fromString(String s) { return null; }
                            });
                        }
                        dialog.showAndWait().ifPresent(selected -> addItemToShortage(selected, finalQty));
                    });
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to search items", getException());
                showAlert("Could not search products. Please try again.", Alert.AlertType.ERROR);
                setBusy(false);
            }
        };
        AppExecutor.runTask(searchTask);
    }

    private void addItemToShortage(Item item, int qty) {
        setBusy(true);
        Task<Void> addTask = new Task<>() {
            @Override
            protected Void call() {
                shortageDAO.addToShortage(item.getId(), qty);
                return null;
            }

            @Override
            protected void succeeded() {
                if (itemSearchField != null) itemSearchField.clear();
                if (manualQtyField != null) manualQtyField.clear();
                loadShortages();
                setBusy(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to add item to shortage", getException());
                showAlert("Could not add item to order list.", Alert.AlertType.ERROR);
                setBusy(false);
            }
        };
        AppExecutor.runTask(addTask);
    }

    @FXML
    private void handleClose() {
        ((Stage) shortageTable.getScene().getWindow()).close();
    }
}
