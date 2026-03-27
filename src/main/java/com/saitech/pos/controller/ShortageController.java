package com.saitech.pos.controller;

import com.saitech.pos.dao.ShortageDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.concurrent.Task;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;

public class ShortageController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(ShortageController.class);

    @FXML private TableView<Shortage> shortageTable;
    @FXML private TableColumn<Shortage, String> itemNameCol;
    @FXML private TableColumn<Shortage, Integer> qtyCol;
    @FXML private TableColumn<Shortage, String> dateCol;
    @FXML private TableColumn<Shortage, Void> actionCol;
    @FXML private TableColumn<Shortage, Vendor> vendorSelectCol;
    @FXML private Button processBtn;

    private java.util.Map<Shortage, Vendor> shortageVendorMap = new java.util.HashMap<>();
    private final ObservableList<Vendor> allVendors = FXCollections.observableArrayList();

    private final ShortageDAO shortageDAO = new ShortageDAO();
    private final VendorDAO vendorDAO = new VendorDAO();
    private final ObservableList<Shortage> shortages = FXCollections.observableArrayList();
    private int busyDepth;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadVendors();
        loadShortages();
    }

    private void setupTable() {
        shortageTable.setPlaceholder(new Label("No shortage items found."));
        itemNameCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getItemName()));
        qtyCol.setCellValueFactory(cell -> new SimpleIntegerProperty(cell.getValue().getRequestedQty()).asObject());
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

        vendorSelectCol.setCellFactory(param -> new TableCell<>() {
            private final ComboBox<Vendor> cb = new ComboBox<>(allVendors);
            {
                cb.setConverter(new javafx.util.StringConverter<>() {
                    @Override
                    public String toString(Vendor v) { return v == null ? "Select Vendor..." : v.getName(); }
                    @Override
                    public Vendor fromString(String s) { return null; }
                });
                cb.setMaxWidth(Double.MAX_VALUE);
            }

            @Override
            protected void updateItem(Vendor item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setGraphic(null);
                } else {
                    Shortage s = getTableView().getItems().get(getIndex());
                    cb.setOnAction(null);
                    cb.setValue(shortageVendorMap.get(s));
                    cb.setOnAction(e -> {
                        Vendor selected = cb.getValue();
                        if (selected != null) {
                            shortageVendorMap.put(s, selected);
                        } else {
                            shortageVendorMap.remove(s);
                        }
                    });
                    setGraphic(cb);
                }
            }
        });
    }

    private void loadVendors() {
        Task<List<Vendor>> loadTask = new Task<>() {
            @Override
            protected List<Vendor> call() {
                return vendorDAO.getAllVendors();
            }

            @Override
            protected void succeeded() {
                allVendors.setAll(getValue());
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

    private void loadShortages() {
        shortageTable.setPlaceholder(new Label("Loading pending shortages..."));
        setBusy(true);

        Task<List<Shortage>> loadTask = new Task<>() {
            @Override
            protected List<Shortage> call() {
                return shortageDAO.getPendingShortages();
            }

            @Override
            protected void succeeded() {
                shortages.setAll(getValue());
                shortageTable.setItems(shortages);
                if (getValue().isEmpty()) {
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

        java.util.Map<Vendor, java.util.List<Shortage>> groupedShortages = new java.util.HashMap<>();
        for (Shortage s : shortages) {
            Vendor assignedVendor = shortageVendorMap.get(s);
            if (assignedVendor != null) {
                groupedShortages.computeIfAbsent(assignedVendor, k -> new java.util.ArrayList<>()).add(s);
            }
        }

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
            processBtn.setDisable(busyDepth > 0 || shortages.isEmpty() || allVendors.isEmpty());
        }
    }

    private void showAlert(String message, Alert.AlertType type) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(type);
            alert.setContentText(message);
            alert.showAndWait();
        });
    }

    @FXML
    private void handleClose() {
        ((Stage) shortageTable.getScene().getWindow()).close();
    }
}
