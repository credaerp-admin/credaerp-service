package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.CustomerPaymentDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.UiUtil;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.DatePicker;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import org.controlsfx.control.textfield.TextFields;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

public class CustomerPaymentController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(CustomerPaymentController.class);

    @FXML private ComboBox<Customer> customerComboBox;
    @FXML private Label balanceLabel;
    @FXML private ComboBox<SaleInvoice> invoiceComboBox;
    @FXML private DatePicker paymentDate;
    @FXML private TextField amountField;
    @FXML private ComboBox<String> modeComboBox;
    @FXML private TextArea notesField;

    private final CustomerDAO customerDAO = new CustomerDAO();
    private final CustomerPaymentDAO customerPaymentDAO = new CustomerPaymentDAO();
    private final SaleDAO saleDAO = new SaleDAO();
    private Customer initialCustomer;
    private SaleInvoice initialInvoice;
    private boolean initialized;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupCustomerComboBox();
        setupInvoiceComboBox();
        modeComboBox.setItems(FXCollections.observableArrayList("Cash", "Bank Transfer", "UPI", "Cheque"));
        modeComboBox.setValue("Cash");
        paymentDate.setValue(LocalDate.now());
        invoiceComboBox.setDisable(true);

        customerComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                balanceLabel.setText("Outstanding: Rs. " + String.format("%.2f", defaultZero(newVal.getCreditBalance())));
                invoiceComboBox.setDisable(false);
                loadPendingInvoices(newVal.getId());
            } else {
                balanceLabel.setText("Outstanding: Rs. 0.00");
                invoiceComboBox.setItems(FXCollections.observableArrayList());
                invoiceComboBox.setDisable(true);
                amountField.clear();
            }
        });

        invoiceComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                amountField.setText(defaultZero(newVal.getBalanceAmount()).toPlainString());
            }
        });

        initialized = true;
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

            CustomerPayment payment = new CustomerPayment();
            payment.setCustomerId(selected.getId());
            payment.setCustomerName(selected.getName());
            payment.setPaymentDate(paymentDate.getValue());
            payment.setAmount(amount);
            payment.setPaymentMode(modeComboBox.getValue());
            payment.setNotes(notesField.getText());
            if (linkedInvoice != null) {
                payment.setSalesInvoiceId(linkedInvoice.getId());
                payment.setSalesInvoiceNo(linkedInvoice.getInvoiceNo());
            }

            logger.info("Attempting customer payment save. customerId={}, invoiceId={}, amount={}, mode={}",
                    selected.getId(),
                    linkedInvoice != null ? linkedInvoice.getId() : null,
                    amount,
                    modeComboBox.getValue());

            if (customerPaymentDAO.savePayment(payment)) {
                Customer refreshedCustomer = customerDAO.getCustomerById(selected.getId());
                SaleInvoice refreshedInvoice = linkedInvoice != null ? saleDAO.getInvoiceById(linkedInvoice.getId()) : null;
                String message = "Receipt " + payment.getReceiptNo() + ": payment of Rs. " + amount + " recorded for " + selected.getName();
                if (linkedInvoice != null) {
                    message += " against Invoice " + linkedInvoice.getInvoiceNo();
                } else {
                    message += " and allocated to pending invoices.";
                }
                logger.info("Customer payment saved successfully. receiptNo={}, customerId={}, invoiceId={}",
                        payment.getReceiptNo(),
                        selected.getId(),
                        linkedInvoice != null ? linkedInvoice.getId() : null);
                showAlert(Alert.AlertType.INFORMATION, "Success", message);
                PrinterUtil.printCustomerPaymentReceipt(payment,
                        refreshedCustomer != null ? refreshedCustomer : selected,
                        refreshedInvoice != null ? refreshedInvoice : linkedInvoice);
                handleCancel();
            } else {
                logger.warn("Customer payment save returned false. customerId={}, invoiceId={}, amount={}",
                        selected.getId(),
                        linkedInvoice != null ? linkedInvoice.getId() : null,
                        amount);
                showAlert(Alert.AlertType.ERROR, "Error", "Failed to save customer payment.");
            }
        } catch (NumberFormatException e) {
            showAlert(Alert.AlertType.ERROR, "Error", "Please enter a valid numeric amount.");
        }
    }

    @FXML
    private void handleCancel() {
        ((Stage) customerComboBox.getScene().getWindow()).close();
    }

    private void setupCustomerComboBox() {
        // Enable editable to allow typing
        customerComboBox.setEditable(true);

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

        List<Customer> customers = customerDAO.getAllCustomers();
        customerComboBox.setItems(FXCollections.observableArrayList(customers));

        // Add a listener to filter items as the user types (simple autocomplete)
        customerComboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (!customerComboBox.isShowing() && customerComboBox.getEditor().isFocused()) {
                customerComboBox.show();
            }
        });

        // Handle focus lost to ensure valid selection
        customerComboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                String text = customerComboBox.getEditor().getText();
                Customer current = customerComboBox.getValue();

                // If text is empty, clear selection
                if (text == null || text.trim().isEmpty()) {
                    customerComboBox.setValue(null);
                    return;
                }

                // If current selection matches text, do nothing
                if (current != null && current.getName().equalsIgnoreCase(text)) {
                    return;
                }

                // Try to find a match
                Customer match = findCustomerMatch(customerComboBox.getItems(), text);

                if (match != null) {
                    customerComboBox.setValue(match);
                } else {
                    // Invalid entry, clear it to force valid selection
                    customerComboBox.setValue(null);
                    customerComboBox.getEditor().setText("");
                }
            }
        });
    }

    private void setupInvoiceComboBox() {
        invoiceComboBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(SaleInvoice invoice) {
                return invoice == null ? "" : String.format("%s (Bal: Rs. %.2f)",
                        invoice.getInvoiceNo(), defaultZero(invoice.getBalanceAmount()));
            }

            @Override
            public SaleInvoice fromString(String string) {
                return null;
            }
        });
    }

    private void loadPendingInvoices(int customerId) {
        List<SaleInvoice> pendingInvoices = customerPaymentDAO.getPendingInvoicesByCustomer(customerId);
        invoiceComboBox.setItems(FXCollections.observableArrayList(pendingInvoices));
        if (initialInvoice != null) {
            pendingInvoices.stream()
                    .filter(invoice -> invoice.getId() == initialInvoice.getId())
                    .findFirst()
                    .ifPresent(invoice -> invoiceComboBox.getSelectionModel().select(invoice));
            if (invoiceComboBox.getValue() != null) {
                initialInvoice = null;
                return;
            }
        }
        if (pendingInvoices.size() == 1) {
            invoiceComboBox.getSelectionModel().selectFirst();
        } else {
            invoiceComboBox.getSelectionModel().clearSelection();
        }
    }

    private void applyInitialSelectionIfReady() {
        if (!initialized || customerComboBox == null) {
            return;
        }
        if (initialCustomer != null) {
            customerComboBox.getItems().stream()
                    .filter(customer -> customer.getId() == initialCustomer.getId())
                    .findFirst()
                    .ifPresent(customer -> customerComboBox.getSelectionModel().select(customer));
        }
    }



    private BigDecimal defaultZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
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

        // Exact match check
        for (Customer c : customers) {
            if (c.getName().equalsIgnoreCase(query)) return c;
        }

        // Prefix match check
        for (Customer c : customers) {
            if (c.getName().toLowerCase().startsWith(query)) return c;
        }

        return null;
    }
}
