package com.saitech.pos.controller;

import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.dao.VendorPaymentDAO;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.util.Duration;
import javafx.util.StringConverter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.util.List;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class VendorPaymentController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(VendorPaymentController.class);
    private static final int VENDOR_LOOKUP_LIMIT = 30;
    private static final int MIN_VENDOR_SEARCH_LENGTH = 2;

    @FXML private ComboBox<Vendor> vendorComboBox;
    @FXML private Label balanceLabel;
    @FXML private ComboBox<PurchaseInvoice> invoiceComboBox;
    @FXML private DatePicker paymentDate;
    @FXML private TextField amountField;
    @FXML private ComboBox<String> modeComboBox;
    @FXML private TextArea notesField;
    @FXML private javafx.scene.control.Button confirmPaymentBtn;
    @FXML private javafx.scene.control.Button cancelPaymentBtn;

    private final VendorDAO vendorDAO = new VendorDAO();
    private final VendorPaymentDAO vendorPaymentDAO = new VendorPaymentDAO();
    private final PurchaseDAO purchaseDAO = new PurchaseDAO();
    private final AtomicLong vendorSearchRequestVersion = new AtomicLong();
    private final AtomicLong pendingInvoiceRequestVersion = new AtomicLong();
    private final PauseTransition vendorSearchDebounce = new PauseTransition(Duration.millis(250));
    private boolean vendorEditorInternalUpdate;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupVendorComboBox();
        setupInvoiceComboBox();
        modeComboBox.setItems(FXCollections.observableArrayList("Cash", "Bank Transfer", "UPI", "Cheque"));
        modeComboBox.setValue("Cash");
        paymentDate.setValue(LocalDate.now());
        invoiceComboBox.setDisable(true);

        vendorComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            pendingInvoiceRequestVersion.incrementAndGet();
            if (newVal != null) {
                balanceLabel.setText("Bal: Rs. " + String.format("%.2f", defaultZero(newVal.getOutstandingBalance())));
                syncVendorEditorText(newVal.getName());
                loadPendingInvoicesAsync(newVal.getId());
            } else {
                balanceLabel.setText("Bal: Rs. 0.00");
                invoiceComboBox.setItems(FXCollections.observableArrayList());
                invoiceComboBox.setDisable(true);
                amountField.clear();
            }
        });

        invoiceComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                amountField.setText(defaultZero(newVal.getBalanceAmount()).toPlainString());
            } else {
                amountField.clear();
            }
        });

        loadVendorOptions("");
        Platform.runLater(this::autoSelectOnlyVendorIfPresent);
    }

    private void setupInvoiceComboBox() {
        invoiceComboBox.setConverter(new StringConverter<>() {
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

    private void loadPendingInvoicesAsync(int vendorId) {
        long requestVersion = pendingInvoiceRequestVersion.incrementAndGet();
        invoiceComboBox.setDisable(true);
        invoiceComboBox.setItems(FXCollections.observableArrayList());
        amountField.clear();

        Task<List<PurchaseInvoice>> loadTask = new Task<>() {
            @Override
            protected List<PurchaseInvoice> call() {
                return purchaseDAO.getPendingInvoicesByVendor(vendorId);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != pendingInvoiceRequestVersion.get()) {
                    return;
                }
                Vendor selectedVendor = vendorComboBox.getValue();
                if (selectedVendor == null || selectedVendor.getId() != vendorId) {
                    return;
                }

                List<PurchaseInvoice> pendingInvoices = getValue();
                logger.debug("Loaded {} pending invoices for vendor {}", pendingInvoices.size(), vendorId);
                invoiceComboBox.setItems(FXCollections.observableArrayList(pendingInvoices));
                refreshInvoiceComboState();
                if (pendingInvoices.size() == 1) {
                    invoiceComboBox.getSelectionModel().selectFirst();
                } else {
                    invoiceComboBox.getSelectionModel().clearSelection();
                    amountField.clear();
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != pendingInvoiceRequestVersion.get()) {
                    return;
                }
                refreshInvoiceComboState();
                logger.error("Failed to load pending invoices for vendor {}", vendorId, getException());
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void setupVendorComboBox() {
        vendorComboBox.setEditable(true);
        vendorComboBox.getEditor().setPromptText("Type vendor name or phone");
        vendorSearchDebounce.setOnFinished(event -> loadVendorOptions(vendorComboBox.getEditor().getText()));

        vendorComboBox.setConverter(new StringConverter<>() {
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

        vendorComboBox.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(Vendor item, boolean empty) {
                super.updateItem(item, empty);
                setText(empty || item == null ? null : item.getName());
            }
        });

        vendorComboBox.getEditor().textProperty().addListener((obs, oldText, newText) -> {
            if (vendorEditorInternalUpdate) {
                return;
            }
            Vendor selected = vendorComboBox.getValue();
            String trimmed = newText == null ? "" : newText.trim();
            if (selected != null && selected.getName() != null && selected.getName().equalsIgnoreCase(trimmed)) {
                return;
            }
            if (selected != null) {
                vendorComboBox.getSelectionModel().clearSelection();
            }
            if (trimmed.isEmpty() || trimmed.length() >= MIN_VENDOR_SEARCH_LENGTH) {
                vendorSearchDebounce.playFromStart();
            }
            if (!vendorComboBox.isShowing() && vendorComboBox.getEditor().isFocused() && !vendorComboBox.isDisabled()) {
                vendorComboBox.show();
            }
        });

        vendorComboBox.getEditor().focusedProperty().addListener((obs, wasFocused, isFocused) -> {
            if (!isFocused) {
                String text = vendorComboBox.getEditor().getText();
                Vendor current = vendorComboBox.getValue();
                if (text == null || text.trim().isEmpty()) {
                    vendorComboBox.setValue(null);
                    syncVendorEditorText("");
                    return;
                }
                if (current != null && current.getName().equalsIgnoreCase(text.trim())) {
                    return;
                }

                Vendor match = findVendorMatch(vendorComboBox.getItems(), text);
                if (match != null) {
                    selectVendor(match);
                } else if (current != null) {
                    // Stability Fix: Revert text to current selection instead of clearing
                    syncVendorEditorText(current.getName());
                } else {
                    vendorComboBox.setValue(null);
                    syncVendorEditorText("");
                }
            }
        });
    }

    private void loadVendorOptions(String rawQuery) {
        String query = rawQuery == null ? "" : rawQuery.trim();
        if (!query.isEmpty() && query.length() < MIN_VENDOR_SEARCH_LENGTH) {
            return;
        }

        long requestVersion = vendorSearchRequestVersion.incrementAndGet();
        vendorComboBox.setDisable(true);

        Task<List<Vendor>> loadTask = new Task<>() {
            @Override
            protected List<Vendor> call() {
                if (query.isEmpty()) {
                    return vendorDAO.getVendorsPage(null, 0, VENDOR_LOOKUP_LIMIT);
                }
                return vendorDAO.searchVendors(query, VENDOR_LOOKUP_LIMIT);
            }

            @Override
            protected void succeeded() {
                if (requestVersion != vendorSearchRequestVersion.get()) {
                    return;
                }
                List<Vendor> vendors = getValue();
                logger.debug("Loaded {} vendors into vendor payment dialog", vendors.size());
                vendorComboBox.setItems(FXCollections.observableArrayList(vendors));
                vendorComboBox.setDisable(false);
                autoSelectOnlyVendorIfPresent();
                if (vendorComboBox.getEditor().isFocused() && !vendorComboBox.getItems().isEmpty() && !vendorComboBox.isShowing()) {
                    vendorComboBox.show();
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != vendorSearchRequestVersion.get()) {
                    return;
                }
                vendorComboBox.setDisable(false);
                logger.error("Failed to load vendors for vendor payment dialog", getException());
            }
        };
        AppExecutor.runTask(loadTask);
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
                Alert advance = new Alert(Alert.AlertType.CONFIRMATION);
                advance.setTitle("Record Vendor Advance?");
                advance.setHeaderText("Payment exceeds the current vendor balance");
                advance.setContentText("The excess amount will be recorded as an unallocated vendor advance and can be allocated against future purchase invoices. Continue?");
                if (advance.showAndWait().orElse(ButtonType.CANCEL) != ButtonType.OK) {
                    return;
                }
            }

            payment.setPaymentDate(paymentDate.getValue());
            payment.setAmount(amount);
            payment.setPaymentMode(modeComboBox.getValue());
            payment.setNotes(notesField.getText());

            setSaveBusy(true);
            Task<Boolean> saveTask = new Task<>() {
                @Override
                protected Boolean call() {
                    return vendorPaymentDAO.savePayment(payment);
                }

                @Override
                protected void succeeded() {
                    setSaveBusy(false);
                    if (Boolean.TRUE.equals(getValue())) {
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
                }

                @Override
                protected void failed() {
                    setSaveBusy(false);
                    logger.error("Failed to save vendor payment for vendor {}", selected.getId(), getException());
                    showAlert("Error", "Failed to save payment: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(saveTask);
        } catch (NumberFormatException e) {
            showAlert("Error", "Please enter a valid numeric amount.");
        }
    }

    @FXML
    private void handleCancel() {
        ((Stage) vendorComboBox.getScene().getWindow()).close();
    }

    private void selectVendor(Vendor vendor) {
        if (vendor == null) {
            return;
        }
        vendorComboBox.getSelectionModel().select(vendor);
        syncVendorEditorText(vendor.getName());
    }

    private void syncVendorEditorText(String text) {
        vendorEditorInternalUpdate = true;
        try {
            vendorComboBox.getEditor().setText(text != null ? text : "");
        } finally {
            vendorEditorInternalUpdate = false;
        }
    }

    private void showAlert(String title, String message) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void refreshInvoiceComboState() {
        if (invoiceComboBox == null) {
            return;
        }
        Vendor selectedVendor = vendorComboBox != null ? vendorComboBox.getValue() : null;
        boolean hasInvoices = invoiceComboBox.getItems() != null && !invoiceComboBox.getItems().isEmpty();
        invoiceComboBox.setDisable(selectedVendor == null || !hasInvoices);
    }

    private void setSaveBusy(boolean busy) {
        if (vendorComboBox != null) vendorComboBox.setDisable(busy);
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
        if (confirmPaymentBtn != null) confirmPaymentBtn.setDisable(busy);
        if (cancelPaymentBtn != null) cancelPaymentBtn.setDisable(busy);
    }

    private BigDecimal defaultZero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }

    private static Vendor findVendorMatch(List<Vendor> vendors, String text) {
        if (text == null || text.trim().isEmpty()) {
            return null;
        }
        String query = text.trim().toLowerCase();

        for (Vendor vendor : vendors) {
            if (vendor.getName().equalsIgnoreCase(query)) {
                return vendor;
            }
        }

        for (Vendor vendor : vendors) {
            if (vendor.getName().toLowerCase().startsWith(query)) {
                return vendor;
            }
        }

        return null;
    }
}
