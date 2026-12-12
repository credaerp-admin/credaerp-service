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
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.Stage;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;

import lombok.Setter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import javafx.animation.PauseTransition;
import javafx.util.Duration;

import java.util.concurrent.atomic.AtomicLong;

public class InvoiceHistoryController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(InvoiceHistoryController.class);
    private static final Executor BACKGROUND_EXECUTOR = AppExecutor::execute;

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
    private Label headerTitleLabel, headerSubtitleLabel;
    @FXML
    private TableColumn<SaleInvoice, BigDecimal> amountCol;
    @FXML
    private TableColumn<SaleInvoice, String> statusCol;
    @FXML
    private ProgressIndicator historyProgress;
    @FXML
    private Label paginationLabel;
    @FXML
    private Button prevPageBtn;
    @FXML
    private Button nextPageBtn;
    @FXML
    private TableColumn<SaleInvoice, String> irnStatusCol;
    @FXML
    private Button invoiceHistoryEInvoiceBtn;
    @FXML
    private Button invoiceHistoryCancelBtn;
    @FXML
    private Button invoiceHistoryReceivePaymentBtn;
    @FXML
    private Button invoiceHistorySavePdfBtn;

    private int currentPage = 0;
    private static final int ITEMS_PER_PAGE = 10; // Global rule: 10 records per page
    private int totalInvoices = 0;
    private PauseTransition searchDebounce;
    private final AtomicLong invoiceLoadRequestVersion = new AtomicLong();

    private final SaleDAO saleDAO = new SaleDAO();
    private final CustomerDAO customerDAO = new CustomerDAO();
    private final CustomerPaymentDAO customerPaymentDAO = new CustomerPaymentDAO();
    private final ObservableList<SaleInvoice> invoiceList = FXCollections.observableArrayList();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        startDate.setValue(LocalDate.now().minusDays(30));
        endDate.setValue(LocalDate.now());

        searchDebounce = new PauseTransition(Duration.millis(300));
        searchDebounce.setOnFinished(e -> {
            currentPage = 0;
            loadInvoices();
        });

        searchField.textProperty().addListener((obs, oldVal, newVal) -> {
            searchDebounce.playFromStart();
        });

        loadInvoices();
        applyTerminology();
        applyEInvoiceVisibility();
        applyCancellationVisibility();
        logger.info("InvoiceHistoryController initialized.");
    }

    private void applyEInvoiceVisibility() {
        boolean eInvoiceEnabled = false;
        try {
            com.saitech.pos.model.CompanySettings settings = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
            eInvoiceEnabled = settings != null && settings.isEInvoiceEnabled();
        } catch (Exception e) {
            logger.error("Error checking e-invoice status in InvoiceHistory", e);
        }

        if (irnStatusCol != null) {
            irnStatusCol.setVisible(eInvoiceEnabled);
        }
        if (invoiceHistoryEInvoiceBtn != null) {
            invoiceHistoryEInvoiceBtn.setVisible(eInvoiceEnabled);
            invoiceHistoryEInvoiceBtn.setManaged(eInvoiceEnabled);
        }
    }

    /**
     * Hides the Cancel Invoice button for verticals where direct cancellation is
     * not permitted (e.g. Pharmacy). Pharmacy must use Sales Return / Credit Note
     * to maintain the required drug register and GST audit trail.
     */
    private void applyCancellationVisibility() {
        boolean cancellationAllowed = com.saitech.pos.util.FeatureFlags.isSaleInvoiceCancellationAllowed();
        if (invoiceHistoryCancelBtn != null) {
            invoiceHistoryCancelBtn.setVisible(cancellationAllowed);
            invoiceHistoryCancelBtn.setManaged(cancellationAllowed);
        }
    }

    private void applyTerminology() {
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        if (headerSubtitleLabel != null) headerSubtitleLabel.setText("Review, reprint, or manage past " + term.toLowerCase() + " transactions");
        if (searchField != null) searchField.setPromptText("Invoice No or " + term + " Name...");
        if (customerCol != null) customerCol.setText(term + " Name");
    }

    private void setupTable() {
        invoiceNoCol.setCellValueFactory(new PropertyValueFactory<>("invoiceNo"));
        dateCol.setCellValueFactory(new PropertyValueFactory<>("invoiceDate"));
        customerCol.setCellValueFactory(new PropertyValueFactory<>("customerName"));
        amountCol.setCellValueFactory(new PropertyValueFactory<>("netAmount"));
        amountCol.setCellFactory(column -> new TableCell<SaleInvoice, BigDecimal>() {
            @Override
            protected void updateItem(BigDecimal item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null
                        ? null
                        : item.setScale(2, RoundingMode.HALF_UP).toPlainString());
            }
        });
        statusCol.setCellValueFactory(cellData -> {
            return new javafx.beans.property.SimpleStringProperty(displayInvoiceStatus(cellData.getValue()));
        });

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
        
        irnStatusCol.setCellValueFactory(new PropertyValueFactory<>("irnStatus"));
        irnStatusCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText("-");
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

        invoiceTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);
        invoiceTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> setUIBusy(false));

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

    static String displayInvoiceStatus(SaleInvoice invoice) {
        if (invoice == null) {
            return "";
        }
        String transactionStatus = invoice.getStatus();
        if (transactionStatus != null && !transactionStatus.isBlank()) {
            return transactionStatus;
        }
        String paymentStatus = invoice.getPaymentStatus();
        return paymentStatus != null && !paymentStatus.isBlank() ? paymentStatus : "Paid";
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
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        sb.append(String.format("%-15s: ", term)).append(invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in").append("\n");
        if (com.saitech.pos.util.FeatureFlags.isDoctorEnabled()) {
            sb.append("Doctor         : ").append(invoice.getDoctorName() != null ? invoice.getDoctorName() : "Self").append("\n");
        }
        sb.append("Payment Mode   : ").append(invoice.getPaymentSummary()).append("\n");
        sb.append("Payment Status : ").append(invoice.getPaymentStatus()).append("\n");
        sb.append("Paid Amount    : Rs. ").append(formatMoney(invoice.getPaidAmount())).append("\n");
        sb.append("Balance Due    : Rs. ").append(formatMoney(invoice.getBalanceAmount())).append("\n\n");
        
        sb.append("=== SPLIT PAYMENT HISTORY ===\n");
        BigDecimal paidOnInvoice = invoice.getPaidAmount() != null ? invoice.getPaidAmount() : BigDecimal.ZERO;
        
        if (payments != null && !payments.isEmpty()) {
            sb.append(String.format("%-12s | %-12s | %-15s | %s\n", "Date", "Amount", "Mode", "Notes"));
            sb.append("-".repeat(80)).append("\n");
            BigDecimal totalCustomerPayments = BigDecimal.ZERO;
            for (CustomerPayment p : payments) {
                sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        p.getPaymentDate() != null ? p.getPaymentDate() : "Unknown",
                        formatMoney(p.getAmount()),
                        p.getPaymentMode() != null ? p.getPaymentMode() : "Unknown",
                        p.getNotes() != null ? p.getNotes() : ""));
                totalCustomerPayments = totalCustomerPayments.add(p.getAmount() != null ? p.getAmount() : BigDecimal.ZERO);
            }

            // Note: If initial payment at creation was larger than total split payments, show it
            if (paidOnInvoice.compareTo(totalCustomerPayments) > 0) {
                 BigDecimal diff = paidOnInvoice.subtract(totalCustomerPayments);
                 sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) : "Unknown Date",
                        formatMoney(diff),
                        invoice.getPaymentSummary() != null && !invoice.getPaymentSummary().isEmpty() ? invoice.getPaymentSummary() : "Unknown",
                        "Initial Payment at Invoice Creation"));
            }
        } else {
            if (paidOnInvoice.compareTo(BigDecimal.ZERO) > 0) {
                 sb.append(String.format("%-12s | %-12s | %-15s | %s\n", "Date", "Amount", "Mode", "Notes"));
                 sb.append("-".repeat(80)).append("\n");
                 sb.append(String.format("%-12s | Rs. %-8s | %-15s | %s\n",
                        invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("yyyy-MM-dd")) : "Unknown Date",
                        formatMoney(paidOnInvoice),
                        invoice.getPaymentSummary() != null && !invoice.getPaymentSummary().isEmpty() ? invoice.getPaymentSummary() : "Unknown",
                        "Initial Payment at Invoice Creation"));
            } else {
                 sb.append("No payments recorded yet.\n");
            }
        }
        sb.append("\n");

        sb.append("=== FINANCIALS ===\n");
        sb.append("Total Amount   : Rs. ").append(formatMoney(invoice.getTotalAmount())).append("\n");
        sb.append("Tax Amount     : Rs. ").append(formatMoney(invoice.getTaxAmount())).append("\n");
        sb.append("Discount       : Rs. ").append(formatMoney(invoice.getDiscountAmount())).append("\n");
        sb.append("Net Amount     : Rs. ").append(formatMoney(invoice.getNetAmount())).append("\n\n");

        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        sb.append("=== ITEMS (").append(invoice.getItems() != null ? invoice.getItems().size() : 0).append(") ===\n");
        sb.append(String.format("%-30s | %-12s | %-8s | %-8s | %-10s\n", 
                "Item Name", isPharma ? "Batch" : "SKU / Var", "Qty", "Rate", "Net Amt"));
        sb.append("-".repeat(80)).append("\n");
        
        if (invoice.getItems() != null) {
            for (com.saitech.pos.model.SaleItem item : invoice.getItems()) {
                String displayName = item.getItemName();
                if (item.getVariantName() != null && !item.getVariantName().isEmpty()
                        && (displayName == null || !displayName.contains(item.getVariantName()))) {
                    displayName = (displayName != null ? displayName : "Unknown") + " [" + item.getVariantName() + "]";
                }
                sb.append(String.format("%-30s | %-12s | %-8s | %-8s | %-10s\n",
                        displayName != null ? (displayName.length() > 28 ? displayName.substring(0, 28) + ".." : displayName) : "Unknown",
                        item.getBatchNo() != null ? item.getBatchNo() : "-",
                        item.getQuantity(),
                        formatMoney(item.getItemPrice()), // Rate
                        formatMoney(item.getNetAmount())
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
        invoiceTable.setOpacity(0.5);
        invoiceTable.setPlaceholder(new Label("Loading invoice history..."));
        LocalDate startDateValue = startDate != null && startDate.getValue() != null ? startDate.getValue() : LocalDate.now().minusDays(30);
        LocalDate endDateValue = endDate != null && endDate.getValue() != null ? endDate.getValue() : LocalDate.now();
        if (endDateValue.isBefore(startDateValue)) {
            LocalDate swap = startDateValue;
            startDateValue = endDateValue;
            endDateValue = swap;
        }

        final LocalDateTime start = startDateValue.atStartOfDay();
        final LocalDateTime end = endDateValue.atTime(LocalTime.MAX);
        final String query = searchField.getText() != null ? searchField.getText().trim() : "";
        final int offset = currentPage * ITEMS_PER_PAGE;
        final long requestVersion = invoiceLoadRequestVersion.incrementAndGet();

        record InvoicePage(List<SaleInvoice> invoices, int totalCount) {}

        javafx.concurrent.Task<InvoicePage> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected InvoicePage call() throws Exception {
                CompletableFuture<Integer> totalCountFuture = CompletableFuture.supplyAsync(
                        () -> saleDAO.getInvoiceCount(query, start, end),
                        BACKGROUND_EXECUTOR);
                CompletableFuture<List<SaleInvoice>> invoicesFuture = CompletableFuture.supplyAsync(
                        () -> saleDAO.getInvoicesPage(query, start, end, offset, ITEMS_PER_PAGE),
                        BACKGROUND_EXECUTOR);
                return new InvoicePage(invoicesFuture.join(), totalCountFuture.join());
            }

            @Override
            protected void succeeded() {
                if (requestVersion != invoiceLoadRequestVersion.get()) {
                    return;
                }
                setUIBusy(false);
                InvoicePage page = getValue();
                totalInvoices = page.totalCount();
                invoiceList.setAll(page.invoices());
                invoiceTable.setItems(invoiceList);
                if (page.invoices().isEmpty()) {
                    invoiceTable.setPlaceholder(new Label(query.isEmpty()
                            ? "No sales invoices found matching the current filters."
                            : "No sales invoices found for the current search."));
                }
                updatePaginationUI();
                invoiceTable.setOpacity(1.0);
            }

            @Override
            protected void failed() {
                if (requestVersion != invoiceLoadRequestVersion.get()) {
                    return;
                }
                setUIBusy(false);
                invoiceTable.setOpacity(1.0);
                logger.error("Failed to load invoices", getException());
                showAlert("Error", "Could not load invoice history.");
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void updatePaginationUI() {
        int start = totalInvoices == 0 ? 0 : currentPage * ITEMS_PER_PAGE + 1;
        int end = Math.min((currentPage + 1) * ITEMS_PER_PAGE, totalInvoices);
        paginationLabel.setText(String.format("Showing %d-%d of %d items", start, end, totalInvoices));
        
        prevPageBtn.setDisable(currentPage == 0);
        nextPageBtn.setDisable(end >= totalInvoices);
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

    @FXML
    public void handleSearch() {
        currentPage = 0;
        loadInvoices();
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
                    SaleInvoice inv = getValue();
                    if (inv == null) return;
                    
                    // If invoice has discounts, offer the choice to print Standard or Without Discount
                    boolean hasDiscount = (inv.getDiscountAmount() != null && inv.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0);
                    if (!hasDiscount && inv.getItems() != null) {
                        hasDiscount = inv.getItems().stream().anyMatch(it -> 
                            (it.getDiscountAmount() != null && it.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) ||
                            (it.getDiscountPercent() != null && it.getDiscountPercent().compareTo(BigDecimal.ZERO) > 0)
                        );
                    }

                    if (hasDiscount) {
                        showReprintDialog(inv);
                    } else {
                        PrinterUtil.printInvoice(inv, false);
                    }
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

    // ── Reprint Format Dialog ────────────────────────────────────────────────
    private void showReprintDialog(SaleInvoice inv) {
        Alert prompt = new Alert(Alert.AlertType.CONFIRMATION);
        prompt.setTitle("Reprint Invoice");
        prompt.setHeaderText("Choose Print Format — Invoice #" + inv.getInvoiceNo());
        prompt.setContentText("This invoice contains discounts. How would you like to reprint?");

        ButtonType btnStandard = new ButtonType("Print Standard", javafx.scene.control.ButtonBar.ButtonData.OK_DONE);
        ButtonType btnNoDiscount = new ButtonType("Print Without Discount", javafx.scene.control.ButtonBar.ButtonData.OTHER);
        ButtonType btnCancel = new ButtonType("Cancel", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);

        prompt.getButtonTypes().setAll(btnStandard, btnNoDiscount, btnCancel);
        UiUtil.styleAlert(getClass(), prompt);

        // Ensure sufficient width so buttons with longer labels are not clipped
        prompt.getDialogPane().setMinWidth(620);
        prompt.getDialogPane().setPrefWidth(650);

        for (ButtonType bt : prompt.getButtonTypes()) {
            javafx.scene.Node node = prompt.getDialogPane().lookupButton(bt);
            if (node instanceof Button btn) {
                // Disable uniform sizing so wide buttons aren't artificially constrained
                javafx.scene.control.ButtonBar.setButtonUniformSize(btn, false);
                btn.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
                btn.setStyle("-fx-padding: 8 16;");
                if (bt == btnCancel) {
                    btn.getStyleClass().add("secondary-button");
                }
            }
        }

        Optional<ButtonType> choice = prompt.showAndWait();
        if (choice.isPresent()) {
            if (choice.get() == btnStandard) {
                PrinterUtil.printInvoice(inv, false);
            } else if (choice.get() == btnNoDiscount) {
                PrinterUtil.printInvoice(inv, true);
            }
        }
    }

    @FXML
    private void handleExportPdf() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select an invoice to export as PDF.");
            return;
        }

        setUIBusy(true);
        javafx.concurrent.Task<SaleInvoice> fetchTask = new javafx.concurrent.Task<>() {
            @Override
            protected SaleInvoice call() throws Exception {
                return saleDAO.getInvoiceById(selected.getId());
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                SaleInvoice inv = getValue();
                if (inv == null) return;

                boolean hasDiscount = (inv.getDiscountAmount() != null && inv.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0);
                if (!hasDiscount && inv.getItems() != null) {
                    hasDiscount = inv.getItems().stream().anyMatch(it -> 
                        (it.getDiscountAmount() != null && it.getDiscountAmount().compareTo(BigDecimal.ZERO) > 0) ||
                        (it.getDiscountPercent() != null && it.getDiscountPercent().compareTo(BigDecimal.ZERO) > 0)
                    );
                }

                boolean suppressDiscount = false;
                if (hasDiscount) {
                    Alert prompt = new Alert(Alert.AlertType.CONFIRMATION);
                    prompt.setTitle("PDF Export Option");
                    prompt.setHeaderText("Choose PDF Format");
                    prompt.setContentText("Invoice #" + inv.getInvoiceNo() + " contains discounts. How would you like to export the PDF?");

                    ButtonType btnStandard = new ButtonType("Standard PDF");
                    ButtonType btnNoDiscount = new ButtonType("Without Discount");
                    ButtonType btnCancel = new ButtonType("Cancel", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);

                    prompt.getButtonTypes().setAll(btnStandard, btnNoDiscount, btnCancel);
                    Optional<ButtonType> choice = prompt.showAndWait();

                    if (choice.isEmpty() || choice.get() == btnCancel) {
                        return;
                    }
                    suppressDiscount = (choice.get() == btnNoDiscount);
                }

                final boolean finalSuppress = suppressDiscount;
                PrinterUtil.exportInvoiceToPdf(inv, finalSuppress, exported -> {
                    if (exported) {
                        showAlert("Success", "Invoice PDF saved successfully.");
                    }
                });
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Failed to fetch invoice for PDF export", getException());
                showAlert("Error", "Could not load invoice data for PDF export.");
            }
        };
        AppExecutor.runTask(fetchTask);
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

    @Setter
    private POSMainController parentController;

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

        setUIBusy(true);
        javafx.concurrent.Task<Customer> loadCustomerTask = new javafx.concurrent.Task<>() {
            @Override
            protected Customer call() {
                return customerDAO.getCustomerById(selected.getCustomerId());
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                Customer customer = getValue();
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

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Failed to load customer {} for payment dialog", selected.getCustomerId(), getException());
                showAlert("Error", "Could not load the linked customer.");
            }
        };
        AppExecutor.runTask(loadCustomerTask);
    }

    @FXML
    private void handleGenerateIrn() {
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            showAlert("No Selection", "Please select an invoice to generate IRN.");
            return;
        }
        if (selected.getCustomerGstin() == null || selected.getCustomerGstin().isBlank()) {
            showAlert("B2C Invoice", "IRN is only required for B2B invoices with customer GSTIN.");
            return;
        }
        if ("SUCCESS".equals(selected.getIrnStatus())) {
            showAlert("Already Done", "IRN is already generated for this invoice.");
            return;
        }

        setUIBusy(true);
        AppExecutor.execute(() -> {
            try {
                new com.saitech.pos.service.IRNQueueService().processInvoice(selected);
                Platform.runLater(() -> {
                    setUIBusy(false);
                    loadInvoices();
                    showAlert("IRN Attempted", "The IRN generation process was triggered. Check status in a few seconds.");
                });
            } catch (Exception e) {
                logger.error("Failed to trigger manual IRN", e);
                Platform.runLater(() -> {
                    setUIBusy(false);
                    showAlert("Error", "Manual IRN generation failed: " + e.getMessage());
                });
            }
        });
    }

    private void setUIBusy(boolean busy) {
        if (historyProgress != null) historyProgress.setVisible(busy);
        invoiceTable.setDisable(busy);
        // Do NOT disable searchField — it causes focus to jump away mid-typing
        if (startDate != null) startDate.setDisable(busy);
        if (endDate != null) endDate.setDisable(busy);
        
        SaleInvoice selected = invoiceTable.getSelectionModel().getSelectedItem();
        boolean isLocked = selected != null && selected.isLocked();
        
        if (invoiceHistoryCancelBtn != null) invoiceHistoryCancelBtn.setDisable(busy || isLocked);
        if (invoiceHistoryReceivePaymentBtn != null) invoiceHistoryReceivePaymentBtn.setDisable(busy || isLocked);
        if (invoiceHistoryEInvoiceBtn != null) invoiceHistoryEInvoiceBtn.setDisable(busy || isLocked);
        
        if (prevPageBtn != null) prevPageBtn.setDisable(busy || currentPage == 0);
        if (nextPageBtn != null) nextPageBtn.setDisable(busy || (currentPage + 1) * ITEMS_PER_PAGE >= totalInvoices);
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

    /** Display monetary values consistently without changing stored values. */
    private String formatMoney(BigDecimal amount) {
        return (amount == null ? BigDecimal.ZERO : amount)
                .setScale(2, RoundingMode.HALF_UP)
                .toPlainString();
    }
}
