package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.dao.VendorPaymentDAO;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.Vendor;
import javafx.collections.FXCollections;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.Stage;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;

public class VendorPaymentController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(VendorPaymentController.class);

    @FXML private ComboBox<Vendor> vendorComboBox;
    @FXML private Label balanceLabel;
    @FXML private ComboBox<PurchaseInvoice> invoiceComboBox;
    @FXML private DatePicker paymentDate;
    @FXML private TextField amountField;
    @FXML private ComboBox<String> modeComboBox;
    @FXML private TextArea notesField;

    private VendorDAO vendorDAO = new VendorDAO();
    private VendorPaymentDAO vendorPaymentDAO = new VendorPaymentDAO();
    private PurchaseDAO purchaseDAO = new PurchaseDAO();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupVendorComboBox();
        setupInvoiceComboBox();
        modeComboBox.setItems(FXCollections.observableArrayList("Cash", "Bank Transfer", "UPI", "Cheque"));
        modeComboBox.setValue("Cash");
        paymentDate.setValue(LocalDate.now());
        invoiceComboBox.setDisable(true);

        // Listen for vendor change
        vendorComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                balanceLabel.setText("Bal: Rs. " + String.format("%.2f", defaultZero(newVal.getOutstandingBalance())));
                invoiceComboBox.setDisable(false);
                loadPendingInvoices(newVal.getId());
            } else {
                balanceLabel.setText("Bal: Rs. 0.00");
                invoiceComboBox.setItems(FXCollections.observableArrayList());
                invoiceComboBox.setDisable(true);
                amountField.clear();
            }
        });

        // Listen for invoice selection
        invoiceComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                amountField.setText(defaultZero(newVal.getBalanceAmount()).toPlainString());
            } else {
                amountField.clear();
            }
        });

        Platform.runLater(this::autoSelectOnlyVendorIfPresent);
    }

    private void setupInvoiceComboBox() {
        invoiceComboBox.setConverter(new StringConverter<PurchaseInvoice>() {
            @Override
            public String toString(PurchaseInvoice pi) {
                return pi == null ? "" : String.format("%s (Bal: Rs. %.2f)", pi.getInvoiceNo(), defaultZero(pi.getBalanceAmount()));
            }
            @Override
            public PurchaseInvoice fromString(String string) {
                return null;
            }
        });
    }

    private void loadPendingInvoices(int vendorId) {
        java.util.List<PurchaseInvoice> pendingInvoices = purchaseDAO.getPendingInvoicesByVendor(vendorId);
        logger.debug("Loaded {} pending invoices for vendor {}", pendingInvoices.size(), vendorId);
        invoiceComboBox.setItems(FXCollections.observableArrayList(pendingInvoices));
        invoiceComboBox.setDisable(pendingInvoices.isEmpty());
        if (pendingInvoices.size() == 1) {
            invoiceComboBox.getSelectionModel().selectFirst();
        } else {
            invoiceComboBox.getSelectionModel().clearSelection();
            amountField.clear();
        }
    }

    private void setupVendorComboBox() {
        // StringConverter to display only the vendor name
        vendorComboBox.setConverter(new javafx.util.StringConverter<Vendor>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName();
            }
            @Override
            public Vendor fromString(String string) {
                return null;
            }
        });

        vendorComboBox.setCellFactory(lv -> new ListCell<Vendor>() {
            @Override
            protected void updateItem(Vendor item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName());
            }
        });

        loadVendors();

        vendorComboBox.getEditor().setOnAction(event -> syncVendorSelectionFromEditor());
        vendorComboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                syncVendorSelectionFromEditor();
            }
        });

        // Optional: Add autocomplete for better UX if many vendors exist
        org.controlsfx.control.textfield.TextFields.bindAutoCompletion(
            vendorComboBox.getEditor(), 
            vendorComboBox.getItems()
        );
    }

    private void loadVendors() {
        java.util.List<Vendor> vendors = vendorDAO.getAllVendors();
        logger.debug("Loaded {} vendors into vendor payment dialog", vendors.size());
        vendorComboBox.setItems(FXCollections.observableArrayList(vendors));
    }

    private void autoSelectOnlyVendorIfPresent() {
        if (vendorComboBox.getValue() == null && vendorComboBox.getItems().size() == 1) {
            vendorComboBox.getSelectionModel().selectFirst();
            logger.debug("Auto-selected the only available vendor for vendor payment dialog.");
        }
    }

    @FXML
    private void handleSavePayment() {
        syncVendorSelectionFromEditor();
        Vendor selected = vendorComboBox.getValue();
        if (selected == null) {
            showAlert("Required", "Please select a valid vendor.");
            return;
        }

        String amountStr = amountField.getText();
        if (amountStr == null || amountStr.isEmpty()) {
            showAlert("Required", "Please enter an amount.");
            return;
        }

        try {
            BigDecimal amount = new BigDecimal(amountStr);
            PurchaseInvoice linkedInvoice = invoiceComboBox.getValue();
            logger.info("Attempting vendor payment save. vendorId={}, invoiceId={}, amount={}, mode={}",
                    selected.getId(),
                    linkedInvoice != null ? linkedInvoice.getId() : null,
                    amount,
                    modeComboBox.getValue());
            if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                showAlert("Error", "Payment amount must be greater than zero.");
                return;
            }
            if (paymentDate.getValue() == null) {
                showAlert("Required", "Please select a payment date.");
                return;
            }
            
            com.saitech.pos.model.VendorPayment payment = new com.saitech.pos.model.VendorPayment();
            payment.setVendorId(selected.getId());
            
            if (linkedInvoice != null) {
                BigDecimal invoiceBalance = defaultZero(linkedInvoice.getBalanceAmount());
                if (amount.compareTo(invoiceBalance) > 0) {
                    showAlert("Error", "Payment amount cannot exceed the selected invoice balance.");
                    return;
                }
                payment.setPurchaseInvoiceId(linkedInvoice.getId());
                payment.setPurchaseInvoiceNo(linkedInvoice.getInvoiceNo());
            } else if (amount.compareTo(defaultZero(selected.getOutstandingBalance())) > 0) {
                showAlert("Error", "Payment amount cannot exceed the vendor outstanding balance.");
                return;
            }
            
            payment.setPaymentDate(paymentDate.getValue());
            payment.setAmount(amount);
            payment.setPaymentMode(modeComboBox.getValue());
            payment.setNotes(notesField.getText());
            
            if (vendorPaymentDAO.savePayment(payment)) {
                logger.info("Vendor payment saved successfully. paymentId={}, vendorId={}, amount={}",
                        payment.getId(), payment.getVendorId(), payment.getAmount());
                String msg = "Payment of Rs. " + amount + " recorded for " + selected.getName();
                if (linkedInvoice != null) {
                    msg += " against Invoice " + linkedInvoice.getInvoiceNo();
                } else {
                    msg += " and allocated to pending invoices.";
                }
                showAlert("Success", msg);
                handleCancel();
            } else {
                logger.warn("Vendor payment save returned false for vendorId={}, invoiceId={}, amount={}",
                        payment.getVendorId(), payment.getPurchaseInvoiceId(), payment.getAmount());
                showAlert("Error", "Failed to save payment to database.");
            }
        } catch (NumberFormatException e) {
            showAlert("Error", "Please enter a valid numeric amount.");
        }
    }

    @FXML
    private void handleCancel() {
        ((Stage) vendorComboBox.getScene().getWindow()).close();
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private BigDecimal defaultZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private void syncVendorSelectionFromEditor() {
        String typedValue = vendorComboBox.getEditor().getText();
        if (typedValue == null || typedValue.trim().isEmpty()) {
            clearVendorSelection();
            return;
        }

        Vendor matchedVendor = findVendorMatch(vendorComboBox.getItems(), typedValue);

        if (matchedVendor == null) {
            clearVendorSelection();
            return;
        }

        if (matchedVendor != vendorComboBox.getValue()) {
            vendorComboBox.getSelectionModel().select(matchedVendor);
        }
        vendorComboBox.getEditor().setText(matchedVendor.getName());
    }

    private void clearVendorSelection() {
        vendorComboBox.getSelectionModel().clearSelection();
        if (invoiceComboBox != null) {
            invoiceComboBox.getSelectionModel().clearSelection();
            invoiceComboBox.setItems(FXCollections.observableArrayList());
            invoiceComboBox.setDisable(true);
        }
        if (balanceLabel != null) {
            balanceLabel.setText("Bal: Rs. 0.00");
        }
        if (amountField != null) {
            amountField.clear();
        }
    }

    static Vendor findVendorMatch(List<Vendor> vendors, String typedValue) {
        if (vendors == null || typedValue == null || typedValue.trim().isEmpty()) {
            return null;
        }
        String normalizedTypedValue = typedValue.trim().toLowerCase(Locale.ROOT);
        return vendors.stream()
                .filter(vendor -> vendor.getName() != null)
                .filter(vendor -> vendor.getName().trim().equalsIgnoreCase(typedValue.trim()))
                .findFirst()
                .orElseGet(() -> vendors.stream()
                        .filter(vendor -> vendor.getName() != null)
                        .filter(vendor -> vendor.getName().trim().toLowerCase(Locale.ROOT).startsWith(normalizedTypedValue))
                        .findFirst()
                        .orElse(null));
    }
}
