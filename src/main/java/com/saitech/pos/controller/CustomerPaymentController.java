package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.CustomerPaymentDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.UiUtil;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.util.ArrayList;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class CustomerPaymentController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CustomerPaymentController.class);
    private static final int CUSTOMER_LOOKUP_LIMIT = 30;
    private static final int MIN_CUSTOMER_SEARCH_LENGTH = 2;

    @FXML private ComboBox<Customer> customerComboBox;
    @FXML private Label balanceLabel;
    @FXML private ComboBox<SaleInvoice> invoiceComboBox;
    @FXML private DatePicker paymentDate;
    @FXML private TextField amountField;
    @FXML private ComboBox<String> modeComboBox;
    @FXML private TextArea notesField;
    @FXML private Button customerPaymentSaveBtn;
    @FXML private Button customerPaymentCancelBtn;

    private final CustomerDAO customerDAO = new CustomerDAO();
    private final CustomerPaymentDAO customerPaymentDAO = new CustomerPaymentDAO();
    private final SaleDAO saleDAO = new SaleDAO();
    private final DayClosureDAO dayClosureDAO = new DayClosureDAO();
    private final AtomicLong customerSearchRequestVersion = new AtomicLong();
    private final AtomicLong pendingInvoiceRequestVersion = new AtomicLong();
    private final PauseTransition customerSearchDebounce = new PauseTransition(Duration.millis(250));
    private Customer initialCustomer;
    private SaleInvoice initialInvoice;
    private boolean initialized;
    private boolean customerEditorInternalUpdate;
    private boolean customerItemsUpdating;
    private boolean amountFieldUserEdited;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupCustomerComboBox();
        setupInvoiceComboBox();
        modeComboBox.setItems(FXCollections.observableArrayList("Cash", "Bank Transfer", "UPI", "Cheque"));
        modeComboBox.setValue("Cash");
        paymentDate.setValue(LocalDate.now());
        invoiceComboBox.setDisable(true);
        amountField.setTextFormatter(new TextFormatter<String>(change -> {
            String proposed = change.getControlNewText();
            return proposed.matches("\\d{0,12}(\\.\\d{0,2})?") ? change : null;
        }));

        amountField.textProperty().addListener((obs, oldText, newText) -> {
            if (amountField.isFocused()) {
                amountFieldUserEdited = true;
            }
        });

        customerComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (customerItemsUpdating) {
                return;
            }
            if (oldVal != null && newVal != null && oldVal.getId() == newVal.getId()) {
                return;
            }
            pendingInvoiceRequestVersion.incrementAndGet();
            if (newVal != null) {
                balanceLabel.setText(String.format("Outstanding: Rs. %,.2f", defaultZero(newVal.getCreditBalance())));
                syncCustomerEditorText(newVal.getName());
                loadPendingInvoicesAsync(newVal.getId());
            } else {
                balanceLabel.setText("Outstanding: Rs. 0.00");
                invoiceComboBox.setItems(FXCollections.observableArrayList());
                invoiceComboBox.setDisable(true);
                if (!amountField.isFocused() && !amountFieldUserEdited) {
                    amountField.clear();
                }
            }
        });

        invoiceComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                if (!amountField.isFocused() && !amountFieldUserEdited) {
                    amountField.setText(defaultZero(newVal.getBalanceAmount()).toPlainString());
                }
            } else if (!amountField.isFocused() && !amountFieldUserEdited) {
                amountField.clear();
            }
        });

        initialized = true;
        loadCustomerOptions("");
        Platform.runLater(this::applyInitialSelectionIfReady);
    }

    public void setInitialSelection(Customer customer, SaleInvoice invoice) {
        this.initialCustomer = customer;
        this.initialInvoice = invoice;
        applyInitialSelectionIfReady();
    }

    @FXML
    private void handleSavePayment() {
        Customer selected = customerComboBox.getValue();
        if (selected == null && customerComboBox.getItems().size() == 1) {
            customerComboBox.getSelectionModel().selectFirst();
            selected = customerComboBox.getValue();
        }
        if (selected == null) {
            logger.warn("Customer payment save blocked because no customer is selected in the dialog.");
            showAlert(Alert.AlertType.WARNING, "Required", "Please select a valid customer.");
            return;
        }

        String amountStr = amountField.getText();
        if (amountStr == null || amountStr.isBlank()) {
            showAlert(Alert.AlertType.WARNING, "Required", "Please enter an amount.");
            return;
        }

        try {
            BigDecimal amount = new BigDecimal(amountStr.trim());
            if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                showAlert(Alert.AlertType.ERROR, "Error", "Payment amount must be greater than zero.");
                return;
            }
            if (paymentDate.getValue() == null) {
                showAlert(Alert.AlertType.WARNING, "Required", "Please select a payment date.");
                return;
            }

            if (DayClosureDAO.isDayClosureEnforced() && dayClosureDAO.isDateClosed(paymentDate.getValue())) {
                showAlert(Alert.AlertType.WARNING, "Closed Business Day",
                        "Business day " + paymentDate.getValue() + " has already been CLOSED.\n\n"
                        + "Reason: Day closure has already been completed for this date.\n"
                        + "Solution: Please select an open business date or review the Day Closure register.");
                return;
            }

            SaleInvoice linkedInvoice = invoiceComboBox.getValue();
            if (linkedInvoice == null && invoiceComboBox.getItems().size() == 1) {
                SaleInvoice onlyInvoice = invoiceComboBox.getItems().get(0);
                if (amount.compareTo(defaultZero(onlyInvoice.getBalanceAmount())) <= 0) {
                    invoiceComboBox.getSelectionModel().selectFirst();
                    linkedInvoice = invoiceComboBox.getValue();
                }
            }
            if (linkedInvoice != null && amount.compareTo(defaultZero(linkedInvoice.getBalanceAmount())) > 0) {
                showAlert(Alert.AlertType.ERROR, "Error", "Payment amount cannot exceed the selected invoice balance.");
                return;
            }
            if (linkedInvoice == null && amount.compareTo(defaultZero(selected.getCreditBalance())) > 0) {
                showAlert(Alert.AlertType.ERROR, "Error", "Payment amount cannot exceed the customer outstanding balance.");
                return;
            }

            final Customer selectedCustomer = selected;
            final SaleInvoice selectedInvoice = linkedInvoice;
            final BigDecimal paymentAmount = amount;
            CustomerPayment payment = new CustomerPayment();
            payment.setCustomerId(selectedCustomer.getId());
            payment.setCustomerName(selectedCustomer.getName());
            payment.setPaymentDate(paymentDate.getValue());
            payment.setAmount(paymentAmount);
            payment.setPaymentMode(modeComboBox.getValue());
            payment.setNotes(notesField.getText());
            if (selectedInvoice != null) {
                payment.setSalesInvoiceId(selectedInvoice.getId());
                payment.setSalesInvoiceNo(selectedInvoice.getInvoiceNo());
            }

            logger.info("Attempting customer payment save. customerId={}, invoiceId={}, amount={}, mode={}",
                    selectedCustomer.getId(),
                    selectedInvoice != null ? selectedInvoice.getId() : null,
                    paymentAmount,
                    modeComboBox.getValue());

            record PaymentSaveResult(boolean saved, Customer refreshedCustomer, SaleInvoice refreshedInvoice) {}

            setSaveBusy(true);
            Task<PaymentSaveResult> saveTask = new Task<>() {
                @Override
                protected PaymentSaveResult call() throws Exception {
                    customerPaymentDAO.savePayment(payment);
                    Customer refreshedCustomer = customerDAO.getCustomerById(selectedCustomer.getId());
                    SaleInvoice refreshedInvoice = selectedInvoice != null ? saleDAO.getInvoiceById(selectedInvoice.getId()) : null;
                    return new PaymentSaveResult(true, refreshedCustomer, refreshedInvoice);
                }

                @Override
                protected void succeeded() {
                    setSaveBusy(false);
                    PaymentSaveResult result = getValue();
                    if (result != null && result.saved()) {
                        com.saitech.pos.util.CacheManager.remove("dashboard_data");
                        com.saitech.pos.util.CacheManager.removeByPrefix("extended_report_");
                        String message = "Receipt " + payment.getReceiptNo() + ": payment of Rs. " + paymentAmount + " recorded for " + selectedCustomer.getName();
                        if (selectedInvoice != null) {
                            message += " against Invoice " + selectedInvoice.getInvoiceNo();
                        } else {
                            message += " and allocated to pending invoices.";
                        }
                        logger.info("Customer payment saved successfully. receiptNo={}, customerId={}, invoiceId={}",
                                payment.getReceiptNo(),
                                selectedCustomer.getId(),
                                selectedInvoice != null ? selectedInvoice.getId() : null);
                        // Refresh the dashboard MV asynchronously so the payment mode split
                        // and cash collection figures update immediately without blocking the UI.
                        AppExecutor.executeDbTask(() ->
                                com.saitech.pos.util.DatabaseUtil.refreshDashboardMaterializedView(true));
                        SaleInvoice invoiceToPrint = result.refreshedInvoice();
                        Customer customerToPrint = result.refreshedCustomer() != null ? result.refreshedCustomer() : selectedCustomer;

                        if (invoiceToPrint != null) {
                            ButtonType btnBoth = new ButtonType("Receipt & Invoice");
                            ButtonType btnReceipt = new ButtonType("Receipt Only");
                            ButtonType btnInvoice = new ButtonType("Invoice Only");
                            ButtonType btnClose = new ButtonType("Close", ButtonBar.ButtonData.CANCEL_CLOSE);

                            Alert alert = new Alert(Alert.AlertType.INFORMATION);
                            alert.setTitle("Payment Successful");
                            alert.setHeaderText(message);
                            String statusText = (invoiceToPrint.getBalanceAmount() != null && invoiceToPrint.getBalanceAmount().compareTo(BigDecimal.ZERO) == 0)
                                    ? "PAID IN FULL" : invoiceToPrint.getPaymentStatus();
                            alert.setContentText("Invoice status: " + statusText + ".\nSelect print option:");
                            alert.getButtonTypes().setAll(btnBoth, btnReceipt, btnInvoice, btnClose);
                            UiUtil.styleAlert(getClass(), alert);
                            alert.getDialogPane().setMinWidth(640);
                            alert.getDialogPane().setPrefWidth(660);

                            for (ButtonType bt : alert.getButtonTypes()) {
                                Node node = alert.getDialogPane().lookupButton(bt);
                                if (node instanceof Button btn) {
                                    btn.setMinWidth(Region.USE_PREF_SIZE);
                                }
                            }

                            Optional<ButtonType> choice = alert.showAndWait();
                            if (choice.isPresent()) {
                                if (choice.get() == btnBoth) {
                                    PrinterUtil.printCustomerPaymentReceipt(payment, customerToPrint, invoiceToPrint);
                                    showInvoicePrintPreview(invoiceToPrint);
                                } else if (choice.get() == btnReceipt) {
                                    PrinterUtil.printCustomerPaymentReceipt(payment, customerToPrint, invoiceToPrint);
                                } else if (choice.get() == btnInvoice) {
                                    showInvoicePrintPreview(invoiceToPrint);
                                }
                            }
                        } else {
                            showAlert(Alert.AlertType.INFORMATION, "Success", message);
                            PrinterUtil.printCustomerPaymentReceipt(payment, customerToPrint, null);
                        }
                        handleCancel();
                    } else {
                        showAlert(Alert.AlertType.ERROR, "Error", "Failed to save customer payment.");
                    }
                }

                @Override
                protected void failed() {
                    setSaveBusy(false);
                    Throwable error = getException();
                    logger.error("Failed to save customer payment for customer {}", selectedCustomer.getId(), error);
                    String userFriendlyMessage = describePaymentFailure(error);
                    showAlert(Alert.AlertType.ERROR, "Payment Failed", userFriendlyMessage);
                }
            };
            AppExecutor.runTask(saveTask);
        } catch (NumberFormatException e) {
            showAlert(Alert.AlertType.ERROR, "Error", "Please enter a valid numeric amount.");
        }
    }

    private String describePaymentFailure(Throwable failure) {
        String message = null;
        Throwable current = failure;
        while (current != null) {
            if (current.getMessage() != null && !current.getMessage().isBlank()) {
                String m = current.getMessage();
                if (m.contains("CLOSED_PERIOD_VIOLATION") || m.contains("CRITICAL_COLUMN_MUTATION_BLOCKED") || m.contains("45001")) {
                    message = m;
                    break;
                }
                if (message == null) {
                    message = m;
                }
            }
            current = current.getCause();
        }

        if (message != null && message.contains("CLOSED_PERIOD_VIOLATION")) {
            java.util.regex.Matcher dayMatcher = java.util.regex.Pattern
                    .compile("Day\\s+(\\d{4}-\\d{2}-\\d{2})\\s+is already CLOSED", java.util.regex.Pattern.CASE_INSENSITIVE)
                    .matcher(message);
            if (dayMatcher.find()) {
                return "Payment cannot be recorded because business day " + dayMatcher.group(1)
                        + " is already CLOSED.\n\n"
                        + "Reason: Day closure has already been completed for this date.\n"
                        + "Solution: Please select an open business date or review the Day Closure register.";
            }

            if (message.contains("GST return period")) {
                return "Payment cannot be recorded because the GST return period for this date is locked/filed.\n\n"
                        + "Solution: Please select a date within an open return period.";
            }

            if (message.contains("Financial Year")) {
                return "Payment cannot be recorded because the Financial Year is locked.\n\n"
                        + "Solution: Please select a date within an open financial year.";
            }

            return "Payment cannot be recorded because the transaction date falls within a closed financial period.\n\n"
                    + "Solution: Please select an open business date or review Day Closure status.";
        }

        if (message != null && !message.isBlank()) {
            String clean = message.replaceFirst("(?s)^.*?ERROR:\\s*", "").trim();
            clean = clean.split("\n")[0].trim();
            return clean;
        }

        return "Failed to save customer payment. Please check database connection and try again.";
    }

    @FXML
    private void handleCancel() {
        ((Stage) customerComboBox.getScene().getWindow()).close();
    }

    private void setupCustomerComboBox() {
        customerComboBox.setEditable(true);
        customerComboBox.getEditor().setPromptText("Type customer name or phone");
        customerSearchDebounce.setOnFinished(event -> loadCustomerOptions(customerComboBox.getEditor().getText()));

        customerComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(Customer customer) {
                return customer == null ? "" : customer.getName();
            }

            @Override
            public Customer fromString(String string) {
                if (string == null || string.trim().isEmpty()) {
                    return null;
                }
                return customerComboBox.getItems().stream()
                        .filter(c -> c.getName().equalsIgnoreCase(string.trim()))
                        .findFirst()
                        .orElse(null);
            }
        });

        customerComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Customer item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName());
            }
        });

        customerComboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (customerEditorInternalUpdate) {
                return;
            }
            Customer selected = customerComboBox.getValue();
            String trimmed = newText == null ? "" : newText.trim();
            if (selected != null && selected.getName() != null && selected.getName().equalsIgnoreCase(trimmed)) {
                return;
            }
            if (selected != null) {
                customerComboBox.getSelectionModel().clearSelection();
            }
            if (trimmed.isEmpty() || trimmed.length() >= MIN_CUSTOMER_SEARCH_LENGTH) {
                customerSearchDebounce.playFromStart();
            }
            if (!customerComboBox.isShowing() && customerComboBox.getEditor().isFocused() && !customerComboBox.isDisabled()) {
                customerComboBox.show();
            }
        });

        customerComboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                String text = customerComboBox.getEditor().getText();
                Customer current = customerComboBox.getValue();
                if (text == null || text.trim().isEmpty()) {
                    customerComboBox.setValue(null);
                    return;
                }
                if (current != null && current.getName().equalsIgnoreCase(text.trim())) {
                    return;
                }

                Customer match = findCustomerMatch(customerComboBox.getItems(), text);
                if (match != null) {
                    if (current == null || current.getId() != match.getId()) {
                        selectCustomer(match);
                    }
                } else if (current != null) {
                    // Stability Fix: Revert text to current selection instead of clearing
                    syncCustomerEditorText(current.getName());
                } else {
                    customerComboBox.setValue(null);
                    syncCustomerEditorText("");
                }
            }
        });
    }

    private void setupInvoiceComboBox() {
        invoiceComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(SaleInvoice invoice) {
                if (invoice == null) return "";
                String due = invoice.getCreditDueDate() != null
                        ? ", Due: " + invoice.getCreditDueDate() : "";
                return String.format("%s (Bal: Rs. %,.2f%s)",
                        invoice.getInvoiceNo(), defaultZero(invoice.getBalanceAmount()), due);
            }

            @Override
            public SaleInvoice fromString(String string) {
                return null;
            }
        });
    }

    private void loadCustomerOptions(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (!query.isEmpty() && query.length() < MIN_CUSTOMER_SEARCH_LENGTH) {
            return;
        }

        long requestVersion = customerSearchRequestVersion.incrementAndGet();
        customerComboBox.setDisable(true);

        Task<List<Customer>> searchTask = new Task<>() {
            @Override
            protected List<Customer> call() {
                if (query.isEmpty()) {
                    return customerDAO.getCustomersPage(null, 0, CUSTOMER_LOOKUP_LIMIT);
                }
                return customerDAO.searchCustomers(query, CUSTOMER_LOOKUP_LIMIT);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != customerSearchRequestVersion.get()) {
                    return;
                }
                customerComboBox.setDisable(false);
                List<Customer> options = new ArrayList<>(getValue());
                Customer selectedCustomer = customerComboBox.getValue() != null ? customerComboBox.getValue() : initialCustomer;
                mergeCustomerOption(options, selectedCustomer);
                mergeCustomerOption(options, initialCustomer);

                customerItemsUpdating = true;
                try {
                    customerComboBox.setItems(FXCollections.observableArrayList(options));
                    if (selectedCustomer != null) {
                        Customer match = options.stream()
                                .filter(c -> c.getId() == selectedCustomer.getId())
                                .findFirst()
                                .orElse(selectedCustomer);
                        customerComboBox.getSelectionModel().select(match);
                        syncCustomerEditorText(match.getName());
                    } else {
                        applyInitialSelectionIfReady();
                    }
                } finally {
                    customerItemsUpdating = false;
                }

                if (customerComboBox.getEditor().isFocused() && !customerComboBox.getItems().isEmpty() && !customerComboBox.isShowing()) {
                    customerComboBox.show();
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != customerSearchRequestVersion.get()) {
                    return;
                }
                customerComboBox.setDisable(false);
                logger.error("Failed to load customer options for payment dialog", getException());
            }
        };
        AppExecutor.runTask(searchTask);
    }

    private void loadPendingInvoicesAsync(int customerId) {
        long requestVersion = pendingInvoiceRequestVersion.incrementAndGet();
        invoiceComboBox.setDisable(true);
        invoiceComboBox.setItems(FXCollections.observableArrayList());
        if (!amountField.isFocused() && !amountFieldUserEdited) {
            amountField.clear();
        }

        Task<List<SaleInvoice>> loadTask = new Task<>() {
            @Override
            protected List<SaleInvoice> call() {
                return customerPaymentDAO.getPendingInvoicesByCustomer(customerId);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != pendingInvoiceRequestVersion.get()) {
                    return;
                }
                Customer selectedCustomer = customerComboBox.getValue();
                if (selectedCustomer == null || selectedCustomer.getId() != customerId) {
                    return;
                }

                List<SaleInvoice> pendingInvoices = getValue();
                invoiceComboBox.setItems(FXCollections.observableArrayList(pendingInvoices));
                if (initialInvoice != null) {
                    pendingInvoices.stream()
                            .filter(invoice -> invoice.getId() == initialInvoice.getId())
                            .findFirst()
                            .ifPresent(invoice -> invoiceComboBox.getSelectionModel().select(invoice));
                    if (invoiceComboBox.getValue() != null) {
                        initialInvoice = null;
                    }
                }
                if (invoiceComboBox.getValue() == null) {
                    if (pendingInvoices.size() == 1) {
                        invoiceComboBox.getSelectionModel().selectFirst();
                    } else {
                        invoiceComboBox.getSelectionModel().clearSelection();
                    }
                }
                refreshInvoiceComboState();
            }

            @Override
            protected void failed() {
                if (requestVersion != pendingInvoiceRequestVersion.get()) {
                    return;
                }
                refreshInvoiceComboState();
                logger.error("Failed to load pending invoices for customer {}", customerId, getException());
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void applyInitialSelectionIfReady() {
        if (!initialized || customerComboBox == null || initialCustomer == null) {
            return;
        }

        Customer customerToSelect = initialCustomer;
        initialCustomer = null;
        Customer match = upsertCustomerOption(customerToSelect);
        selectCustomer(match);

        if (!amountFieldUserEdited && !amountField.isFocused()) {
            if (initialInvoice != null && initialInvoice.getBalanceAmount() != null) {
                amountField.setText(defaultZero(initialInvoice.getBalanceAmount()).toPlainString());
            } else if (customerToSelect != null && customerToSelect.getCreditBalance() != null && customerToSelect.getCreditBalance().compareTo(BigDecimal.ZERO) > 0) {
                amountField.setText(defaultZero(customerToSelect.getCreditBalance()).toPlainString());
            }
        }
    }

    private Customer upsertCustomerOption(Customer customer) {
        if (customer == null) {
            return null;
        }

        Customer existing = customerComboBox.getItems().stream()
                .filter(option -> option.getId() == customer.getId())
                .findFirst()
                .orElse(null);
        if (existing != null) {
            return existing;
        }

        customerComboBox.getItems().add(0, customer);
        return customer;
    }

    private void selectCustomer(Customer customer) {
        if (customer == null) {
            return;
        }
        Customer current = customerComboBox.getValue();
        if (current != null && current.getId() == customer.getId()) {
            syncCustomerEditorText(customer.getName());
            return;
        }
        customerComboBox.getSelectionModel().select(customer);
        syncCustomerEditorText(customer.getName());
    }

    private void syncCustomerEditorText(String text) {
        customerEditorInternalUpdate = true;
        try {
            customerComboBox.getEditor().setText(text != null ? text : "");
        } finally {
            customerEditorInternalUpdate = false;
        }
    }

    private void mergeCustomerOption(List<Customer> customers, Customer candidate) {
        if (candidate == null) {
            return;
        }
        boolean exists = customers.stream().anyMatch(customer -> customer.getId() == candidate.getId());
        if (!exists) {
            customers.add(0, candidate);
        }
    }

    private BigDecimal defaultZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private void refreshInvoiceComboState() {
        if (invoiceComboBox == null) {
            return;
        }
        Customer selectedCustomer = customerComboBox != null ? customerComboBox.getValue() : null;
        boolean hasInvoices = invoiceComboBox.getItems() != null && !invoiceComboBox.getItems().isEmpty();
        invoiceComboBox.setDisable(selectedCustomer == null || !hasInvoices);
    }

    private void setSaveBusy(boolean busy) {
        if (customerComboBox != null) customerComboBox.setDisable(busy);
        if (invoiceComboBox != null) {
            if (busy) {
                invoiceComboBox.setDisable(true);
            } else {
                refreshInvoiceComboState();
            }
        }
        if (paymentDate != null) paymentDate.setDisable(busy);
        if (amountField != null) amountField.setDisable(busy);
        if (modeComboBox != null) modeComboBox.setDisable(busy);
        if (notesField != null) notesField.setDisable(busy);
        if (customerPaymentSaveBtn != null) customerPaymentSaveBtn.setDisable(busy);
        if (customerPaymentCancelBtn != null) customerPaymentCancelBtn.setDisable(busy);
    }

    /**
     * Opens the standard GST invoice print preview modal — identical to the one shown
     * in POSController after a sale — with Print, Save PDF, WhatsApp, and Close buttons.
     */
    private void showInvoicePrintPreview(SaleInvoice invoice) {
        try {
            Stage previewStage = new Stage();
            previewStage.setTitle("Print Preview - Invoice " + invoice.getInvoiceNo());
            previewStage.initModality(Modality.WINDOW_MODAL);

            Window ownerWindow = null;
            if (customerComboBox != null && customerComboBox.getScene() != null) {
                ownerWindow = customerComboBox.getScene().getWindow();
            }
            if (ownerWindow == null) {
                ownerWindow = Stage.getWindows().stream()
                        .filter(Window::isShowing)
                        .findFirst()
                        .orElse(null);
            }
            if (ownerWindow != null) {
                previewStage.initOwner(ownerWindow);
            }

            VBox previewContent = (VBox) PrinterUtil.createInvoiceContent(invoice);

            ScrollPane scrollPane = new ScrollPane(previewContent);
            scrollPane.setFitToWidth(true);
            scrollPane.setStyle("-fx-background-color: white;");

            Button printButton = new Button("🖨️ Print");
            printButton.setStyle(
                    "-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            printButton.setOnAction(e -> {
                PrinterUtil.printInvoice(invoice);
                previewStage.close();
            });

            Button savePdfButton = new Button("Save PDF");
            savePdfButton.setStyle(
                    "-fx-background-color: #1f5f8b; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            savePdfButton.setOnAction(e -> {
                savePdfButton.setDisable(true);
                PrinterUtil.exportInvoiceToPdf(invoice, exported -> savePdfButton.setDisable(false));
            });

            Button whatsappButton = new Button("Send to WhatsApp");
            whatsappButton.setStyle(
                    "-fx-background-color: #25D366; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            whatsappButton.setOnAction(e -> com.saitech.pos.util.WhatsAppUtil.sendInvoiceViaWhatsApp(invoice));

            Button closeButton = new Button("Close");
            closeButton.setStyle(
                    "-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 12 30; -fx-cursor: hand; -fx-background-radius: 5;");
            closeButton.setOnAction(e -> previewStage.close());

            HBox buttonBar = new HBox(20, printButton, savePdfButton, whatsappButton, closeButton);
            buttonBar.setAlignment(Pos.CENTER);
            buttonBar.setPadding(new Insets(15));
            buttonBar.setStyle("-fx-background-color: #f5f5f5;");

            UiUtil.showResponsivePreviewModal(previewStage, ownerWindow, scrollPane, buttonBar,
                    "Print Preview - Invoice " + invoice.getInvoiceNo());
            previewStage.show();
        } catch (Exception e) {
            logger.error("Failed to show invoice print preview for {}", invoice.getInvoiceNo(), e);
            // Fall back to direct print if preview fails
            PrinterUtil.printInvoice(invoice);
        }
    }

    private void showAlert(Alert.AlertType type, String title, String message) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        UiUtil.styleAlert(getClass(), alert);
        alert.showAndWait();
    }

    /**
     * Helper for tests and UI to find a matching customer from a list.
     * Supports exact match and prefix match.
     */
    public static Customer findCustomerMatch(List<Customer> customers, String text) {
        if (text == null || text.trim().isEmpty()) return null;
        String query = text.trim().toLowerCase();

        for (Customer c : customers) {
            if (c.getName().equalsIgnoreCase(query)) return c;
        }

        for (Customer c : customers) {
            if (c.getName().toLowerCase().startsWith(query)) return c;
        }

        return null;
    }
}
