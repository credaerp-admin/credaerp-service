package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseReturnDAO;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import com.saitech.pos.util.AppExecutor;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

public class PurchaseReturnHistoryController implements Initializable {
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML private TextField searchField;
    @FXML private DatePicker startDate;
    @FXML private DatePicker endDate;
    @FXML private TableView<PurchaseReturn> returnTable;
    @FXML private TableColumn<PurchaseReturn, String> returnNoCol;
    @FXML private TableColumn<PurchaseReturn, LocalDateTime> dateCol;
    @FXML private TableColumn<PurchaseReturn, String> documentTypeCol;
    @FXML private TableColumn<PurchaseReturn, String> claimStatusCol;
    @FXML private TableColumn<PurchaseReturn, String> ledgerImpactCol;
    @FXML private TableColumn<PurchaseReturn, String> vendorCol;
    @FXML private TableColumn<PurchaseReturn, BigDecimal> amountCol;
    @FXML private TableColumn<PurchaseReturn, String> reasonCol;
    @FXML private Button advanceStatusBtn;
    @FXML private Label paginationLabel;
    @FXML private Button prevPageBtn;
    @FXML private Button nextPageBtn;

    private PurchaseReturnDAO returnDAO = new PurchaseReturnDAO();
    private ObservableList<PurchaseReturn> returns = FXCollections.observableArrayList();
    private final AtomicLong searchRequestVersion = new AtomicLong();
    private int currentPage = 0;
    private int totalReturns = 0;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.can(
                com.saitech.pos.util.Permission.PURCHASE_RETURN)) return;
        setupTable();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());
        loadReturns();
    }

    private void setupTable() {
        returnNoCol.setCellValueFactory(new PropertyValueFactory<>("returnNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("returnDate"));
        documentTypeCol.setCellValueFactory(new PropertyValueFactory<>("documentType"));
        claimStatusCol.setCellValueFactory(new PropertyValueFactory<>("claimStatus"));
        ledgerImpactCol.setCellValueFactory(new PropertyValueFactory<>("ledgerImpactStatus"));
        vendorCol.setCellValueFactory(new PropertyValueFactory<>("vendorName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        amountCol.setCellFactory(com.saitech.pos.util.UiUtil.twoDecimalCellFactory());
        reasonCol.setCellValueFactory(new PropertyValueFactory<>("reason"));

        dateCol.setCellFactory(column -> new TableCell<PurchaseReturn, LocalDateTime>() {
            @Override
            protected void updateItem(LocalDateTime item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                } else {
                    setText(item.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
                }
            }
        });

        returnTable.setItems(returns);
        returnTable.getSelectionModel().selectedItemProperty().addListener((obs, oldValue, newValue) -> refreshActions());

        // Double-click to view details
        returnTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && returnTable.getSelectionModel().getSelectedItem() != null) {
                handleViewDetails();
            }
        });
        refreshActions();
    }

    @FXML
    private void handleSearch() {
        currentPage = 0;
        loadReturns();
    }

    private void loadReturns() {
        if (startDate.getValue() != null && endDate.getValue() != null
                && startDate.getValue().isAfter(endDate.getValue())) {
            showAlert("Invalid Date Range", "From Date cannot be later than To Date.");
            return;
        }

        String query = searchField != null ? searchField.getText() : null;
        java.time.LocalDate fromDate = startDate != null ? startDate.getValue() : null;
        java.time.LocalDate toDate = endDate != null ? endDate.getValue() : null;
        int offset = currentPage * ITEMS_PER_PAGE;
        long requestVersion = searchRequestVersion.incrementAndGet();

        returnTable.setPlaceholder(new Label("Loading procurement adjustments..."));
        setSearchBusy(true);

        record PurchaseReturnPage(List<PurchaseReturn> rows, int totalCount) {}

        javafx.concurrent.Task<PurchaseReturnPage> searchTask = new javafx.concurrent.Task<>() {
            @Override
            protected PurchaseReturnPage call() {
                CompletableFuture<List<PurchaseReturn>> rowsFuture = CompletableFuture.supplyAsync(
                        () -> returnDAO.getReturnsPageByCriteria(query, fromDate, toDate, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<Integer> countFuture = CompletableFuture.supplyAsync(
                        () -> returnDAO.getReturnsCountByCriteria(query, fromDate, toDate),
                        BACKGROUND_EXECUTOR);
                return new PurchaseReturnPage(rowsFuture.join(), countFuture.join());
            }

            @Override
            protected void succeeded() {
                if (requestVersion != searchRequestVersion.get()) {
                    return;
                }
                PurchaseReturnPage page = getValue();
                totalReturns = page.totalCount();
                returns.setAll(page.rows());
                returnTable.setPlaceholder(new Label("No procurement adjustments found."));
                updatePaginationUI();
                setSearchBusy(false);
                refreshActions();
            }

            @Override
            protected void failed() {
                if (requestVersion != searchRequestVersion.get()) {
                    return;
                }
                returnTable.setPlaceholder(new Label("Error loading procurement adjustments."));
                setSearchBusy(false);
                refreshActions();
                showAlert("Search Failed", "Could not load procurement adjustments.");
            }
        };
        AppExecutor.runTask(searchTask);
    }

    @FXML
    private void handleReset() {
        searchField.clear();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());
        currentPage = 0;
        loadReturns();
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadReturns();
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalReturns) {
            currentPage++;
            loadReturns();
        }
    }

    private void updatePaginationUI() {
        int start = totalReturns == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = totalReturns == 0 ? 0 : Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalReturns);
        if (paginationLabel != null) {
            paginationLabel.setText(String.format("Showing %d-%d of %d adjustments", start, end, totalReturns));
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(end >= totalReturns);
        }
    }

    @FXML
    private void handleViewDetails() {
        PurchaseReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a return record to view details.");
            return;
        }

        setSearchBusy(true);
        javafx.concurrent.Task<List<PurchaseReturnItem>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<PurchaseReturnItem> call() {
                return returnDAO.getReturnItems(selected.getId());
            }

            @Override
            protected void succeeded() {
                setSearchBusy(false);
                refreshActions();
                List<PurchaseReturnItem> items = getValue();
                StringBuilder sb = new StringBuilder("Items in Return: " + selected.getReturnNo() + "\n\n");
                sb.append("Type: ").append(selected.getDocumentType()).append("\n");
                sb.append("Status: ").append(selected.getClaimStatus()).append("\n");
                sb.append("Ledger Impact: ").append(selected.getLedgerImpactStatus()).append("\n");
                sb.append("Issue Type: ").append(selected.getIssueType() != null ? selected.getIssueType() : "-").append("\n");
                sb.append("Reference Invoice: ").append(selected.getPurchaseInvoiceNo() != null ? selected.getPurchaseInvoiceNo() : "N/A").append("\n");
                sb.append("Inventory Impact: ").append(selected.isUpdateInventory() ? "Stock deducted from inventory" : "Financial claim only").append("\n");
                if (selected.isDebitNote()) {
                    sb.append("Payable Adjustment: ").append(selected.isFinancialImpactApplied()
                            ? "Vendor payable already reduced"
                            : "Vendor payable will reduce only after claim settlement").append("\n");
                }
                sb.append("\n");
                for (PurchaseReturnItem item : items) {
                    sb.append(item.getItemName()).append(" (Batch: ").append(item.getBatchNo())
                            .append(") - Qty: ").append(item.getQuantity())
                            .append(", Rate: ").append(item.getRate()).append("\n");
                }

                Alert alert = new Alert(Alert.AlertType.INFORMATION);
                alert.setTitle("Return Details");
                alert.setHeaderText("Return No: " + selected.getReturnNo());
                alert.setContentText(sb.toString());
                alert.showAndWait();
            }

            @Override
            protected void failed() {
                setSearchBusy(false);
                refreshActions();
                showAlert("Error", "Could not load return details.");
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handlePrint() {
        PurchaseReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a return record to print.");
            return;
        }

        if (selected.getItems() != null && !selected.getItems().isEmpty()) {
            com.saitech.pos.util.PrinterUtil.printPurchaseReturn(selected);
            return;
        }

        setSearchBusy(true);
        javafx.concurrent.Task<List<PurchaseReturnItem>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<PurchaseReturnItem> call() {
                return returnDAO.getReturnItems(selected.getId());
            }

            @Override
            protected void succeeded() {
                setSearchBusy(false);
                refreshActions();
                selected.setItems(getValue());
                com.saitech.pos.util.PrinterUtil.printPurchaseReturn(selected);
            }

            @Override
            protected void failed() {
                setSearchBusy(false);
                refreshActions();
                showAlert("Print Failed", "Could not load return items for printing.");
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleAdvanceStatus() {
        PurchaseReturn selected = returnTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a debit note to update claim status.");
            return;
        }
        if (!selected.isDebitNote()) {
            showAlert("Not Applicable", "Only supplier debit notes support claim status progression.");
            return;
        }

        String nextStatus = PurchaseReturnDAO.nextClaimStatus(selected.getClaimStatus());
        if (nextStatus.equalsIgnoreCase(selected.getClaimStatus())) {
            showAlert("No Further Status", "This debit note is already in its final status.");
            return;
        }

        javafx.concurrent.Task<Boolean> updateTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                return returnDAO.updateClaimStatus(selected.getId(), nextStatus);
            }

            @Override
            protected void succeeded() {
                if (Boolean.TRUE.equals(getValue())) {
                    selected.setClaimStatus(nextStatus);
                    if (PurchaseReturnDAO.isClaimFinanciallySettled(nextStatus)) {
                        selected.setFinancialImpactApplied(true);
                    }
                    returnTable.refresh();
                    refreshActions();
                    String message = "Debit note " + selected.getReturnNo() + " moved to " + nextStatus + ".";
                    if (selected.isFinancialImpactApplied()) {
                        message += " Vendor payable impact is now applied.";
                    }
                    showAlert("Status Updated", message);
                } else {
                    showAlert("Update Failed", "Could not update the claim status.");
                }
            }

            @Override
            protected void failed() {
                showAlert("Update Failed", "Could not update the claim status: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(updateTask);
    }

    private void refreshActions() {
        if (advanceStatusBtn == null) {
            return;
        }
        PurchaseReturn selected = returnTable != null ? returnTable.getSelectionModel().getSelectedItem() : null;
        boolean actionable = selected != null && selected.isDebitNote()
                && !PurchaseReturnDAO.nextClaimStatus(selected.getClaimStatus()).equalsIgnoreCase(selected.getClaimStatus());
        advanceStatusBtn.setDisable(!actionable);
        if (selected == null || !selected.isDebitNote()) {
            advanceStatusBtn.setText("Advance Claim Status");
        } else {
            advanceStatusBtn.setText("Move to " + PurchaseReturnDAO.nextClaimStatus(selected.getClaimStatus()));
        }
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void setSearchBusy(boolean busy) {
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (startDate != null) {
            startDate.setDisable(busy);
        }
        if (endDate != null) {
            endDate.setDisable(busy);
        }
        if (returnTable != null) {
            returnTable.setDisable(busy);
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(busy || currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(busy || ((currentPage + 1) * ITEMS_PER_PAGE >= totalReturns));
        }
    }
}
