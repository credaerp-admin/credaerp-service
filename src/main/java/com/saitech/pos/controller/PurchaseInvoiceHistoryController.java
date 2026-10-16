package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorPaymentDAO;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.AppExecutor;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicLong;

public class PurchaseInvoiceHistoryController implements Initializable {
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

    @FXML private TextField searchField;
    @FXML private DatePicker startDate;
    @FXML private DatePicker endDate;
    @FXML private TableView<PurchaseInvoice> purchaseTable;
    @FXML private TableColumn<PurchaseInvoice, String> invoiceNoCol;
    @FXML private TableColumn<PurchaseInvoice, LocalDate> dateCol;
    @FXML private TableColumn<PurchaseInvoice, String> vendorCol;
    @FXML private TableColumn<PurchaseInvoice, BigDecimal> amountCol;
    @FXML private TableColumn<PurchaseInvoice, BigDecimal> paidCol;
    @FXML private TableColumn<PurchaseInvoice, BigDecimal> balanceCol;
    @FXML private TableColumn<PurchaseInvoice, String> statusCol;
    @FXML private Label paginationLabel;
    @FXML private Button prevPageBtn;
    @FXML private Button nextPageBtn;

    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    private VendorPaymentDAO vendorPaymentDAO = new VendorPaymentDAO();
    private ObservableList<PurchaseInvoice> purchaseInvoices = FXCollections.observableArrayList();
    private final AtomicLong searchRequestVersion = new AtomicLong();
    private int currentPage = 0;
    private int totalInvoices = 0;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());
        loadInvoices();
    }

    private void setupTable() {
        invoiceNoCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getInvoiceNo()));
        dateCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getInvoiceDate()));
        vendorCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getVendorName()));
        amountCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(cellData.getValue().getNetAmount()));
        paidCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(safeAmount(cellData.getValue().getPaidAmount())));
        balanceCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleObjectProperty<>(safeAmount(cellData.getValue().getBalanceAmount())));
        statusCol.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getPaymentStatus()));

        purchaseTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        purchaseTable.setItems(purchaseInvoices);

        // Double-click to view details
        purchaseTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && purchaseTable.getSelectionModel().getSelectedItem() != null) {
                handleViewDetails();
            }
        });

        // Enable Ctrl+C / Cmd+C to copy selected row
        purchaseTable.setOnKeyPressed(event -> {
            if (new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.C, javafx.scene.input.KeyCombination.SHORTCUT_DOWN).match(event)) {
                copySelectionToClipboard(purchaseTable);
            }
        });
    }

    private void copySelectionToClipboard(TableView<?> table) {
        StringBuilder clipboardString = new StringBuilder();
        ObservableList<?> selectedItems = table.getSelectionModel().getSelectedItems();
        for (Object item : selectedItems) {
            if (item instanceof PurchaseInvoice) {
                PurchaseInvoice inv = (PurchaseInvoice) item;
                clipboardString.append(inv.getInvoiceNo()).append("\t")
                               .append(inv.getInvoiceDate()).append("\t")
                               .append(inv.getVendorName()).append("\t")
                               .append(safeAmount(inv.getNetAmount())).append("\t")
                               .append(safeAmount(inv.getPaidAmount())).append("\t")
                               .append(safeAmount(inv.getBalanceAmount())).append("\t")
                               .append(inv.getPaymentStatus()).append("\n");
            }
        }
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(clipboardString.toString());
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
    }

    @FXML
    private void handleSearch() {
        currentPage = 0;
        loadInvoices();
    }

    private void loadInvoices() {
        if (startDate.getValue() != null && endDate.getValue() != null
                && startDate.getValue().isAfter(endDate.getValue())) {
            showAlert("Invalid Date Range", "From Date cannot be later than To Date.");
            return;
        }

        String query = searchField != null ? searchField.getText() : null;
        LocalDate fromDate = startDate != null ? startDate.getValue() : null;
        LocalDate toDate = endDate != null ? endDate.getValue() : null;
        LocalDateTime fromDateTime = fromDate != null ? fromDate.atStartOfDay() : LocalDate.now().minusDays(30).atStartOfDay();
        LocalDateTime toDateTime = toDate != null ? toDate.atTime(LocalTime.MAX) : LocalDate.now().atTime(LocalTime.MAX);
        int offset = currentPage * ITEMS_PER_PAGE;
        long requestVersion = searchRequestVersion.incrementAndGet();

        purchaseTable.setPlaceholder(new Label("Loading procurement invoices..."));
        setSearchBusy(true);

        record PurchaseInvoicePage(List<PurchaseInvoice> rows, int totalCount) {}

        javafx.concurrent.Task<PurchaseInvoicePage> searchTask = new javafx.concurrent.Task<>() {
            @Override
            protected PurchaseInvoicePage call() {
                CompletableFuture<List<PurchaseInvoice>> rowsFuture = CompletableFuture.supplyAsync(
                        () -> purchaseDAO.getPurchaseInvoicesPage(query, fromDateTime, toDateTime, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<Integer> countFuture = CompletableFuture.supplyAsync(
                        () -> purchaseDAO.getInvoiceCount(query != null ? query : "", fromDateTime, toDateTime),
                        BACKGROUND_EXECUTOR);
                return new PurchaseInvoicePage(rowsFuture.join(), countFuture.join());
            }

            @Override
            protected void succeeded() {
                if (requestVersion != searchRequestVersion.get()) {
                    return;
                }
                PurchaseInvoicePage page = getValue();
                totalInvoices = page.totalCount();
                purchaseInvoices.setAll(page.rows());
                purchaseTable.setPlaceholder(new Label("No procurement invoices found."));
                updatePaginationUI();
                setSearchBusy(false);
            }

            @Override
            protected void failed() {
                if (requestVersion != searchRequestVersion.get()) {
                    return;
                }
                purchaseTable.setPlaceholder(new Label("Error loading procurement invoices."));
                setSearchBusy(false);
                showAlert("Search Failed", "Could not load procurement invoices.");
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
        loadInvoices();
    }

    @FXML
    private void handlePreviousPage() {
        if (currentPage > 0) {
            currentPage--;
            loadInvoices();
        }
    }

    @FXML
    private void handleNextPage() {
        if ((currentPage + 1) * ITEMS_PER_PAGE < totalInvoices) {
            currentPage++;
            loadInvoices();
        }
    }

    private void updatePaginationUI() {
        int start = totalInvoices == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = totalInvoices == 0 ? 0 : Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalInvoices);
        if (paginationLabel != null) {
            paginationLabel.setText(String.format("Showing %d-%d of %d invoices", start, end, totalInvoices));
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(end >= totalInvoices);
        }
    }

    @FXML
    private void handleViewDetails() {
        PurchaseInvoice selected = purchaseTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a purchase invoice to view details.");
            return;
        }

        // Local record to hold both items and payments from the background task
        record InvoiceDetails(List<PurchaseItem> items, List<VendorPayment> payments) {}

        // Fetch invoice details, items, and payments asynchronously to avoid UI freezing
        javafx.concurrent.Task<InvoiceDetails> fetchTask = new javafx.concurrent.Task<>() {
            @Override
            protected InvoiceDetails call() throws Exception {
                List<PurchaseItem> items = purchaseDAO.getItemsByPurchaseId(selected.getId());
                List<VendorPayment> payments = vendorPaymentDAO.getPaymentsByInvoice(selected.getId());
                return new InvoiceDetails(items, payments);
            }

            @Override
            protected void succeeded() {
                InvoiceDetails details = getValue();
                showDetailsDialog(selected, details.items(), details.payments());
            }

            @Override
            protected void failed() {
                showAlert("Error", "Could not load invoice items and payments.");
            }
        };
        AppExecutor.runTask(fetchTask);
    }

    private void showDetailsDialog(PurchaseInvoice selected, List<PurchaseItem> items, List<VendorPayment> payments) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== INVOICE DETAILS ===\n");
        sb.append("Invoice No     : ").append(selected.getInvoiceNo() != null ? selected.getInvoiceNo() : "-").append("\n");
        sb.append("Date           : ").append(selected.getInvoiceDate() != null ? selected.getInvoiceDate() : "-").append("\n");
        sb.append("Vendor         : ").append(selected.getVendorName() != null ? selected.getVendorName() : "-").append("\n");
        sb.append("Payment Mode   : ").append(selected.getPaymentMode() != null ? selected.getPaymentMode() : "-").append("\n");
        sb.append("Payment Status : ").append(selected.getPaymentStatus() != null ? selected.getPaymentStatus() : "-").append("\n");
        sb.append("Notes          : ").append(selected.getNotes() != null ? selected.getNotes() : "").append("\n\n");
        
        sb.append("=== FINANCIALS ===\n");
        sb.append("Total Amount   : Rs. ").append(selected.getTotalAmount() != null ? selected.getTotalAmount() : "0.00").append("\n");
        sb.append("Tax Amount     : Rs. ").append(selected.getTaxAmount() != null ? selected.getTaxAmount() : "0.00").append("\n");
        
        BigDecimal discAmt = selected.getDiscountAmount() != null ? selected.getDiscountAmount() : BigDecimal.ZERO;
        BigDecimal discPct = selected.getDiscountPercent() != null ? selected.getDiscountPercent() : BigDecimal.ZERO;
        sb.append("Discount       : Rs. ").append(discAmt).append(" (").append(discPct).append("%)\n");
        sb.append("Net Amount     : Rs. ").append(selected.getNetAmount() != null ? selected.getNetAmount() : "0.00").append("\n\n");
        sb.append("Paid Amount    : Rs. ").append(safeAmount(selected.getPaidAmount())).append("\n");
        sb.append("Balance Amount : Rs. ").append(safeAmount(selected.getBalanceAmount())).append("\n\n");

        sb.append("=== SPLIT PAYMENT HISTORY ===\n");
        BigDecimal paidOnInvoice = safeAmount(selected.getPaidAmount());
        if (payments != null && !payments.isEmpty()) {
            sb.append(String.format("%-12s | %-12s | %-15s | %s\n", "Date", "Amount", "Mode", "Notes"));
            sb.append("-".repeat(80)).append("\n");
            BigDecimal totalVendorPayments = BigDecimal.ZERO;
            for (VendorPayment p : payments) {
                sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        p.getPaymentDate(),
                        safeAmount(p.getAmount()),
                        p.getPaymentMode(),
                        p.getNotes() != null ? p.getNotes() : ""));
                totalVendorPayments = totalVendorPayments.add(safeAmount(p.getAmount()));
            }

            // Note: If initial payment at creation was larger than total split payments, show it
            if (paidOnInvoice.compareTo(totalVendorPayments) > 0) {
                 BigDecimal diff = paidOnInvoice.subtract(totalVendorPayments);
                 sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        selected.getInvoiceDate(),
                        diff,
                        selected.getPaymentMode() != null ? selected.getPaymentMode() : "Unknown",
                        "Initial Payment at Invoice Creation"));
            }
        } else {
            if (paidOnInvoice.compareTo(BigDecimal.ZERO) > 0) {
                 sb.append(String.format("%-12s | %-12s | %-15s | %s\n", "Date", "Amount", "Mode", "Notes"));
                 sb.append("-".repeat(80)).append("\n");
                 sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        selected.getInvoiceDate(),
                        paidOnInvoice,
                        selected.getPaymentMode() != null ? selected.getPaymentMode() : "Unknown",
                        "Initial Payment at Invoice Creation"));
            } else {
                 sb.append("No payments recorded yet.\n");
            }
        }
        sb.append("\n");

        sb.append("=== ITEMS (").append(items != null ? items.size() : 0).append(") ===\n");
        sb.append(String.format("%-25s | %-10s | %-12s | %-10s | %-5s | %-5s | %-8s | %-8s | %-8s | %-8s | %-5s | %-9s\n", 
                "Item Name", "HSN", "Batch", "Expiry", "Qty", "Free", "Rate", "CGST", "SGST", "IGST", "Tax%", "Net Amt"));
        sb.append("-".repeat(145)).append("\n");
        
        if (items != null) {
            for (PurchaseItem item : items) {
                sb.append(String.format("%-25s | %-10s | %-12s | %-10s | %-5s | %-5s | %-8s | %-8s | %-8s | %-8s | %-5s | %-9s\n",
                        item.getItemName() != null ? (item.getItemName().length() > 23 ? item.getItemName().substring(0, 23) + ".." : item.getItemName()) : "Unknown",
                        item.getHsnCode() != null ? item.getHsnCode() : "-",
                        item.getBatchNo() != null ? item.getBatchNo() : "-",
                        item.getExpiryDate() != null ? item.getExpiryDate().format(java.time.format.DateTimeFormatter.ofPattern("MM/yy")) : "N/A",
                        String.valueOf(item.getQuantity()),
                        item.getFreeQuantity(),
                        item.getPurchaseRate() != null ? item.getPurchaseRate() : "0.00",
                        item.getCgstAmount() != null ? item.getCgstAmount() : "0.00",
                        item.getSgstAmount() != null ? item.getSgstAmount() : "0.00",
                        item.getIgstAmount() != null ? item.getIgstAmount() : "0.00",
                        item.getTaxPercent() != null ? item.getTaxPercent() + "%" : "0%",
                        item.getNetAmount() != null ? item.getNetAmount() : "0.00"
                ));
            }
        }
        
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Procurement Details");
        alert.setHeaderText("Invoice: " + (selected.getInvoiceNo() != null ? selected.getInvoiceNo() : "Unknown"));
        
        // Use a TextArea so text is selectable and copyable
        TextArea textArea = new TextArea(sb.toString());
        textArea.setEditable(false);
        textArea.setWrapText(false);
        textArea.setPrefWidth(800);
        textArea.setPrefHeight(400);
        textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 14px;");
        
        alert.getDialogPane().setContent(textArea);
        alert.getDialogPane().setMinWidth(850);
        alert.showAndWait();
    }

    @FXML
    private void handlePrint() {
        PurchaseInvoice selected = purchaseTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("Selection Required", "Please select a purchase invoice to print.");
            return;
        }

        if (selected.getItems() != null && !selected.getItems().isEmpty()) {
            com.saitech.pos.util.PrinterUtil.printPurchaseInvoice(selected);
            return;
        }

        setSearchBusy(true);
        javafx.concurrent.Task<List<PurchaseItem>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<PurchaseItem> call() throws Exception {
                return purchaseDAO.getItemsByPurchaseId(selected.getId());
            }

            @Override
            protected void succeeded() {
                setSearchBusy(false);
                selected.setItems(getValue());
                com.saitech.pos.util.PrinterUtil.printPurchaseInvoice(selected);
            }

            @Override
            protected void failed() {
                setSearchBusy(false);
                showAlert("Print Failed", "Could not load invoice items for printing.");
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private BigDecimal safeAmount(BigDecimal amount) {
        return amount != null ? amount : BigDecimal.ZERO;
    }

    private void setSearchBusy(boolean busy) {
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (startDate != null) {
            startDate.setDisable(busy);
        }
        if (endDate != null) {
            endDate.setDisable(busy);
        }
        if (purchaseTable != null) {
            purchaseTable.setDisable(busy);
        }
        if (prevPageBtn != null) {
            prevPageBtn.setDisable(busy || currentPage == 0);
        }
        if (nextPageBtn != null) {
            nextPageBtn.setDisable(busy || ((currentPage + 1) * ITEMS_PER_PAGE >= totalInvoices));
        }
    }
}
