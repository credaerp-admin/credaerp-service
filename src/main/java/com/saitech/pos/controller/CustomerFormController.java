package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.GstComplianceUtil;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import java.util.List;
import java.util.regex.Pattern;

public class CustomerFormController {
    private static final Pattern EMAIL_PATTERN = Pattern.compile(
            "^[A-Z0-9._%+-]+@[A-Z0-9.-]+\\.[A-Z]{2,}$",
            Pattern.CASE_INSENSITIVE
    );

    @FXML
    private Label formTitle;
    @FXML
    private TextField nameField;
    @FXML
    private TextField legalNameField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField emailField;
    @FXML
    private TextField doctorNameField;
    @FXML
    private TextField addressField;
    @FXML
    private TextField pincodeField;
    @FXML
    private TextField gstNoField;
    @FXML
    private TextField stateCodeField;
    @FXML
    private ComboBox<String> gstRegistrationTypeComboBox;
    @FXML
    private Button customerFormCancelBtn;
    @FXML
    private Button customerFormSaveBtn;

    private final CustomerDAO customerDAO = new CustomerDAO();
    private boolean saveClicked = false;
    private Customer currentCustomer;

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

    public void setCustomer(Customer customer) {
        this.currentCustomer = customer;
        if (customer != null) {
            if (formTitle != null) {
                formTitle.setText("Edit Patient Details");
            }
            nameField.setText(customer.getName());
            legalNameField.setText(customer.getLegalName());
            phoneField.setText(customer.getPhone());
            emailField.setText(customer.getEmail());
            doctorNameField.setText(customer.getDoctorName());
            addressField.setText(customer.getAddress());
            pincodeField.setText(customer.getPincode());
            gstNoField.setText(customer.getGstNo());
            stateCodeField.setText(customer.getStateCode());
            if (gstRegistrationTypeComboBox != null) {
                String registrationType = GstComplianceUtil.trimToEmpty(customer.getGstRegistrationType());
                gstRegistrationTypeComboBox.setValue(
                        registrationType.isEmpty() ? GstComplianceUtil.REGISTRATION_UNREGISTERED : registrationType
                );
            }
        }
        applyDerivedComplianceFields();
    }

    public void setInitialPhone(String phone) {
        if (phoneField != null) {
            phoneField.setText(phone);
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    public Customer getSavedCustomer() {
        return currentCustomer;
    }

    @FXML
    private void handleSave() {
        if (!isInputValid()) {
            return;
        }

        String normalizedGstin = GstComplianceUtil.normalizeGstin(trimmedText(gstNoField));
        String resolvedStateCode = GstComplianceUtil.resolvePlaceOfSupplyStateCode(
                trimmedText(stateCodeField),
                normalizedGstin,
                ""
        );
        String resolvedRegistrationType = GstComplianceUtil.resolveRegistrationType(
                gstRegistrationTypeComboBox != null ? gstRegistrationTypeComboBox.getValue() : "",
                normalizedGstin
        );

        Customer customerToSave = currentCustomer != null ? currentCustomer : new Customer();
        customerToSave.setName(trimmedText(nameField));
        customerToSave.setLegalName(GstComplianceUtil.resolveLegalName(trimmedText(legalNameField), trimmedText(nameField)));
        customerToSave.setPhone(trimmedText(phoneField));
        customerToSave.setEmail(trimmedText(emailField));
        customerToSave.setDoctorName(trimmedText(doctorNameField));
        customerToSave.setAddress(trimmedText(addressField));
        customerToSave.setPincode(trimmedText(pincodeField));
        customerToSave.setGstNo(normalizedGstin);
        customerToSave.setStateCode(resolvedStateCode);
        customerToSave.setGstRegistrationType(resolvedRegistrationType);

        setFormBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return customerDAO.saveCustomer(customerToSave);
            }

            @Override
            protected void succeeded() {
                setFormBusy(false);
                if (Boolean.TRUE.equals(getValue())) {
                    currentCustomer = customerToSave;
                    saveClicked = true;
                    closeStage();
                } else {
                    showAlert("Error", "Could not save patient record. Mobile number might already exist.");
                }
            }

            @Override
            protected void failed() {
                setFormBusy(false);
                showAlert("Error", "Could not save patient record: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private boolean isInputValid() {
        StringBuilder errmsg = new StringBuilder();
        if (trimmedText(nameField).isEmpty()) {
            errmsg.append("Patient Name is required.\n");
        }
        if (trimmedText(phoneField).isEmpty()) {
            errmsg.append("Mobile Number is required.\n");
        } else if (!trimmedText(phoneField).matches("\\d{10}")) {
            errmsg.append("Mobile Number should be 10 digits.\n");
        }
        if (!trimmedText(emailField).isEmpty() && !EMAIL_PATTERN.matcher(trimmedText(emailField)).matches()) {
            errmsg.append("Email Address is not valid.\n");
        }
        if (!trimmedText(pincodeField).isEmpty() && !trimmedText(pincodeField).matches("\\d{6}")) {
            errmsg.append("Pincode should be 6 digits.\n");
        }
        if (!GstComplianceUtil.isValidOptionalGstin(trimmedText(gstNoField))) {
            errmsg.append("GSTIN format is not valid.\n");
        }
        if (!GstComplianceUtil.isValidOptionalStateCode(trimmedText(stateCodeField))) {
            errmsg.append("State Code should be a 2-digit GST state code.\n");
        }

        if (errmsg.length() == 0) {
            return true;
        }
        showAlert("Validation Error", errmsg.toString());
        return false;
    }

    private String trimmedText(TextField field) {
        return field != null && field.getText() != null ? field.getText().trim() : "";
    }

    private void setFormBusy(boolean busy) {
        if (nameField != null) nameField.setDisable(busy);
        if (legalNameField != null) legalNameField.setDisable(busy);
        if (phoneField != null) phoneField.setDisable(busy);
        if (emailField != null) emailField.setDisable(busy);
        if (doctorNameField != null) doctorNameField.setDisable(busy);
        if (addressField != null) addressField.setDisable(busy);
        if (pincodeField != null) pincodeField.setDisable(busy);
        if (gstNoField != null) gstNoField.setDisable(busy);
        if (stateCodeField != null) stateCodeField.setDisable(busy);
        if (gstRegistrationTypeComboBox != null) gstRegistrationTypeComboBox.setDisable(busy);
        if (customerFormSaveBtn != null) customerFormSaveBtn.setDisable(busy);
        if (customerFormCancelBtn != null) customerFormCancelBtn.setDisable(busy);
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

    private void applyDerivedComplianceFields() {
        String normalizedGstin = GstComplianceUtil.normalizeGstin(trimmedText(gstNoField));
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
