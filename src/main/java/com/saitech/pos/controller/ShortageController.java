package com.saitech.pos.controller;

import com.saitech.pos.dao.ShortageDAO;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.util.AppExecutor;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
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
    @FXML private TableColumn<Shortage, com.saitech.pos.model.Vendor> vendorSelectCol;

    private java.util.Map<Shortage, com.saitech.pos.model.Vendor> shortageVendorMap = new java.util.HashMap<>();
    private java.util.List<com.saitech.pos.model.Vendor> allVendors;

    private ShortageDAO shortageDAO = new ShortageDAO();
    private ObservableList<Shortage> shortages = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        allVendors = new com.saitech.pos.dao.VendorDAO().getAllVendors();
        setupTable();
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
                    shortageDAO.updateStatus(item.getId(), "Cleared");
                    shortageVendorMap.remove(item);
                    loadShortages();
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : clearBtn);
            }
        });

        vendorSelectCol.setCellFactory(param -> new TableCell<>() {
            private final ComboBox<com.saitech.pos.model.Vendor> cb = new ComboBox<>(FXCollections.observableArrayList(allVendors));
            {
                cb.setConverter(new javafx.util.StringConverter<com.saitech.pos.model.Vendor>() {
                    @Override
                    public String toString(com.saitech.pos.model.Vendor v) { return v == null ? "Select Vendor..." : v.getName(); }
                    @Override
                    public com.saitech.pos.model.Vendor fromString(String s) { return null; }
                });
                cb.setMaxWidth(Double.MAX_VALUE);
            }

            @Override
            protected void updateItem(com.saitech.pos.model.Vendor item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || getIndex() < 0 || getIndex() >= getTableView().getItems().size()) {
                    setGraphic(null);
                } else {
                    Shortage s = getTableView().getItems().get(getIndex());
                    cb.setOnAction(null);
                    cb.setValue(shortageVendorMap.get(s));
                    cb.setOnAction(e -> {
                        com.saitech.pos.model.Vendor selected = cb.getValue();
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

    private void loadShortages() {
        shortageTable.setPlaceholder(new Label("Loading pending shortages..."));
        
        javafx.concurrent.Task<List<Shortage>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Shortage> call() throws Exception {
                return shortageDAO.getPendingShortages();
            }

            @Override
            protected void succeeded() {
                shortages.setAll(getValue());
                shortageTable.setItems(shortages);
                if (getValue().isEmpty()) {
                    shortageTable.setPlaceholder(new Label("No pending shortages found."));
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load shortages", getException());
                shortageTable.setPlaceholder(new Label("Error loading shortages."));
            }
        };

        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleProcess() {
        if (shortages.isEmpty()) {
            showAlert("No pending shortages to process.", Alert.AlertType.INFORMATION);
            return;
        }

        java.util.Map<com.saitech.pos.model.Vendor, java.util.List<Shortage>> groupedShortages = new java.util.HashMap<>();
        for (Shortage s : shortages) {
            com.saitech.pos.model.Vendor assignedVendor = shortageVendorMap.get(s);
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
                int successCount = 0;
                for (java.util.Map.Entry<com.saitech.pos.model.Vendor, java.util.List<Shortage>> entry : groupedShortages.entrySet()) {
                    String orderRef = shortageDAO.markShortagesOrdered(entry.getValue(), entry.getKey().getId());
                    if (orderRef != null) {
                        successCount++;
                    }
                }
                
                shortageVendorMap.clear();
                loadShortages();
                
                if (successCount > 0) {
                    showAlert("Successfully generated " + successCount + " Procurement Order(s).", Alert.AlertType.INFORMATION);
                } else {
                    showAlert("Could not create the procurement orders.", Alert.AlertType.ERROR);
                }
            }
        });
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
