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
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TextFormatter;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.util.ArrayList;
import java.time.LocalDate;
import java.util.List;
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
    private final AtomicLong customerSearchRequestVersion = new AtomicLong();
    private final AtomicLong pendingInvoiceRequestVersion = new AtomicLong();
    private final PauseTransition customerSearchDebounce = new PauseTransition(Duration.millis(250));
    private Customer initialCustomer;
    private SaleInvoice initialInvoice;
    private boolean initialized;
    private boolean customerEditorInternalUpdate;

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

        customerComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            pendingInvoiceRequestVersion.incrementAndGet();
            if (newVal != null) {
                balanceLabel.setText(String.format("Outstanding: Rs. %,.2f", defaultZero(newVal.getCreditBalance())));
                syncCustomerEditorText(newVal.getName());
                loadPendingInvoicesAsync(newVal.getId());
            } else {
                balanceLabel.setText("Outstanding: Rs. 0.00");
                invoiceComboBox.setItems(FXCollections.observableArrayList());
                invoiceComboBox.setDisable(true);
                amountField.clear();
            }
        });

        invoiceComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                if (!amountField.isFocused() || amountField.getText() == null || amountField.getText().isBlank()) {
                    amountField.setText(defaultZero(newVal.getBalanceAmount()).toPlainString());
                }
            } else if (!amountField.isFocused()) {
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

            SaleInvoice linkedInvoice = invoiceComboBox.getValue();
            if (linkedInvoice == null && invoiceComboBox.getItems().size() == 1) {
                invoiceComboBox.getSelectionModel().selectFirst();
                linkedInvoice = invoiceComboBox.getValue();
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
                protected PaymentSaveResult call() {
                    boolean saved = customerPaymentDAO.savePayment(payment);
                    if (!saved) {
                        return new PaymentSaveResult(false, null, null);
                    }
                    Customer refreshedCustomer = customerDAO.getCustomerById(selectedCustomer.getId());
                    SaleInvoice refreshedInvoice = selectedInvoice != null ? saleDAO.getInvoiceById(selectedInvoice.getId()) : null;
                    return new PaymentSaveResult(true, refreshedCustomer, refreshedInvoice);
                }

                @Override
                protected void succeeded() {
                    setSaveBusy(false);
                    PaymentSaveResult result = getValue();
                    if (result.saved()) {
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
                        showAlert(Alert.AlertType.INFORMATION, "Success", message);
                        PrinterUtil.printCustomerPaymentReceipt(payment,
                                result.refreshedCustomer() != null ? result.refreshedCustomer() : selectedCustomer,
                                result.refreshedInvoice() != null ? result.refreshedInvoice() : selectedInvoice);
                        handleCancel();
                    } else {
                        logger.warn("Customer payment save returned false. customerId={}, invoiceId={}, amount={}",
                                selectedCustomer.getId(),
                                selectedInvoice != null ? selectedInvoice.getId() : null,
                                paymentAmount);
                        showAlert(Alert.AlertType.ERROR, "Error", "Failed to save customer payment.");
                    }
                }

                @Override
                protected void failed() {
                    setSaveBusy(false);
                    logger.error("Failed to save customer payment for customer {}", selectedCustomer.getId(), getException());
                    showAlert(Alert.AlertType.ERROR, "Error", "Failed to save customer payment: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(saveTask);
        } catch (NumberFormatException e) {
            showAlert(Alert.AlertType.ERROR, "Error", "Please enter a valid numeric amount.");
        }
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
                    selectCustomer(match);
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
                return invoice == null ? "" : String.format("%s (Bal: Rs. %,.2f)",
                        invoice.getInvoiceNo(), defaultZero(invoice.getBalanceAmount()));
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
                mergeCustomerOption(options, customerComboBox.getValue());
                mergeCustomerOption(options, initialCustomer);
                customerComboBox.setItems(FXCollections.observableArrayList(options));
                applyInitialSelectionIfReady();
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
        if (!amountField.isFocused()) {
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
