package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.CustomerPaymentDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.UiUtil;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;
import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.stream.Collectors;

public class InvoiceHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceHistoryController.class);

    @FXML
    private TextField searchField;
    @FXML
    private DatePicker startDate;
    @FXML
    private DatePicker endDate;
    @FXML
    private TableView<SaleInvoice> invoiceTable;
    @FXML
    private TableColumn<SaleInvoice, String> invoiceNoCol;
    @FXML
    private TableColumn<SaleInvoice, LocalDateTime> dateCol;
    @FXML
    private TableColumn<SaleInvoice, String> customerCol;
    @FXML
    private TableColumn<SaleInvoice, Double> amountCol;
    @FXML
    private TableColumn<SaleInvoice, String> statusCol;
    @FXML
    private ProgressIndicator historyProgress;

    private SaleDAO saleDAO = new SaleDAO();
    private CustomerDAO customerDAO = new CustomerDAO();
    private CustomerPaymentDAO customerPaymentDAO = new CustomerPaymentDAO();
    private ObservableList<SaleInvoice> invoiceList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());
        loadInvoices();
        logger.info("InvoiceHistoryController initialized.");

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            filterInvoices(newVal);
        });
    }

    private void setupTable() {
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("invoiceDate"));
        customerCol.setCellValueFactory(new PropertyValueFactory<>("customerName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        statusCol.setCellValueFactory(new PropertyValueFactory<>("status"));

        dateCol.setCellFactory(column -> new TableCell<SaleInvoice, LocalDateTime>() {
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

        invoiceTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Double-click to view details
        invoiceTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && invoiceTable.getSelectionModel().getSelectedItem() != null) {
                handleViewDetails();
            }
        });

        // Enable Ctrl+C / Cmd+C to copy selected row
        invoiceTable.setOnKeyPressed(event -> {
            if (new javafx.scene.input.KeyCodeCombination(javafx.scene.input.KeyCode.C, javafx.scene.input.KeyCombination.SHORTCUT_DOWN).match(event)) {
                copySelectionToClipboard(invoiceTable);
            }
        });
    }

    private void copySelectionToClipboard(TableView<?> table) {
        StringBuilder clipboardString = new StringBuilder();
        ObservableList<?> selectedItems = table.getSelectionModel().getSelectedItems();
        for (Object item : selectedItems) {
            if (item instanceof SaleInvoice) {
                SaleInvoice inv = (SaleInvoice) item;
                clipboardString.append(inv.getInvoiceNo()).append("\t")
                               .append(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "").append("\t")
                               .append(inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in").append("\t")
                               .append(inv.getNetAmount()).append("\n");
            }
        }
        javafx.scene.input.ClipboardContent content = new javafx.scene.input.ClipboardContent();
        content.putString(clipboardString.toString());
        javafx.scene.input.Clipboard.getSystemClipboard().setContent(content);
    }

    @FXML
    private void handleViewDetails() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select an invoice to view details.");
            return;
        }

        setUIBusy(true);
        record InvoiceDetails(SaleInvoice invoice, List<CustomerPayment> payments) {}

        javafx.concurrent.Task<InvoiceDetails> fetchTask = new javafx.concurrent.Task<>() {
            @Override
            protected InvoiceDetails call() throws Exception {
                // The DAO's getInvoiceById fully loads items
                SaleInvoice inv = saleDAO.getInvoiceById(selected.getId());
                List<CustomerPayment> pmts = customerPaymentDAO.getPaymentsByInvoice(selected.getId());
                return new InvoiceDetails(inv, pmts);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                InvoiceDetails details = getValue();
                showDetailsDialog(details.invoice(), details.payments());
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Failed to fetch invoice details", getException());
                showAlert("Error", "Could not load invoice data.");
            }
        };
        AppExecutor.runTask(fetchTask);
    }

    private void showDetailsDialog(SaleInvoice invoice, List<CustomerPayment> payments) {
        if (invoice == null) return;

        StringBuilder sb = new StringBuilder();
        sb.append("=== SALES INVOICE DETAILS ===\n");
        sb.append("Invoice No     : ").append(invoice.getInvoiceNo()).append("\n");
        sb.append("Date           : ").append(invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "").append("\n");
        sb.append("Customer       : ").append(invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in").append("\n");
        sb.append("Doctor         : ").append(invoice.getDoctorName() != null ? invoice.getDoctorName() : "Self").append("\n");
        sb.append("Payment Mode   : ").append(invoice.getPaymentSummary()).append("\n");
        sb.append("Payment Status : ").append(invoice.getPaymentStatus()).append("\n");
        sb.append("Paid Amount    : Rs. ").append(invoice.getPaidAmount() != null ? invoice.getPaidAmount() : 0).append("\n");
        sb.append("Balance Due    : Rs. ").append(invoice.getBalanceAmount() != null ? invoice.getBalanceAmount() : 0).append("\n\n");
        
        sb.append("=== SPLIT PAYMENT HISTORY ===\n");
        BigDecimal paidOnInvoice = invoice.getPaidAmount() != null ? invoice.getPaidAmount() : BigDecimal.ZERO;
        
        if (payments != null && !payments.isEmpty()) {
            sb.append(String.format("%-12s | %-12s | %-15s | %s\n", "Date", "Amount", "Mode", "Notes"));
            sb.append("-".repeat(80)).append("\n");
            BigDecimal totalCustomerPayments = BigDecimal.ZERO;
            for (CustomerPayment p : payments) {
                sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        p.getPaymentDate() != null ? p.getPaymentDate() : "Unknown",
                        p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO,
                        p.getPaymentMode() != null ? p.getPaymentMode() : "Unknown",
                        p.getNotes() != null ? p.getNotes() : ""));
                totalCustomerPayments = totalCustomerPayments.add(p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO);
            }

            // Note: If initial payment at creation was larger than total split payments, show it
            if (paidOnInvoice.compareTo(totalCustomerPayments) > 0) {
                 BigDecimal diff = paidOnInvoice.subtract(totalCustomerPayments);
                 sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) : "Unknown Date",
                        diff,
                        invoice.getPaymentSummary() != null && !invoice.getPaymentSummary().isEmpty() ? invoice.getPaymentSummary() : "Unknown",
                        "Initial Payment at Invoice Creation"));
            }
        } else {
            if (paidOnInvoice.compareTo(BigDecimal.ZERO) > 0) {
                 sb.append(String.format("%-12s | %-12s | %-15s | %s\n", "Date", "Amount", "Mode", "Notes"));
                 sb.append("-".repeat(80)).append("\n");
                 sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) : "Unknown Date",
                        paidOnInvoice,
                        invoice.getPaymentSummary() != null && !invoice.getPaymentSummary().isEmpty() ? invoice.getPaymentSummary() : "Unknown",
                        "Initial Payment at Invoice Creation"));
            } else {
                 sb.append("No payments recorded yet.\n");
            }
        }
        sb.append("\n");

        sb.append("=== FINANCIALS ===\n");
        sb.append("Total Amount   : Rs. ").append(invoice.getTotalAmount()).append("\n");
        sb.append("Tax Amount     : Rs. ").append(invoice.getTaxAmount()).append("\n");
        sb.append("Discount       : Rs. ").append(invoice.getDiscountAmount()).append("\n");
        sb.append("Net Amount     : Rs. ").append(invoice.getNetAmount()).append("\n\n");

        sb.append("=== ITEMS (").append(invoice.getItems() != null ? invoice.getItems().size() : 0).append(") ===\n");
        sb.append(String.format("%-30s | %-12s | %-8s | %-8s | %-10s\n", 
                "Item Name", "Batch", "Qty", "Rate", "Net Amt"));
        sb.append("-".repeat(80)).append("\n");
        
        if (invoice.getItems() != null) {
            for (com.saitech.pos.model.SaleItem item : invoice.getItems()) {
                sb.append(String.format("%-30s | %-12s | %-8s | %-8s | %-10s\n",
                        item.getItemName() != null ? (item.getItemName().length() > 28 ? item.getItemName().substring(0, 28) + ".." : item.getItemName()) : "Unknown",
                        item.getBatchNo(),
                        item.getQuantity(),
                        item.getItemPrice(), // Rate
                        item.getNetAmount()
                ));
            }
        }
        
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle("Invoice Details");
        alert.setHeaderText("Invoice: " + invoice.getInvoiceNo());
        
        TextArea textArea = new TextArea(sb.toString());
        textArea.setEditable(false);
        textArea.setWrapText(false);
        textArea.setPrefWidth(700);
        textArea.setPrefHeight(400);
        textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 14px;");
        
        alert.getDialogPane().setContent(textArea);
        alert.getDialogPane().setMinWidth(750);
        alert.showAndWait();
    }

    private void loadInvoices() {
        setUIBusy(true);
        LocalDateTime start = startDate.getValue().atStartOfDay();
        LocalDateTime end = endDate.getValue().atTime(LocalTime.MAX);
        
        javafx.concurrent.Task<List<SaleInvoice>> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<SaleInvoice> call() throws Exception {
                return saleDAO.getInvoicesByDateRange(start, end);
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                invoiceList.setAll(getValue());
                invoiceTable.setItems(invoiceList);
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Failed to load invoices", getException());
                showAlert("Error", "Could not load invoice history.");
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    public void handleSearch() {
        loadInvoices();
    }

    @FXML
    private void handleReset() {
        searchField.clear();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());
        loadInvoices();
    }

    private void filterInvoices(String query) {
        if (query == null || query.isEmpty()) {
            invoiceTable.setItems(invoiceList);
            return;
        }

        String lowerQuery = query.toLowerCase();
        ObservableList<SaleInvoice> filteredList = invoiceList.stream()
                .filter(i -> i.getInvoiceNo().toLowerCase().contains(lowerQuery) ||
                        (i.getCustomerName() != null && i.getCustomerName().toLowerCase().contains(lowerQuery)))
                .collect(Collectors.toCollection(FXCollections::observableArrayList));
        invoiceTable.setItems(filteredList);
    }

    @FXML
    private void handleReprint() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            setUIBusy(true);
            javafx.concurrent.Task<SaleInvoice> fetchTask = new javafx.concurrent.Task<>() {
                @Override
                protected SaleInvoice call() throws Exception {
                    return saleDAO.getInvoiceById(selected.getId());
                }

                @Override
                protected void succeeded() {
                    setUIBusy(false);
                    PrinterUtil.printInvoice(getValue());
                }

                @Override
                protected void failed() {
                    setUIBusy(false);
                    logger.error("Failed to fetch invoice for reprint", getException());
                    showAlert("Error", "Could not load invoice data for printing.");
                }
            };
            AppExecutor.runTask(fetchTask);
        } else {
            showAlert("No Selection", "Please select an invoice to reprint.");
        }
    }

    @FXML
    private void handleCancel() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select an invoice to cancel.");
            return;
        }

        if ("Cancelled".equals(selected.getStatus())) {
            showAlert("Action Prevented", "This invoice is already cancelled.");
            return;
        }

        Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
        alert.setTitle("Confirm Cancellation");
        alert.setHeaderText("Cancel Invoice " + selected.getInvoiceNo() + "?");
        alert.setContentText("This will reverse item stocks and mark the invoice as cancelled. Continue?");

        Optional<ButtonType> result = alert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            // Requirement Phase 10: Mandatory cancellation reasons
            TextInputDialog reasonDialog = new TextInputDialog();
            reasonDialog.setTitle("Cancellation Reason");
            reasonDialog.setHeaderText("Reason for cancelling Invoice " + selected.getInvoiceNo());
            reasonDialog.setContentText("Enter reason:");
            
            Optional<String> reasonResult = reasonDialog.showAndWait();
            if (reasonResult.isEmpty() || reasonResult.get().trim().isEmpty()) {
                showAlert("Reason Required", "A reason is mandatory for auditing purposes.");
                return;
            }
            String reason = reasonResult.get().trim();

            setUIBusy(true);
            javafx.concurrent.Task<Boolean> cancelTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() throws Exception {
                    return saleDAO.cancelInvoice(selected.getId(), reason);
                }

                @Override
                protected void succeeded() {
                    setUIBusy(false);
                    if (getValue()) {
                        loadInvoices();
                        showAlert("Success", "Invoice cancelled successfully.");
                    } else {
                        showAlert("Error", "Could not cancel the invoice.");
                    }
                }

                @Override
                protected void failed() {
                    setUIBusy(false);
                    logger.error("Error during invoice cancellation", getException());
                    showAlert("Error", "An unexpected error occurred during cancellation.");
                }
            };
            AppExecutor.runTask(cancelTask);
        }
    }

    private POSMainController parentController;

    public void setParentController(POSMainController parentController) {
        this.parentController = parentController;
    }

    @FXML
    private void handleReturn() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected != null) {
            if (parentController != null) {
                parentController.switchToReturnTab(selected.getInvoiceNo());
            } else {
                try {
                    FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/sales_return.fxml"));
                    Parent page = loader.load();
                    Stage stage = new Stage();
                    stage.setTitle("Process Sales Return");
                    UiUtil.configureModal(stage, invoiceTable.getScene().getWindow());
                    stage.setScene(UiUtil.createStyledScene(getClass(), page));

                    SalesReturnController controller = loader.getController();
                    controller.loadInvoice(selected.getInvoiceNo());
                    stage.showAndWait();
                    loadInvoices();
                } catch (Exception e) {
                    logger.error("Error opening sales return dialog", e);
                    showAlert("Error", "Could not open sales return screen.");
                }
            }
        } else {
            showAlert("No Selection", "Please select an invoice for return.");
        }
    }

    @FXML
    private void handleReceivePayment() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select an invoice to receive payment against.");
            return;
        }
        if (selected.getCustomerId() <= 0) {
            showAlert("Walk-in Invoice", "This invoice is not linked to a customer ledger.");
            return;
        }
        if ("Cancelled".equalsIgnoreCase(selected.getStatus())) {
            showAlert("Action Prevented", "Cancelled invoices cannot receive payment.");
            return;
        }
        if (selected.getBalanceAmount() == null || selected.getBalanceAmount().compareTo(java.math.BigDecimal.ZERO) <= 0) {
            showAlert("Nothing Pending", "This invoice has no outstanding balance.");
            return;
        }

        Customer customer = customerDAO.getCustomerById(selected.getCustomerId());
        if (customer == null) {
            showAlert("Customer Missing", "Linked customer could not be loaded.");
            return;
        }

        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/customer_payment.fxml"));
            Parent page = loader.load();
            Stage stage = new Stage();
            stage.setTitle("Receive Customer Payment");
            UiUtil.configureModal(stage, invoiceTable.getScene().getWindow());
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            stage.setScene(scene);

            CustomerPaymentController controller = loader.getController();
            controller.setInitialSelection(customer, selected);
            stage.showAndWait();
            loadInvoices();
        } catch (Exception e) {
            logger.error("Error opening customer payment dialog", e);
            showAlert("Error", "Could not open customer payment dialog.");
        }
    }

    private void setUIBusy(boolean busy) {
        if (historyProgress != null) historyProgress.setVisible(busy);
        invoiceTable.setDisable(busy);
        searchField.setDisable(busy);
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
