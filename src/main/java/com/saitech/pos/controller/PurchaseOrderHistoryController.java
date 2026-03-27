package com.saitech.pos.controller;

import com.saitech.pos.dao.ShortageDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.stream.Collectors;

public class PurchaseOrderHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseOrderHistoryController.class);

    private record PurchaseOrderContext(List<Shortage> poItems, Vendor vendor) {}

    @FXML private TableView<Shortage> orderTable;
    @FXML private TableColumn<Shortage, String> orderRefCol;
    @FXML private TableColumn<Shortage, String> itemNameCol;
    @FXML private TableColumn<Shortage, Integer> qtyCol;
    @FXML private TableColumn<Shortage, String> vendorCol;
    @FXML private TableColumn<Shortage, String> dateCol;
    @FXML private TableColumn<Shortage, String> statusCol;
    @FXML private TextField searchField;

    private ShortageDAO shortageDAO = new ShortageDAO();
    private ObservableList<Shortage> allOrders = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        loadOrders();
    }

    private void setupTable() {
        orderRefCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getOrderRef() != null ? cell.getValue().getOrderRef() : "Direct"));
        itemNameCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getItemName()));
        qtyCol.setCellValueFactory(cell -> new SimpleIntegerProperty(
                Math.max(0, cell.getValue().getRequestedQty() - cell.getValue().getFulfilledQty())).asObject());
        vendorCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getVendorName() != null ? cell.getValue().getVendorName() : "No Vendor Assigned"));
        dateCol.setCellValueFactory(cell -> new SimpleStringProperty(
                (cell.getValue().getOrderedAt() != null ? cell.getValue().getOrderedAt() : cell.getValue().getCreatedAt())
                        .format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))));
        statusCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getStatus()));
        
        orderTable.setPlaceholder(new Label("No procurement orders found."));

        // Double-click to view details
        orderTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && orderTable.getSelectionModel().getSelectedItem() != null) {
                handleViewDetails();
            }
        });
    }

    @FXML
    private void handleViewDetails() {
        Shortage selected = orderTable.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        String details = "Item: " + selected.getItemName() + "\n" +
                        "Order Ref: " + (selected.getOrderRef() != null ? selected.getOrderRef() : "Direct Procurement") + "\n" +
                        "Requested Qty: " + selected.getRequestedQty() + "\n" +
                        "Fulfilled Qty: " + selected.getFulfilledQty() + "\n" +
                        "Vendor: " + (selected.getVendorName() != null ? selected.getVendorName() : "N/A") + "\n" +
                        "Ordered At: " + (selected.getOrderedAt() != null
                                ? selected.getOrderedAt().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                                : "Not ordered from queue") + "\n" +
                        "Last Receipt: " + (selected.getFulfilledAt() != null
                                ? selected.getFulfilledAt().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                                : "Pending receipt") + "\n" +
                        "Status: " + selected.getStatus();

        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Order Details");
        alert.setHeaderText(null);
        alert.setContentText(details);
        alert.showAndWait();
    }

    private void loadOrders() {
        javafx.concurrent.Task<List<Shortage>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<Shortage> call() throws Exception {
                return shortageDAO.getProcurementHistory();
            }

            @Override
            protected void succeeded() {
                allOrders.setAll(getValue());
                orderTable.setItems(allOrders);
            }

            @Override
            protected void failed() {
                logger.error("Failed to load ordered shortages", getException());
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleSearch() {
        String query = searchField.getText();
        if (query == null || query.isEmpty()) {
            orderTable.setItems(allOrders);
        } else {
            String lowerQuery = query.toLowerCase();
            List<Shortage> filtered = allOrders.stream()
                    .filter(o -> (o.getOrderRef() != null && o.getOrderRef().toLowerCase().contains(lowerQuery)) ||
                                 (o.getItemName() != null && o.getItemName().toLowerCase().contains(lowerQuery)) ||
                                 (o.getVendorName() != null && o.getVendorName().toLowerCase().contains(lowerQuery)))
                    .collect(Collectors.toList());
            orderTable.setItems(FXCollections.observableArrayList(filtered));
        }
    }

    @FXML
    private void handleReceiveAgainstPO() {
        Shortage selected = orderTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Please select a PO row first.", Alert.AlertType.WARNING);
            return;
        }
        String orderRef = selected.getOrderRef();
        if (orderRef == null || orderRef.isEmpty()) {
            showAlert("Selected item has no PO reference.", Alert.AlertType.WARNING);
            return;
        }

        // Only allow receiving against open POs (Ordered or Partially Fulfilled)
        if ("Fulfilled".equals(selected.getStatus()) || "Cleared".equals(selected.getStatus())) {
            showAlert("This PO is already fulfilled/cleared.", Alert.AlertType.INFORMATION);
            return;
        }

        setBusy(true);
        javafx.concurrent.Task<PurchaseOrderContext> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected PurchaseOrderContext call() {
                List<Shortage> poItems = shortageDAO.getShortagesByOrderRef(orderRef);
                Vendor vendor = null;
                if (selected.getVendorId() > 0) {
                    vendor = new VendorDAO().getVendorById(selected.getVendorId());
                }
                return new PurchaseOrderContext(poItems, vendor);
            }

            @Override
            protected void succeeded() {
                setBusy(false);
                PurchaseOrderContext context = getValue();
                if (context.poItems().isEmpty()) {
                    showAlert("No items found for PO " + orderRef, Alert.AlertType.WARNING);
                    return;
                }

                try {
                    FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/purchase.fxml"));
                    Parent page = loader.load();
                    PurchaseController purchaseController = loader.getController();

                    Stage stage = new Stage();
                    stage.setTitle("Procurement Entry — Receiving Against " + orderRef);
                    stage.initModality(Modality.WINDOW_MODAL);
                    stage.initOwner(orderTable.getScene().getWindow());
                    Scene scene = UiUtil.createStyledScene(getClass(), page);
                    stage.setScene(scene);
                    stage.setMaximized(true);
                    stage.setOnShown(e -> purchaseController.prefillFromPurchaseOrder(orderRef, context.vendor(), context.poItems()));
                    stage.show();
                } catch (Exception e) {
                    logger.error("Error opening Procurement Entry for PO: {}", orderRef, e);
                    showAlert("Could not open Procurement Entry: " + e.getMessage(), Alert.AlertType.ERROR);
                }
            }

            @Override
            protected void failed() {
                setBusy(false);
                logger.error("Failed to prepare Procurement Entry for PO: {}", orderRef, getException());
                showAlert("Could not open Procurement Entry: " + getException().getMessage(), Alert.AlertType.ERROR);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void setBusy(boolean busy) {
        if (searchField != null) {
            searchField.setDisable(busy);
        }
        if (orderTable != null) {
            orderTable.setDisable(busy);
        }
    }

    private void showAlert(String message, Alert.AlertType type) {
        Alert alert = new Alert(type);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    @FXML
    private void handleClose() {
        Stage stage = (Stage) orderTable.getScene().getWindow();
        stage.close();
    }
}
