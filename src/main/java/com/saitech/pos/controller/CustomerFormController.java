package com.saitech.pos.controller;

import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.model.Customer;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Capabilities;
import com.saitech.pos.util.GstComplianceUtil;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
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
    private Label formSubtitle;
    @FXML
    private Label identityCardTitle;
    @FXML
    private Label contextCardTitle;
    @FXML
    private VBox doctorBox;
    @FXML
    private VBox pincodeBox;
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
    private ComboBox<String> salutationComboBox;
    @FXML
    private ComboBox<String> gstRegistrationTypeComboBox;
    @FXML
    private VBox customerTypeBox;
    @FXML
    private ComboBox<String> customerTypeComboBox;
    @FXML
    private VBox creditLimitBox;
    @FXML
    private TextField creditLimitField;
    @FXML
    private VBox creditPeriodBox;
    @FXML
    private TextField creditPeriodDaysField;
    @FXML
    private Button customerFormCancelBtn;
    @FXML
    private Button customerFormSaveBtn;

    private final CustomerDAO customerDAO = new CustomerDAO();
    private boolean saveClicked = false;
    private Customer currentCustomer;

    @FXML
    public void initialize() {
        if (salutationComboBox != null) {
            salutationComboBox.getItems().setAll(
                    "", "Mr.", "Mrs.", "Ms.", "Miss", "Dr.", "Prof.", "Rev.", "Mx."
            );
            salutationComboBox.setValue("");
        }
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
            gstRegistrationTypeComboBox.setValue(GstComplianceUtil.REGISTRATION_CONSUMER);
        }
        if (customerTypeComboBox != null) {
            customerTypeComboBox.getItems().setAll("Retail (Standard)", "Wholesale / Bulk");
            customerTypeComboBox.setValue("Retail (Standard)");
        }
        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            if (legalNameField != null) legalNameField.setPromptText("Auto-fills from customer / business name if blank");
            if (emailField != null) emailField.setPromptText("customer@example.com");
            if (addressField != null) addressField.setPromptText("Billing / delivery address");
        }
        if (gstNoField != null) {
            gstNoField.textProperty().addListener((obs, oldValue, newValue) -> applyDerivedComplianceFields());
        }
        if (stateCodeField != null) {
            stateCodeField.setText(com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings().getStateCode());
        }
        applyTerminology();
    }

    private void applyTerminology() {
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        boolean isPharmacy = com.saitech.pos.util.FeatureFlags.isPharmacy();

        if (currentCustomer == null) {
            formTitle.setText(term + " Registration");
            formSubtitle.setText("Register new " + term.toLowerCase() + "s for credit sales and tracking");
        } else {
            formTitle.setText("Edit " + term + " Details");
        }

        identityCardTitle.setText(term + " Identity & Contact");
        contextCardTitle.setText(isPharmacy ? "Medical Context & Residence" : "Business Details & Residence");
        
        if (doctorBox != null) {
            doctorBox.setVisible(isPharmacy);
            doctorBox.setManaged(isPharmacy);
        }
        if (pincodeBox != null) {
            javafx.scene.layout.GridPane.setColumnIndex(pincodeBox, isPharmacy ? 1 : 0);
            javafx.scene.layout.GridPane.setColumnSpan(pincodeBox, isPharmacy ? 1 : 2);
        }
        if (customerTypeBox != null) {
            boolean showPartyPricing = Capabilities.supportsPartyPricing();
            customerTypeBox.setVisible(showPartyPricing);
            customerTypeBox.setManaged(showPartyPricing);
        }
        if (creditLimitBox != null) {
            boolean showCreditLimit = Capabilities.supportsCustomerCreditLimit();
            creditLimitBox.setVisible(showCreditLimit);
            creditLimitBox.setManaged(showCreditLimit);
        }
        if (creditPeriodBox != null) {
            boolean showCreditLimit = Capabilities.supportsCustomerCreditLimit();
            creditPeriodBox.setVisible(showCreditLimit);
            creditPeriodBox.setManaged(showCreditLimit);
        }
    }

    public void setCustomer(Customer customer) {
        this.currentCustomer = customer;
        applyTerminology();
        if (customer != null) {
            if (salutationComboBox != null) {
                String sal = customer.getSalutation();
                salutationComboBox.setValue(sal != null ? sal : "");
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
            if (creditLimitField != null) {
                creditLimitField.setText(customer.getCreditLimit() != null ? customer.getCreditLimit().toPlainString() : "0.00");
            }
            if (creditPeriodDaysField != null) {
                creditPeriodDaysField.setText(customer.getCreditPeriodDays() > 0 ? String.valueOf(customer.getCreditPeriodDays()) : "");
            }
            if (gstRegistrationTypeComboBox != null) {
                String registrationType = GstComplianceUtil.trimToEmpty(customer.getGstRegistrationType());
                gstRegistrationTypeComboBox.setValue(
                        registrationType.isEmpty() ? GstComplianceUtil.REGISTRATION_CONSUMER : registrationType
                );
            }
            if (customerTypeComboBox != null) {
                String cType = customer.getCustomerType();
                customerTypeComboBox.setValue("WHOLESALE".equalsIgnoreCase(cType) ? "Wholesale / Bulk" : "Retail (Standard)");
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
                com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings().getStateCode()
        );
        String resolvedRegistrationType = GstComplianceUtil.resolveRegistrationType(
                gstRegistrationTypeComboBox != null ? gstRegistrationTypeComboBox.getValue() : "",
                normalizedGstin
        );

        Customer customerToSave = currentCustomer != null ? currentCustomer : new Customer();
        customerToSave.setSalutation(salutationComboBox != null ? salutationComboBox.getValue() : null);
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
        customerToSave.setCreditLimit(parseNonNegativeAmount(creditLimitField, "Credit limit"));
        if (creditPeriodDaysField != null) {
            String cpd = trimmedText(creditPeriodDaysField);
            try {
                customerToSave.setCreditPeriodDays(!cpd.isEmpty() ? Math.max(0, Integer.parseInt(cpd)) : 0);
            } catch (NumberFormatException e) {
                customerToSave.setCreditPeriodDays(0);
            }
        }
        if (customerTypeComboBox != null && customerTypeComboBox.getValue() != null) {
            customerToSave.setCustomerType(customerTypeComboBox.getValue().contains("Wholesale") ? "WHOLESALE" : "RETAIL");
        } else {
            customerToSave.setCustomerType("RETAIL");
        }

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
                    String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
                    showAlert("Error", "Could not save " + term.toLowerCase() + " record. Please check the information and try again.");
                }
            }

            @Override
            protected void failed() {
                setFormBusy(false);
                String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
                showAlert("Error", "Could not save " + term.toLowerCase() + " record: " + getException().getMessage());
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
        String term = com.saitech.pos.util.FeatureFlags.getCustomerTerm();
        if (trimmedText(nameField).isEmpty()) {
            errmsg.append(term + " Name is required.\n");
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
        String normalizedGstin = GstComplianceUtil.normalizeGstin(trimmedText(gstNoField));
        String registrationType = gstRegistrationTypeComboBox != null ? gstRegistrationTypeComboBox.getValue() : "";
        boolean isB2B = List.of(GstComplianceUtil.REGISTRATION_REGISTERED, GstComplianceUtil.REGISTRATION_COMPOSITION, GstComplianceUtil.REGISTRATION_SEZ).contains(registrationType);
        
        if (isB2B && normalizedGstin.isEmpty()) {
            errmsg.append("GSTIN is mandatory for B2B customers.\n");
        }
        if (!GstComplianceUtil.isValidOptionalGstin(normalizedGstin)) {
            errmsg.append("GSTIN format or checksum is not valid.\n");
        }
        if (creditLimitField != null && creditLimitBox != null && creditLimitBox.isManaged()) {
            try {
                parseNonNegativeAmount(creditLimitField, "Credit limit");
            } catch (IllegalArgumentException ex) {
                errmsg.append(ex.getMessage()).append('\n');
            }
        }
        
        String inputStateCode = GstComplianceUtil.normalizeStateCode(trimmedText(stateCodeField));
        if (!inputStateCode.isEmpty() && !GstComplianceUtil.isValidOptionalStateCode(inputStateCode)) {
            errmsg.append("State Code should be a 2-digit GST state code.\n");
        } else if (isB2B && inputStateCode.isEmpty() && normalizedGstin.isEmpty()) {
            errmsg.append("State Code is required for B2B customers.\n");
        }
        
        String gstinStatePrefix = GstComplianceUtil.extractStateCodeFromGstin(normalizedGstin);
        if (!normalizedGstin.isEmpty() && !gstinStatePrefix.isEmpty() && !gstinStatePrefix.equals(inputStateCode)) {
            errmsg.append("State Code mismatch! GSTIN prefix '" + gstinStatePrefix + "' does not match selected state '" + inputStateCode + "'.\n");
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
        if (salutationComboBox != null) salutationComboBox.setDisable(busy);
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
        if (creditLimitField != null) creditLimitField.setDisable(busy);
        if (customerFormSaveBtn != null) customerFormSaveBtn.setDisable(busy);
        if (customerFormCancelBtn != null) customerFormCancelBtn.setDisable(busy);
    }

    private java.math.BigDecimal parseNonNegativeAmount(TextField field, String label) {
        if (field == null) {
            return java.math.BigDecimal.ZERO;
        }
        String raw = trimmedText(field);
        if (raw.isEmpty()) {
            return java.math.BigDecimal.ZERO;
        }
        try {
            java.math.BigDecimal amount = new java.math.BigDecimal(raw);
            if (amount.compareTo(java.math.BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException(label + " cannot be negative.");
            }
            return amount;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException(label + " must be a valid amount.");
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
