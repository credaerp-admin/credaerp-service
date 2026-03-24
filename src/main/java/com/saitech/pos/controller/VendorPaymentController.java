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
        // Enable editable to allow typing
        vendorComboBox.setEditable(true);
        
        // StringConverter to display only the vendor name and handle text-to-object conversion
        vendorComboBox.setConverter(new javafx.util.StringConverter<Vendor>() {
            @Override
            public String toString(Vendor v) {
                return v == null ? "" : v.getName();
            }
            @Override
            public Vendor fromString(String string) {
                if (string == null || string.trim().isEmpty()) {
                    return null;
                }
                return vendorComboBox.getItems().stream()
                        .filter(v -> v.getName().equalsIgnoreCase(string.trim()))
                        .findFirst()
                        .orElse(null);
            }
        });

        // Custom CellFactory for the dropdown list
        vendorComboBox.setCellFactory(lv -> new ListCell<Vendor>() {
            @Override
            protected void updateItem(Vendor item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName());
            }
        });

        loadVendors();
        
        // Add a listener to filter items as the user types (simple autocomplete)
        vendorComboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (!vendorComboBox.isShowing() && vendorComboBox.getEditor().isFocused()) {
               vendorComboBox.show();
            }
        });
        
        // Handle focus lost to ensure valid selection
        vendorComboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                String text = vendorComboBox.getEditor().getText();
                Vendor current = vendorComboBox.getValue();
                
                // If text is empty, clear selection
                if (text == null || text.trim().isEmpty()) {
                     vendorComboBox.setValue(null);
                     return;
                }
                
                // If current selection matches text, do nothing
                if (current != null && current.getName().equalsIgnoreCase(text)) {
                    return;
                }
                
                // Try to find a match
                Vendor match = vendorComboBox.getItems().stream()
                        .filter(v -> v.getName().equalsIgnoreCase(text.trim()))
                        .findFirst()
                        .orElse(null);
                
                if (match != null) {
                    vendorComboBox.setValue(match);
                } else {
                    // Invalid entry, revert to null or previous valid (optional decision)
                    // For now, let's clear it to force valid selection
                    vendorComboBox.setValue(null); 
                    vendorComboBox.getEditor().setText(""); 
                }
            }
        });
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


}
