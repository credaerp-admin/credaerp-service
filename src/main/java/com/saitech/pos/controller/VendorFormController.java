package com.saitech.pos.controller;

import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.GstComplianceUtil;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;

import java.math.BigDecimal;
import java.util.List;
import java.util.regex.Pattern;

public class VendorFormController {
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE
    );

    @FXML
    private TextField nameField;
    @FXML
    private TextField legalNameField;
    @FXML
    private TextField contactPersonField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField emailField;
    @FXML
    private TextField gstNoField;
    @FXML
    private TextField stateCodeField;
    @FXML
    private ComboBox<String> gstRegistrationTypeComboBox;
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
    @FXML
    private Button cancelBtn;
    @FXML
    private Button saveBtn;

    private final VendorDAO vendorDAO = new VendorDAO();
    private boolean saveClicked = false;
    private Vendor currentVendor;

    @FXML
    public void initialize() {
        if (gstRegistrationTypeComboBox != null) {
            gstRegistrationTypeComboBox.getItems().setAll(
                    List.of(
                            GstComplianceUtil.REGISTRATION_UNREGISTERED,
                            GstComplianceUtil.REGISTRATION_REGISTERED,
                            GstComplianceUtil.REGISTRATION_COMPOSITION,
                            GstComplianceUtil.REGISTRATION_SEZ,
                            GstComplianceUtil.REGISTRATION_CONSUMER
                    )
            );
            gstRegistrationTypeComboBox.setValue(GstComplianceUtil.REGISTRATION_UNREGISTERED);
        }
        if (gstNoField != null) {
            gstNoField.textProperty().addListener((obs, oldValue, newValue) -> applyDerivedComplianceFields());
        }
    }

    public void setVendor(Vendor vendor) {
        this.currentVendor = vendor;
        if (vendor != null) {
            nameField.setText(vendor.getName());
            legalNameField.setText(vendor.getLegalName());
            contactPersonField.setText(vendor.getContactPerson());
            phoneField.setText(vendor.getPhone());
            emailField.setText(vendor.getEmail());
            gstNoField.setText(vendor.getGstNo());
            stateCodeField.setText(vendor.getStateCode());
            if (gstRegistrationTypeComboBox != null) {
                String registrationType = GstComplianceUtil.trimToEmpty(vendor.getGstRegistrationType());
                gstRegistrationTypeComboBox.setValue(
                        registrationType.isEmpty() ? GstComplianceUtil.REGISTRATION_UNREGISTERED : registrationType
                );
            }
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
        applyDerivedComplianceFields();
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (!isInputValid()) {
            return;
        }
        if (currentVendor == null) {
            currentVendor = new Vendor();
        }

        String normalizedGstin = GstComplianceUtil.normalizeGstin(gstNoField.getText());
        currentVendor.setName(nameField.getText().trim());
        currentVendor.setLegalName(GstComplianceUtil.resolveLegalName(legalNameField.getText(), nameField.getText()));
        currentVendor.setContactPerson(contactPersonField.getText().trim());
        currentVendor.setPhone(phoneField.getText().trim());
        currentVendor.setEmail(emailField.getText().trim());
        currentVendor.setGstNo(normalizedGstin);
        currentVendor.setStateCode(GstComplianceUtil.resolvePlaceOfSupplyStateCode(
                stateCodeField.getText(),
                normalizedGstin,
                ""
        ));
        currentVendor.setGstRegistrationType(GstComplianceUtil.resolveRegistrationType(
                gstRegistrationTypeComboBox != null ? gstRegistrationTypeComboBox.getValue() : "",
                normalizedGstin
        ));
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

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private boolean isInputValid() {
        StringBuilder errorMessage = new StringBuilder();

        if (nameField.getText() == null || nameField.getText().trim().isEmpty()) {
            errorMessage.append("Vendor Name is required.\n");
        }

        if (phoneField.getText() == null || phoneField.getText().trim().isEmpty()) {
            errorMessage.append("Phone Number is required.\n");
        } else if (!phoneField.getText().trim().matches("\\d{10}")) {
            errorMessage.append("Phone Number should be 10 digits.\n");
        }

        if (!isOptionalEmailValid(emailField.getText())) {
            errorMessage.append("Email Address is not valid.\n");
        }

        if (!GstComplianceUtil.isValidOptionalGstin(gstNoField.getText())) {
            errorMessage.append("GSTIN format is not valid.\n");
        }

        if (!GstComplianceUtil.isValidOptionalStateCode(stateCodeField.getText())) {
            errorMessage.append("State Code should be a 2-digit GST state code.\n");
        }

        try {
            parseNonNegativeAmount(openingBalanceField.getText(), "Opening balance");
        } catch (IllegalArgumentException e) {
            errorMessage.append(e.getMessage()).append('\n');
        }

        try {
            parseNonNegativeAmount(creditLimitField.getText(), "Credit limit");
        } catch (IllegalArgumentException e) {
            errorMessage.append(e.getMessage()).append('\n');
        }

        if (errorMessage.length() == 0) {
            return true;
        }
        showAlert("Validation Error", errorMessage.toString());
        return false;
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
        if (legalNameField != null) legalNameField.setDisable(busy);
        if (contactPersonField != null) contactPersonField.setDisable(busy);
        if (phoneField != null) phoneField.setDisable(busy);
        if (emailField != null) emailField.setDisable(busy);
        if (gstNoField != null) gstNoField.setDisable(busy);
        if (stateCodeField != null) stateCodeField.setDisable(busy);
        if (gstRegistrationTypeComboBox != null) gstRegistrationTypeComboBox.setDisable(busy);
        if (registrationNoField != null) registrationNoField.setDisable(busy);
        if (openingBalanceField != null) openingBalanceField.setDisable(busy);
        if (creditLimitField != null) creditLimitField.setDisable(busy);
        if (outstandingBalanceField != null) outstandingBalanceField.setDisable(busy);
        if (addressArea != null) addressArea.setDisable(busy);
        if (cancelBtn != null) cancelBtn.setDisable(busy);
        if (saveBtn != null) saveBtn.setDisable(busy);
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

    private void applyDerivedComplianceFields() {
        String normalizedGstin = GstComplianceUtil.normalizeGstin(gstNoField != null ? gstNoField.getText() : null);
        if (gstNoField != null && !normalizedGstin.equals(gstNoField.getText())) {
            gstNoField.setText(normalizedGstin);
            return;
        }
        String stateCodeFromGstin = GstComplianceUtil.extractStateCodeFromGstin(normalizedGstin);
        if (!stateCodeFromGstin.isEmpty() && stateCodeField != null) {
            stateCodeField.setText(stateCodeFromGstin);
        }
        if (gstRegistrationTypeComboBox != null) {
            gstRegistrationTypeComboBox.setValue(
                    GstComplianceUtil.resolveRegistrationType(gstRegistrationTypeComboBox.getValue(), normalizedGstin)
            );
        }
    }
}
