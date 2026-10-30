package com.saitech.pos.controller;

import com.saitech.pos.dao.ShortageDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Shortage;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.UiUtil;
import javafx.animation.PauseTransition;
import javafx.beans.property.SimpleIntegerProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.util.Duration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

public class PurchaseOrderHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseOrderHistoryController.class);
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    private record PurchaseOrderContext(List<Shortage> poItems, Vendor vendor) {}
    private record ProcurementPage(List<Shortage> rows, int totalCount) {}

    @FXML private TableView<Shortage> orderTable;
    @FXML private TableColumn<Shortage, String> orderRefCol;
    @FXML private TableColumn<Shortage, String> itemNameCol;
    @FXML private TableColumn<Shortage, Integer> qtyCol;
    @FXML private TableColumn<Shortage, String> vendorCol;
    @FXML private TableColumn<Shortage, String> dateCol;
    @FXML private TableColumn<Shortage, String> statusCol;
    @FXML private TextField searchField;
    @FXML private Label paginationLabel;
    @FXML private Button prevPageBtn;
    @FXML private Button nextPageBtn;

    private ShortageDAO shortageDAO = new ShortageDAO();
    private PauseTransition searchDebounce;
    private int currentPage = 0;
    private int totalOrders = 0;
    private long loadRequestId = 0;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        setupSearch();
        loadOrdersAsync(0);
    }

    private void setupTable() {
        orderTable.setEditable(true);
        orderRefCol.setCellValueFactory(cell -> new SimpleStringProperty(
                cell.getValue().getOrderRef() != null ? cell.getValue().getOrderRef() : "Direct"));
        itemNameCol.setCellValueFactory(cell -> new SimpleStringProperty(cell.getValue().getItemName()));
        
        qtyCol.setCellValueFactory(cell -> new SimpleIntegerProperty(
                Math.max(0, cell.getValue().getRequestedQty() - cell.getValue().getFulfilledQty())).asObject());
        qtyCol.setCellFactory(javafx.scene.control.cell.TextFieldTableCell.forTableColumn(new javafx.util.converter.IntegerStringConverter()));
        qtyCol.setOnEditCommit(event -> {
            Shortage shortage = event.getRowValue();
            Integer newOpenQty = event.getNewValue();
            if (newOpenQty != null && newOpenQty >= 0) {
                int newRequestedQty = shortage.getFulfilledQty() + newOpenQty;
                shortage.setRequestedQty(newRequestedQty);
                shortageDAO.updateRequestedQty(shortage.getId(), newRequestedQty);
                
                // Refresh table if needed so it displays the correct math
                orderTable.refresh();
            } else {
                orderTable.refresh();
                showAlert("Quantity must be greater than or equal to 0.", Alert.AlertType.WARNING);
            }
        });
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

    private void setupSearch() {
        searchDebounce = new PauseTransition(Duration.millis(300));
        searchDebounce.setOnFinished(event -> {
            currentPage = 0;
            loadOrdersAsync(0);
        });
        if (searchField != null) {
            searchField.textProperty().addListener((obs, oldVal, newVal) -> searchDebounce.playFromStart());
        }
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

    private void loadOrdersAsync(int pageIndex) {
        final long requestId = ++loadRequestId;
        final String query = searchField != null ? searchField.getText() : null;
        final int offset = Math.max(0, pageIndex) * ITEMS_PER_PAGE;

        orderTable.setPlaceholder(new Label("Loading procurement orders..."));
        setBusy(true);

        javafx.concurrent.Task<ProcurementPage> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected ProcurementPage call() {
                CompletableFuture<List<Shortage>> rowsFuture = CompletableFuture.supplyAsync(
                        () -> shortageDAO.getProcurementHistoryPage(query, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<Integer> countFuture = CompletableFuture.supplyAsync(
                        () -> shortageDAO.getProcurementHistoryCount(query),
                        BACKGROUND_EXECUTOR);
                return new ProcurementPage(rowsFuture.join(), countFuture.join());
            }

            @Override
            protected void succeeded() {
                if (requestId != loadRequestId) {
                    return;
                }
                ProcurementPage page = getValue();
                currentPage = pageIndex;
                totalOrders = page.totalCount();
                orderTable.getItems().setAll(page.rows());
                if (page.rows().isEmpty()) {
                    orderTable.setPlaceholder(new Label("No procurement orders found."));
                }
                updatePaginationUI();
                setBusy(false);
            }

            @Override
            protected void failed() {
                if (requestId != loadRequestId) {
                    return;
                }
                logger.error("Failed to load ordered shortages", getException());
                orderTable.setPlaceholder(new Label("Could not load procurement orders."));
                updatePaginationUI();
                setBusy(false);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void updatePaginationUI() {
        int start = totalOrders == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = totalOrders == 0 ? 0 : Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalOrders);
        if (paginationLabel != null) {
            paginationLabel.setText(String.format("Showing %d-%d of %d orders", start, end, totalOrders));
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(end >= totalOrders);
        }
    }

    @FXML
    private void handleSearch() {
        currentPage = 0;
        loadOrdersAsync(0);
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            loadOrdersAsync(currentPage - 1);
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalOrders) {
            loadOrdersAsync(currentPage + 1);
        }
    }

    @FXML
    private void handlePrintPO() {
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
        
        List<Shortage> poItems = shortageDAO.getShortagesByOrderRef(orderRef);
        if (poItems == null || poItems.isEmpty()) {
            showAlert("No items found for PO " + orderRef, Alert.AlertType.WARNING);
            return;
        }

        com.saitech.pos.model.Vendor vendor = null;
        if (selected.getVendorId() > 0) {
            vendor = new com.saitech.pos.dao.VendorDAO().getVendorById(selected.getVendorId());
        }
        
        String currentUser = "System";
        if (com.saitech.pos.util.SessionManager.getCurrentUser() != null) {
            currentUser = com.saitech.pos.util.SessionManager.getCurrentUser().getUsername();
        }
        setBusy(true);
        com.saitech.pos.util.PrinterUtil.printPurchaseOrder(orderRef, poItems, vendor, currentUser, success -> {
            javafx.application.Platform.runLater(() -> {
                setBusy(false);
                if (Boolean.TRUE.equals(success)) {
                    showAlert("Purchase Order " + orderRef + " has been sent to the printer.", Alert.AlertType.INFORMATION);
                } else {
                    showAlert("Printing was cancelled or failed for PO " + orderRef + ".", Alert.AlertType.WARNING);
                }
            });
        });
    }

    @FXML
    private void handleExportPdfPO() {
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

        List<Shortage> poItems = shortageDAO.getShortagesByOrderRef(orderRef);
        if (poItems == null || poItems.isEmpty()) {
            showAlert("No items found for PO " + orderRef, Alert.AlertType.WARNING);
            return;
        }

        com.saitech.pos.model.Vendor vendor = null;
        if (selected.getVendorId() > 0) {
            vendor = new com.saitech.pos.dao.VendorDAO().getVendorById(selected.getVendorId());
        }

        String currentUser = com.saitech.pos.util.SessionManager.getCurrentUser() != null
                ? com.saitech.pos.util.SessionManager.getCurrentUser().getUsername() : "System";

        com.saitech.pos.util.PrinterUtil.exportPurchaseOrderToPdf(orderRef, poItems, vendor, currentUser, success -> {});
    }

    @FXML
    private void handleWhatsAppPO() {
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
        
        List<Shortage> poItems = shortageDAO.getShortagesByOrderRef(orderRef);
        if (poItems == null || poItems.isEmpty()) {
            showAlert("No items found for PO " + orderRef, Alert.AlertType.WARNING);
            return;
        }

        com.saitech.pos.model.Vendor vendor = null;
        if (selected.getVendorId() > 0) {
            vendor = new com.saitech.pos.dao.VendorDAO().getVendorById(selected.getVendorId());
        }
        if (vendor == null) {
            showAlert("Vendor not found for this PO. Please assign a vendor before ordering.", Alert.AlertType.WARNING);
            return;
        }
        if (vendor.getPhone() == null || vendor.getPhone().trim().isEmpty()) {
            showAlert("Vendor '" + vendor.getName() + "' does not have a phone number configured in Vendor Master.", Alert.AlertType.WARNING);
            return;
        }
        
        String currentUser = com.saitech.pos.util.SessionManager.getCurrentUser() != null ? com.saitech.pos.util.SessionManager.getCurrentUser().getUsername() : "System";
        com.saitech.pos.util.WhatsAppUtil.sendPOViaWhatsApp(poItems, vendor, orderRef, currentUser);
    }

    @FXML
    private void handleChangeVendor() {
        Shortage selected = orderTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Please select an order row to change its vendor.", Alert.AlertType.WARNING);
            return;
        }

        if ("Fulfilled".equals(selected.getStatus()) || "Cleared".equals(selected.getStatus())) {
            showAlert("Cannot change vendor for a fulfilled or cleared order.", Alert.AlertType.WARNING);
            return;
        }

        setBusy(true);
        AppExecutor.execute(() -> {
            List<Vendor> vendors = new VendorDAO().getAllVendors();
            javafx.application.Platform.runLater(() -> {
                setBusy(false);
                if (vendors.isEmpty()) {
                    showAlert("No vendors found in Vendor Master.", Alert.AlertType.WARNING);
                    return;
                }

                Vendor defaultSelection = vendors.stream()
                        .filter(v -> v.getId() == selected.getVendorId())
                        .findFirst()
                        .orElse(vendors.get(0));

                ChoiceDialog<Vendor> dialog = new ChoiceDialog<>(defaultSelection, vendors);
                dialog.setTitle("Change Suggested Vendor");
                dialog.setHeaderText("Item: " + selected.getItemName() + "\nPO Ref: " + (selected.getOrderRef() != null ? selected.getOrderRef() : "Direct"));
                dialog.setContentText("Select Vendor:");

                @SuppressWarnings("unchecked")
                ComboBox<Vendor> combo = (ComboBox<Vendor>) dialog.getDialogPane().lookup(".combo-box");
                if (combo != null) {
                    combo.setConverter(new javafx.util.StringConverter<>() {
                        @Override public String toString(Vendor v) { return v == null ? "" : v.getName(); }
                        @Override public Vendor fromString(String s) { return null; }
                    });
                }

                dialog.showAndWait().ifPresent(chosenVendor -> {
                    if (chosenVendor != null && chosenVendor.getId() != selected.getVendorId()) {
                        shortageDAO.updateVendor(selected.getId(), chosenVendor.getId());
                        selected.setVendorId(chosenVendor.getId());
                        selected.setVendorName(chosenVendor.getName());
                        orderTable.refresh();
                        showAlert("Suggested vendor updated to: " + chosenVendor.getName(), Alert.AlertType.INFORMATION);
                    }
                });
            });
        });
    }

    @FXML
    private void handleRevertItem() {
        Shortage selected = orderTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Please select an item to revert.", Alert.AlertType.WARNING);
            return;
        }
        if (shortageDAO.revertShortageToPending(selected.getId())) {
            showAlert("Item reverted to Pending Shortage successfully.", Alert.AlertType.INFORMATION);
            loadOrdersAsync(currentPage);
        } else {
            showAlert("Failed to revert item.", Alert.AlertType.ERROR);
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
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (orderTable != null) {
            orderTable.setDisable(busy);
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(busy || currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(busy || (currentPage + 1) * ITEMS_PER_PAGE >= totalOrders);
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
