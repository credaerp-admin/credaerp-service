package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.util.regex.Pattern;

public class VendorFormController {

    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE
    );
    private static final Pattern GSTIN_PATTERN = Pattern.compile(
            "^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z]$",
            Pattern.CASE_INSENSITIVE
    );

    @FXML
    private TextField nameField;
    @FXML
    private TextField contactPersonField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField emailField;
    @FXML
    private TextField gstNoField;
    @FXML
    private TextField registrationNoField;
    @FXML
    private TextField openingBalanceField;
    @FXML
    private TextField creditLimitField;
    @FXML
    private TextField outstandingBalanceField;
    @FXML
    private TextArea addressArea;

    private VendorDAO vendorDAO = new VendorDAO();
    private boolean saveClicked = false;
    private Vendor currentVendor;

    @FXML
    public void initialize() {
    }

    public void setVendor(Vendor vendor) {
        this.currentVendor = vendor;
        if (vendor != null) {
            nameField.setText(vendor.getName());
            contactPersonField.setText(vendor.getContactPerson()); // Make sure your Vendor model has this field
            phoneField.setText(vendor.getPhone()); // Make sure your Vendor model has this field
            emailField.setText(vendor.getEmail());
            gstNoField.setText(vendor.getGstNo());
            registrationNoField.setText(vendor.getRegistrationNo());
            openingBalanceField.setText(vendor.getOpeningBalance() != null ? vendor.getOpeningBalance().toString() : "0.00");
            creditLimitField.setText(vendor.getCreditLimit() != null ? vendor.getCreditLimit().toString() : "0.00");
            outstandingBalanceField.setText(vendor.getOutstandingBalance() != null ? vendor.getOutstandingBalance().toString() : "0.00");
            addressArea.setText(vendor.getAddress());
        }
        boolean allowOpeningBalanceEdit = shouldAllowOpeningBalanceEdit(vendor);
        openingBalanceField.setEditable(allowOpeningBalanceEdit);
        openingBalanceField.setDisable(!allowOpeningBalanceEdit);
        openingBalanceField.setTooltip(allowOpeningBalanceEdit
                ? null
                : new Tooltip("Opening balance is a setup-only value. Use procurement invoices, returns, and vendor payments to adjust an existing supplier ledger."));
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (isInputValid()) {
            if (currentVendor == null) {
                currentVendor = new Vendor();
            }

            currentVendor.setName(nameField.getText().trim());
            currentVendor.setContactPerson(contactPersonField.getText().trim());
            currentVendor.setPhone(phoneField.getText().trim());
            currentVendor.setEmail(emailField.getText().trim());
            currentVendor.setGstNo(gstNoField.getText().trim());
            currentVendor.setRegistrationNo(registrationNoField.getText().trim());
            if (shouldAllowOpeningBalanceEdit(currentVendor)) {
                currentVendor.setOpeningBalance(parseNonNegativeAmount(openingBalanceField.getText(), "Opening balance"));
            }
            currentVendor.setCreditLimit(parseNonNegativeAmount(creditLimitField.getText(), "Credit limit"));
            currentVendor.setAddress(addressArea.getText().trim());

            setFormBusy(true);
            Task<Boolean> saveTask = new Task<>() {
                @Override
                protected Boolean call() {
                    return vendorDAO.saveVendor(currentVendor);
                }
            };
            saveTask.setOnSucceeded(e -> {
                setFormBusy(false);
                if (Boolean.TRUE.equals(saveTask.getValue())) {
                    saveClicked = true;
                    closeStage();
                } else {
                    showAlert("Error", "Could not save vendor record. Please check logs.");
                }
            });
            saveTask.setOnFailed(e -> {
                setFormBusy(false);
                showAlert("Error", "Could not save vendor record: " + saveTask.getException().getMessage());
            });
            AppExecutor.runTask(saveTask);
        }
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private boolean isInputValid() {
        String errorMessage = "";

        if (nameField.getText() == null || nameField.getText().trim().isEmpty()) {
            errorMessage += "Vendor Name is required.\n";
        }

        if (phoneField.getText() == null || phoneField.getText().trim().isEmpty()) {
            errorMessage += "Phone Number is required.\n";
        } else {
            // Basic phone number validation (optional)
            String phone = phoneField.getText().trim();
            if (!phone.matches("\\d{10}")) {
                errorMessage += "Phone Number should be 10 digits.\n";
            }
        }

        if (!isOptionalEmailValid(emailField.getText())) {
            errorMessage += "Email Address is not valid.\n";
        }

        if (!isOptionalGstinValid(gstNoField.getText())) {
            errorMessage += "GSTIN format is not valid.\n";
        }

        try {
            parseNonNegativeAmount(openingBalanceField.getText(), "Opening balance");
        } catch (IllegalArgumentException e) {
            errorMessage += e.getMessage() + "\n";
        }

        try {
            parseNonNegativeAmount(creditLimitField.getText(), "Credit limit");
        } catch (IllegalArgumentException e) {
            errorMessage += e.getMessage() + "\n";
        }

        if (errorMessage.isEmpty()) {
            return true;
        } else {
            showAlert("Validation Error", errorMessage);
            return false;
        }
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private void setFormBusy(boolean busy) {
        if (nameField != null) nameField.setDisable(busy);
        if (contactPersonField != null) contactPersonField.setDisable(busy);
        if (phoneField != null) phoneField.setDisable(busy);
        if (emailField != null) emailField.setDisable(busy);
        if (gstNoField != null) gstNoField.setDisable(busy);
        if (registrationNoField != null) registrationNoField.setDisable(busy);
        if (openingBalanceField != null) openingBalanceField.setDisable(busy);
        if (creditLimitField != null) creditLimitField.setDisable(busy);
        if (outstandingBalanceField != null) outstandingBalanceField.setDisable(busy);
        if (addressArea != null) addressArea.setDisable(busy);
    }

    static boolean shouldAllowOpeningBalanceEdit(Vendor vendor) {
        return vendor == null || vendor.getId() == 0;
    }

    static boolean isOptionalEmailValid(String email) {
        if (email == null || email.trim().isEmpty()) {
            return true;
        }
        return EMAIL_PATTERN.matcher(email.trim()).matches();
    }

    static boolean isOptionalGstinValid(String gstin) {
        if (gstin == null || gstin.trim().isEmpty()) {
            return true;
        }
        return GSTIN_PATTERN.matcher(gstin.trim()).matches();
    }

    static BigDecimal parseNonNegativeAmount(String text, String fieldName) {
        if (text == null || text.trim().isEmpty()) {
            return BigDecimal.ZERO;
        }
        try {
            BigDecimal value = new BigDecimal(text.trim());
            if (value.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(fieldName + " must be a valid amount.");
        }
    }
}
