package com.saitech.pos.controller;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.service.IRNQueueService;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.ChoiceDialog;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDateTime;
import java.util.List;
import java.util.ResourceBundle;

public class EInvoiceController implements Initializable {

    @FXML private TableView<SaleInvoice> invoiceTable;
    @FXML private TableColumn<SaleInvoice, String> invoiceNoCol;
    @FXML private TableColumn<SaleInvoice, LocalDateTime> dateCol;
    @FXML private TableColumn<SaleInvoice, String> customerCol;
    @FXML private TableColumn<SaleInvoice, BigDecimal> amountCol;
    @FXML private TableColumn<SaleInvoice, String> statusCol;
    @FXML private TableColumn<SaleInvoice, String> ackNoCol;
    @FXML private TableColumn<SaleInvoice, Integer> retryCol;
    @FXML private TableColumn<SaleInvoice, Void> actionCol;

    @FXML private TextField searchField;
    @FXML private ComboBox<String> statusFilter;
    @FXML private Label countLabel;

    private final SaleDAO saleDAO = new SaleDAO();
    private final IRNQueueService queueService = new IRNQueueService();
    private final ObservableList<SaleInvoice> masterList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.E_INVOICE, null)
                || !com.saitech.pos.util.LicenseManager.hasFeature(
                com.saitech.pos.model.LicenseFeature.E_INVOICE)) return;
        setupTable();
        setupFilters();
        loadData();
    }

    private void setupTable() {
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("invoiceDate"));
        customerCol.setCellValueFactory(new PropertyValueFactory<>("customerName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        amountCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        statusCol.setCellValueFactory(new PropertyValueFactory<>("irnStatus"));
        ackNoCol.setCellValueFactory(new PropertyValueFactory<>("ackNo"));
        retryCol.setCellValueFactory(new PropertyValueFactory<>("irnRetryCount"));

        statusCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(item);
                    if ("SUCCESS".equals(item)) {
                        setStyle("-fx-text-fill: #166534; -fx-font-weight: bold;");
                    } else if ("FAILED".equals(item)) {
                        setStyle("-fx-text-fill: #991b1b; -fx-font-weight: bold;");
                    } else {
                        setStyle("-fx-text-fill: #854d0e; -fx-font-weight: bold;");
                    }
                }
            }
        });

        actionCol.setCellFactory(column -> new TableCell<>() {
            private final Button retryBtn = new Button("🔄 Retry");
            private final Button cancelBtn = new Button("❌ Cancel");
            private final Button viewBtn = new Button("👁 View");
            private final HBox container = new HBox(5, retryBtn, cancelBtn, viewBtn);
            {
                retryBtn.getStyleClass().add("btn-primary");
                cancelBtn.getStyleClass().add("btn-danger");
                viewBtn.getStyleClass().add("btn-secondary");
                
                retryBtn.setOnAction(e -> {
                    SaleInvoice inv = getTableView().getItems().get(getIndex());
                    handleRetry(inv);
                });

                cancelBtn.setOnAction(e -> {
                    SaleInvoice inv = getTableView().getItems().get(getIndex());
                    handleCancel(inv);
                });

                viewBtn.setOnAction(e -> {
                    SaleInvoice inv = getTableView().getItems().get(getIndex());
                    handleViewDetails(inv);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) setGraphic(null);
                else {
                    SaleInvoice inv = getTableView().getItems().get(getIndex());
                    retryBtn.setDisable("SUCCESS".equals(inv.getIrnStatus()));
                    cancelBtn.setVisible("SUCCESS".equals(inv.getIrnStatus()));
                    setGraphic(container);
                }
            }
        });
    }

    private void setupFilters() {
        statusFilter.setItems(FXCollections.observableArrayList("All", "PENDING", "SUCCESS", "FAILED"));
        statusFilter.setValue("All");

        FilteredList<SaleInvoice> filteredData = new FilteredList<>(masterList, p -> true);

        searchField.textProperty().addListener((observable, oldValue, newValue) -> {
            applyFilters(filteredData, newValue, statusFilter.getValue());
        });

        statusFilter.valueProperty().addListener((observable, oldValue, newValue) -> {
            applyFilters(filteredData, searchField.getText(), newValue);
        });

        invoiceTable.setItems(filteredData);
    }

    private void applyFilters(FilteredList<SaleInvoice> filteredData, String searchText, String status) {
        filteredData.setPredicate(inv -> {
            boolean matchesSearch = searchText == null || searchText.isEmpty() ||
                    inv.getInvoiceNo().toLowerCase().contains(searchText.toLowerCase()) ||
                    inv.getCustomerName().toLowerCase().contains(searchText.toLowerCase());

            boolean matchesStatus = status == null || "All".equals(status) || status.equals(inv.getIrnStatus());

            return matchesSearch && matchesStatus;
        });
        countLabel.setText("Showing " + filteredData.size() + " invoices");
    }

    private void loadData() {
        AppExecutor.execute(() -> {
            // Loading recent B2B invoices
            List<SaleInvoice> list = saleDAO.getRecentB2BInvoices(100);
            Platform.runLater(() -> {
                masterList.setAll(list);
                countLabel.setText("Showing " + masterList.size() + " invoices");
            });
        });
    }

    @FXML
    private void handleRefresh() {
        loadData();
    }

    @FXML
    private void handleProcessQueue() {
        AppExecutor.execute(() -> {
            queueService.processPendingInvoices();
            Platform.runLater(() -> {
                AlertUtil.showInfo("Queue Processed", "Background IRN generation attempt completed.");
                loadData();
            });
        });
    }

    @FXML
    private void handleRetryAllFailed() {
        AppExecutor.execute(() -> {
            List<SaleInvoice> failed = masterList.stream()
                    .filter(inv -> "FAILED".equals(inv.getIrnStatus()))
                    .toList();
            if (failed.isEmpty()) {
                Platform.runLater(() -> AlertUtil.showInfo("No Failed Invoices", "No failed IRNs found in current view."));
                return;
            }
            
            Platform.runLater(() -> AlertUtil.showInfo("Processing", "Bulk retry initiated for " + failed.size() + " invoices."));
            for (SaleInvoice inv : failed) {
                queueService.processInvoice(inv);
            }
            Platform.runLater(this::loadData);
        });
    }

    private void handleRetry(SaleInvoice invoice) {
        AppExecutor.execute(() -> {
            queueService.processInvoice(invoice);
            Platform.runLater(() -> {
                loadData();
                // Task 4: Actionable messages
                SaleInvoice updated = saleDAO.getInvoiceById(invoice.getId());
                if ("FAILED".equals(updated.getIrnStatus())) {
                    AlertUtil.showError("IRN Generation Failed", 
                        "Reason: " + updated.getIrnErrorMsg() + "\n\nSuggested Action: Check GSTIN/HSN and Retry.");
                }
            });
        });
    }

    private void handleCancel(SaleInvoice invoice) {
        if (invoice.getIrn() == null) return;
        
        // 24-hour check (simplified for mock)
        
        List<String> reasons = List.of("1: Duplicate", "2: Data Entry Mistake", "3: Order Cancelled", "4: Others");
        ChoiceDialog<String> dialog = new ChoiceDialog<>(reasons.get(0), reasons);
        dialog.setTitle("Cancel IRN");
        dialog.setHeaderText("Reason for cancelling IRN for " + invoice.getInvoiceNo());
        dialog.setContentText("Select Reason:");

        dialog.showAndWait().ifPresent(selected -> {
            String reasonCode = selected.split(":")[0];
            
            TextInputDialog remarkDialog = new TextInputDialog();
            remarkDialog.setTitle("Cancel Remark");
            remarkDialog.setHeaderText("Enter cancellation remark");
            remarkDialog.setContentText("Remark:");
            
            remarkDialog.showAndWait().ifPresent(remark -> {
                AppExecutor.execute(() -> {
                    com.saitech.pos.dto.einvoice.EInvoiceCancelRequest req = new com.saitech.pos.dto.einvoice.EInvoiceCancelRequest();
                    req.setIrn(invoice.getIrn());
                    req.setCnlRsn(reasonCode);
                    req.setCnlRem(remark);
                    
                    boolean success = new com.saitech.pos.service.IRNApiService().cancelIRN(req);
                    if (success) {
                        new com.saitech.pos.dao.SaleDAO().updateIrnStatus(invoice.getId(), "CANCELLED", "Cancelled: " + remark);
                        Platform.runLater(() -> {
                            AlertUtil.showInfo("Cancelled", "IRN cancelled successfully.");
                            loadData();
                        });
                    } else {
                        Platform.runLater(() -> AlertUtil.showError("Failed", "Could not cancel IRN."));
                    }
                });
            });
        });
    }

    private void handleViewDetails(SaleInvoice invoice) {
        // Reuse logic from InvoiceHistoryController or show a simple alert
        AlertUtil.showInfo("Invoice Details: " + invoice.getInvoiceNo(), 
            "Customer: " + invoice.getCustomerName() + "\n" +
            "Amount: " + invoice.getNetAmount() + "\n" +
            "IRN Status: " + invoice.getIrnStatus() + "\n" +
            "IRN: " + (invoice.getIrn() != null ? invoice.getIrn() : "N/A") + "\n\n" +
            "To edit this invoice, please go to 'Invoice History', cancel it, and create a new one.");
    }
}
