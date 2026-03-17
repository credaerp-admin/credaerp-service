package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.Stage;

public class VendorFormController {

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
            try {
                currentVendor.setOpeningBalance(new java.math.BigDecimal(openingBalanceField.getText().trim()));
            } catch (Exception e) {
                currentVendor.setOpeningBalance(java.math.BigDecimal.ZERO);
            }
            try {
                currentVendor.setCreditLimit(new java.math.BigDecimal(creditLimitField.getText().trim()));
            } catch (Exception e) {
                currentVendor.setCreditLimit(java.math.BigDecimal.ZERO);
            }
            currentVendor.setAddress(addressArea.getText().trim());

            if (vendorDAO.saveVendor(currentVendor)) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save vendor record. Please check logs.");
            }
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
}