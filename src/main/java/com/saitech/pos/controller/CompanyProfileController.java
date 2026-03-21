package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.Stage;

import java.net.URL;
import java.util.ResourceBundle;

public class CompanyProfileController implements Initializable {

    @FXML
    private TextField pharmacyNameField;
    @FXML
    private TextField addressLine1Field;
    @FXML
    private TextField addressLine2Field;
    @FXML
    private TextField cityField;
    @FXML
    private TextField stateField;
    @FXML
    private TextField pincodeField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField mobileField;
    @FXML
    private TextField emailField;
    @FXML
    private TextField websiteField;
    @FXML
    private TextField gstNoField;
    @FXML
    private TextField drugLicenseNoField;
    @FXML
    private TextField fssaiNoField;
    @FXML
    private TextField cinNoField;
    @FXML
    private TextField panNoField;
    @FXML
    private TextArea footerMessageField;
    @FXML
    private CheckBox showGstOnBillCheck;
    @FXML
    private CheckBox showLicenseOnBillCheck;

    // Integrated Payment Settings
    @FXML
    private CheckBox pedEnabledCheck;
    @FXML
    private ComboBox<String> pedProviderCombo;
    @FXML
    private RadioButton cloudModeRadio;
    @FXML
    private RadioButton localModeRadio;
    @FXML
    private ToggleGroup connectionModeGroup;
    @FXML
    private TextField phonepeTerminalIdField;
    @FXML
    private TextField pedIpField;
    @FXML
    private TextField pedConfigField;

    // PhonePe Cloud API Settings
    @FXML
    private TextField phonepeMerchantIdField;
    @FXML
    private PasswordField phonepeSaltKeyField;
    @FXML
    private Spinner<Integer> phonepeSaltIndexSpinner;

    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private CompanySettings settings;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (pedProviderCombo != null) {
            pedProviderCombo.getItems().addAll("Manual", "PhonePe", "MSwipe", "PineLabs");
        }
        if (phonepeSaltIndexSpinner != null) {
            phonepeSaltIndexSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 10, 1));
        }
        loadSettings();
    }

    private void loadSettings() {
        settings = settingsDAO.getSettings();
        if (settings != null) {
            setTextSafely(pharmacyNameField, settings.getPharmacyName());
            setTextSafely(addressLine1Field, settings.getAddress());
            setTextSafely(addressLine2Field, settings.getAddressLine2());
            setTextSafely(cityField, settings.getCity());
            setTextSafely(stateField, settings.getState());
            setTextSafely(pincodeField, settings.getPincode());
            setTextSafely(phoneField, settings.getPhone());
            setTextSafely(mobileField, settings.getMobile());
            setTextSafely(emailField, settings.getEmail());
            setTextSafely(websiteField, settings.getWebsite());
            setTextSafely(gstNoField, settings.getGstNo());
            setTextSafely(drugLicenseNoField, settings.getDrugLicenseNo());
            setTextSafely(fssaiNoField, settings.getFssaiNo());
            setTextSafely(cinNoField, settings.getCinNo());
            setTextSafely(panNoField, settings.getPanNo());
            setTextSafely(footerMessageField, settings.getFooterMessage());
            if (showGstOnBillCheck != null) {
                showGstOnBillCheck.setSelected(settings.isPrintGst());
            }
            if (showLicenseOnBillCheck != null) {
                showLicenseOnBillCheck.setSelected(settings.isPrintLicense());
            }

            // Integrated Payments
            if (pedEnabledCheck != null) pedEnabledCheck.setSelected(settings.isPedEnabled());
            if (pedProviderCombo != null) pedProviderCombo.setValue(settings.getPedProvider());
            
            if (cloudModeRadio != null && localModeRadio != null) {
                if ("LOCAL".equalsIgnoreCase(settings.getPedConnectionMode())) {
                    localModeRadio.setSelected(true);
                } else {
                    cloudModeRadio.setSelected(true);
                }
            }

            setTextSafely(phonepeTerminalIdField, settings.getPhonepeTerminalId());
            setTextSafely(pedIpField, settings.getPedIpAddress());
            setTextSafely(pedConfigField, settings.getPedConfig());

            // PhonePe Cloud API
            setTextSafely(phonepeMerchantIdField, settings.getPhonepeMerchantId());
            setTextSafely(phonepeSaltKeyField, settings.getPhonepeSaltKey());
            if (phonepeSaltIndexSpinner != null) {
                phonepeSaltIndexSpinner.getValueFactory().setValue(settings.getPhonepeSaltIndex());
            }
        }
    }

    private void setTextSafely(TextField field, String value) {
        if (field != null) {
            field.setText(value != null ? value : "");
        }
    }

    private void setTextSafely(TextArea area, String value) {
        if (area != null) {
            area.setText(value != null ? value : "");
        }
    }

    private String getTextSafely(TextField field) {
        return field != null && field.getText() != null ? field.getText().trim() : "";
    }

    private String getTextSafely(TextArea area) {
        return area != null && area.getText() != null ? area.getText().trim() : "";
    }

    @FXML
    private void handleSave() {
        // Validate required fields
        if (getTextSafely(pharmacyNameField).isEmpty()) {
            showAlert("Validation Error", "Pharmacy name is required.");
            return;
        }

        if (settings == null) {
            settings = new CompanySettings();
        }

        // Save all fields with null safety
        settings.setPharmacyName(getTextSafely(pharmacyNameField));
        settings.setAddress(getTextSafely(addressLine1Field));
        settings.setAddressLine2(getTextSafely(addressLine2Field));
        settings.setCity(getTextSafely(cityField));
        settings.setState(getTextSafely(stateField));
        settings.setPincode(getTextSafely(pincodeField));
        settings.setPhone(getTextSafely(phoneField));
        settings.setMobile(getTextSafely(mobileField));
        settings.setEmail(getTextSafely(emailField));
        settings.setWebsite(getTextSafely(websiteField));
        settings.setGstNo(getTextSafely(gstNoField));
        settings.setDrugLicenseNo(getTextSafely(drugLicenseNoField));
        settings.setFssaiNo(getTextSafely(fssaiNoField));
        settings.setCinNo(getTextSafely(cinNoField));
        settings.setPanNo(getTextSafely(panNoField));
        settings.setFooterMessage(getTextSafely(footerMessageField));
        
        // Also sync old primary fields for compatibility
        settings.setGstin(settings.getGstNo());
        settings.setDlNo1(settings.getDrugLicenseNo());
        settings.setFssai(settings.getFssaiNo());
        settings.setReceiptFooter(settings.getFooterMessage());

        settings.setGstRegistered(!getTextSafely(gstNoField).isEmpty());
        settings.setPrintGst(showGstOnBillCheck != null && showGstOnBillCheck.isSelected());
        settings.setShowGstOnBill(showGstOnBillCheck != null && showGstOnBillCheck.isSelected());
        settings.setPrintLicense(showLicenseOnBillCheck != null && showLicenseOnBillCheck.isSelected());
        settings.setShowLicenseOnBill(showLicenseOnBillCheck != null && showLicenseOnBillCheck.isSelected());

        // Integrated Payments
        settings.setPedEnabled(pedEnabledCheck != null && pedEnabledCheck.isSelected());
        settings.setPedProvider(pedProviderCombo != null ? pedProviderCombo.getValue() : "Manual");
        
        if (cloudModeRadio != null && cloudModeRadio.isSelected()) {
            settings.setPedConnectionMode("CLOUD");
        } else if (localModeRadio != null && localModeRadio.isSelected()) {
            settings.setPedConnectionMode("LOCAL");
        }

        settings.setPhonepeTerminalId(getTextSafely(phonepeTerminalIdField));
        settings.setPedIpAddress(getTextSafely(pedIpField));
        settings.setPedConfig(getTextSafely(pedConfigField));

        // PhonePe Cloud API
        settings.setPhonepeMerchantId(getTextSafely(phonepeMerchantIdField));
        settings.setPhonepeSaltKey(getTextSafely(phonepeSaltKeyField));
        if (phonepeSaltIndexSpinner != null) {
            settings.setPhonepeSaltIndex(phonepeSaltIndexSpinner.getValue());
        }

        if (settingsDAO.saveSettings(settings)) {
            CompanySettingsDAO.invalidateCache();
            showAlert("Success", "Company profile saved successfully.");
        } else {
            showAlert("Error", "Failed to save company profile.");
        }
    }

    @FXML
    private void handleCancel() {
        loadSettings();
    }

    @FXML
    private void handleClose() {
        Stage stage = (Stage) pharmacyNameField.getScene().getWindow();
        if (stage != null) {
            stage.close();
        }
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
