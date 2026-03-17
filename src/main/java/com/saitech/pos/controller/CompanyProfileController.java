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

    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private CompanySettings settings;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadSettings();
    }

    private void loadSettings() {
        settings = settingsDAO.getSettings();
        if (settings != null) {
            setTextSafely(pharmacyNameField, settings.getPharmacyName());
            setTextSafely(addressLine1Field, settings.getAddress());
            setTextSafely(cityField, settings.getCity());
            setTextSafely(stateField, settings.getState());
            setTextSafely(pincodeField, settings.getPincode());
            setTextSafely(phoneField, settings.getPhone());
            setTextSafely(emailField, settings.getEmail());
            setTextSafely(websiteField, settings.getWebsite());
            setTextSafely(gstNoField, settings.getGstin());
            setTextSafely(drugLicenseNoField, settings.getDlNo1());
            setTextSafely(fssaiNoField, settings.getFssai());
            setTextSafely(panNoField, settings.getPanNo());
            setTextSafely(footerMessageField, settings.getReceiptFooter());
            showGstOnBillCheck.setSelected(settings.isGstRegistered());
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
        settings.setCity(getTextSafely(cityField));
        settings.setState(getTextSafely(stateField));
        settings.setPincode(getTextSafely(pincodeField));
        settings.setPhone(getTextSafely(phoneField));
        settings.setEmail(getTextSafely(emailField));
        settings.setWebsite(getTextSafely(websiteField));
        settings.setGstin(getTextSafely(gstNoField));
        settings.setDlNo1(getTextSafely(drugLicenseNoField));
        settings.setFssai(getTextSafely(fssaiNoField));
        settings.setPanNo(getTextSafely(panNoField));
        settings.setReceiptFooter(getTextSafely(footerMessageField));
        settings.setGstRegistered(showGstOnBillCheck != null && showGstOnBillCheck.isSelected());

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