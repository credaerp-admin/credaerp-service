package com.saitech.pos.controller;

import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.LicenseManager;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;

import java.net.URL;
import java.util.ResourceBundle;

public class LicenseActivationController implements Initializable {

    @FXML private TextArea licenseKeyField;
    @FXML private Label statusLabel;
    @FXML private Label brandingLabel;
    @FXML private Label fingerprintLabel;
    @FXML private Label pharmacyNameLabel;
    @FXML private Label expiryLabel;
    @FXML private Label licenseTypeLabel;
    @FXML private VBox licenseInfoBox;
    @FXML private Button activateButton;

    private com.saitech.pos.dao.CompanySettingsDAO settingsDAO = new com.saitech.pos.dao.CompanySettingsDAO();

    private boolean activated = false;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        // Show hardware fingerprint so the customer can send it to you for key generation
        String fingerprint = LicenseManager.getHardwareFingerprint();
        fingerprintLabel.setText("Machine ID: " + fingerprint);

        // Branding
        com.saitech.pos.model.CompanySettings cs = settingsDAO.getSettings();
        if (cs != null && cs.getPharmacyName() != null) {
            brandingLabel.setText(cs.getPharmacyName());
        }

        // Check if there's an existing license
        LicenseInfo existing = LicenseManager.getLicenseInfo();
        if (existing != null) {
            showLicenseStatus(existing);
        } else {
            licenseInfoBox.setVisible(false);
            licenseInfoBox.setManaged(false);
        }
    }

    @FXML
    private void handleActivate() {
        String key = licenseKeyField.getText().trim();
        if (key.isEmpty()) {
            statusLabel.setText("Please enter a license key.");
            statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
            return;
        }

        // Remove any whitespace/newlines from pasted keys
        key = key.replaceAll("\\s+", "");

        LicenseInfo result = LicenseManager.activateLicense(key);
        if (result != null) {
            activated = true;
            statusLabel.setText("✅ License activated successfully!");
            statusLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
            showLicenseStatus(result);
            activateButton.setText("✅ Activated — Continue");
        } else {
            statusLabel.setText("❌ Invalid license key. Please check and try again.");
            statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
        }
    }

    @FXML
    private void handleContinue() {
        if (activated || LicenseManager.isLicenseValid()) {
            // Close this window — App.java will proceed to login
            licenseKeyField.getScene().getWindow().hide();
        } else {
            statusLabel.setText("Please activate a valid license to continue.");
            statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
        }
    }

    private void showLicenseStatus(LicenseInfo license) {
        licenseInfoBox.setVisible(true);
        licenseInfoBox.setManaged(true);
        pharmacyNameLabel.setText(license.getPharmacyName());
        expiryLabel.setText("Expires: " + license.getExpiryDate().toString() +
                " (" + license.getDaysRemaining() + " days remaining)");
        licenseTypeLabel.setText("Plan: " + license.getLicenseType() +
                " | Max Users: " + license.getMaxUsers());

        if (license.getDaysRemaining() <= 0) {
            expiryLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
        } else if (license.isExpiringSoon()) {
            expiryLabel.setStyle("-fx-text-fill: #e67e22; -fx-font-weight: bold;");
        } else {
            expiryLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
        }
    }

    public boolean isActivated() {
        return activated;
    }
}
