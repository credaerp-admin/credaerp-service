package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.FileSecurityUtil;
import com.saitech.pos.util.LicenseManager;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileOutputStream;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ResourceBundle;

public class LicenseActivationController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(LicenseActivationController.class);

    @FXML private TextArea licenseKeyField;
    @FXML private Label statusLabel;
    @FXML private Label brandingLabel;
    @FXML private Label fingerprintLabel;
    @FXML private Label pharmacyNameLabel;
    @FXML private Label expiryLabel;
    @FXML private Label licenseTypeLabel;
    @FXML private VBox licenseInfoBox;
    @FXML private Button activateButton;
    @FXML private Button continueButton;
    @FXML private Button copyInstalledKeyButton;
    @FXML private Button exportInstalledKeyButton;

    private final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private static class LicenseScreenState {
        final String fingerprint;
        final String branding;
        final LicenseInfo existingLicense;
        LicenseScreenState(String fingerprint, String branding, LicenseInfo existingLicense) {
            this.fingerprint = fingerprint;
            this.branding = branding;
            this.existingLicense = existingLicense;
        }
    }

    private boolean activated = false;
    private LicenseInfo currentLicense;

    @Override
    public void initialize(java.net.URL location, java.util.ResourceBundle resources) {
        statusLabel.setText("Loading license details...");
        statusLabel.setStyle("-fx-text-fill: #dfe6e9; -fx-font-weight: bold;");
        setBusy(true);

        javafx.concurrent.Task<LicenseScreenState> loadTask = new javafx.concurrent.Task<LicenseScreenState>() {
            @Override
            protected LicenseScreenState call() {
                String fingerprint = LicenseManager.getHardwareFingerprint();
                com.saitech.pos.model.CompanySettings cs = settingsDAO.getSettings();
                String branding = cs != null && cs.getPharmacyName() != null ? cs.getPharmacyName() : com.saitech.pos.util.FeatureFlags.getBrandName();
                return new LicenseScreenState(fingerprint, branding, LicenseManager.getLicenseInfo());
            }

            @Override
            protected void succeeded() {
                LicenseScreenState screenState = getValue();
                fingerprintLabel.setText("Machine ID: " + screenState.fingerprint);
                brandingLabel.setText(screenState.branding);
                if (screenState.existingLicense != null) {
                    currentLicense = screenState.existingLicense;
                    showLicenseStatus(screenState.existingLicense);
                    statusLabel.setText("Existing license detected.");
                    statusLabel.setStyle("-fx-text-fill: #dfe6e9; -fx-font-weight: bold;");
                } else {
                    currentLicense = null;
                    licenseInfoBox.setVisible(false);
                    licenseInfoBox.setManaged(false);
                    statusLabel.setText("");
                }
                setBusy(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to initialize license activation screen", getException());
                fingerprintLabel.setText("Machine ID: Unavailable");
                statusLabel.setText("Could not load license details. You can still paste a key and retry.");
                statusLabel.setStyle("-fx-text-fill: #e67e22; -fx-font-weight: bold;");
                licenseInfoBox.setVisible(false);
                licenseInfoBox.setManaged(false);
                setBusy(false);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    @FXML
    private void handleActivate() {
        String key = licenseKeyField.getText() != null ? licenseKeyField.getText().trim() : "";
        if (key.isEmpty()) {
            statusLabel.setText("Please enter a license key.");
            statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
            return;
        }

        key = key.replaceAll("\\s+", "");
        final String normalizedKey = key;
        statusLabel.setText("Validating license key...");
        statusLabel.setStyle("-fx-text-fill: #dfe6e9; -fx-font-weight: bold;");
        setBusy(true);

        javafx.concurrent.Task<LicenseInfo> activateTask = new javafx.concurrent.Task<>() {
            @Override
            protected LicenseInfo call() {
                return LicenseManager.activateLicense(normalizedKey);
            }

            @Override
            protected void succeeded() {
                setBusy(false);
                LicenseInfo result = getValue();
                if (result != null) {
                    activated = true;
                    currentLicense = result;
                    statusLabel.setText("License activated successfully.");
                    statusLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
                    showLicenseStatus(result);
                    activateButton.setText("Activated");
                } else {
                    statusLabel.setText("Invalid license key. Please check and try again.");
                    statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
                }
            }

            @Override
            protected void failed() {
                logger.error("License activation failed", getException());
                setBusy(false);
                statusLabel.setText("License activation failed. Please retry.");
                statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
            }
        };
        AppExecutor.runTask(activateTask);
    }

    @FXML
    private void handleContinue() {
        if (activated) {
            licenseKeyField.getScene().getWindow().hide();
            return;
        }

        statusLabel.setText("Validating current license...");
        statusLabel.setStyle("-fx-text-fill: #dfe6e9; -fx-font-weight: bold;");
        setBusy(true);

        javafx.concurrent.Task<Boolean> validateTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                return LicenseManager.isLicenseValid();
            }

            @Override
            protected void succeeded() {
                setBusy(false);
                if (Boolean.TRUE.equals(getValue())) {
                    licenseKeyField.getScene().getWindow().hide();
                } else {
                    statusLabel.setText("Please activate a valid license to continue.");
                    statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
                }
            }

            @Override
            protected void failed() {
                logger.error("License validation failed during continue", getException());
                setBusy(false);
                statusLabel.setText("Could not validate the current license. Please retry.");
                statusLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
            }
        };
        AppExecutor.runTask(validateTask);
    }

    @FXML
    private void handleCopyInstalledKey() {
        if (currentLicense == null || currentLicense.getLicenseKey() == null || currentLicense.getLicenseKey().isBlank()) {
            AlertUtil.showError("No License", "No installed license key is available to copy.");
            return;
        }

        ClipboardContent content = new ClipboardContent();
        content.putString(currentLicense.getLicenseKey());
        Clipboard.getSystemClipboard().setContent(content);
        statusLabel.setText("Installed license key copied to clipboard.");
        statusLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
    }

    @FXML
    private void handleExportInstalledKey() {
        if (currentLicense == null || currentLicense.getLicenseKey() == null || currentLicense.getLicenseKey().isBlank()) {
            AlertUtil.showError("No License", "No installed license key is available to export.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Installed License");
        fileChooser.setInitialFileName(buildLicenseExportFileName(currentLicense));
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("Text Files", "*.txt"));
        File file = fileChooser.showSaveDialog(licenseKeyField.getScene().getWindow());
        if (file == null) {
            return;
        }

        try (FileOutputStream fos = new FileOutputStream(file)) {
            fos.write(buildLicenseExportContent(currentLicense).getBytes(StandardCharsets.UTF_8));
            FileSecurityUtil.ensureOwnerOnlyFile(file);
            statusLabel.setText("Installed license exported to " + file.getName() + ".");
            statusLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
            AlertUtil.showInfo("License Exported", "Installed license exported to:\n" + file.getAbsolutePath());
        } catch (Exception e) {
            logger.error("Failed to export installed license", e);
            AlertUtil.showError("Export Failed", "Could not export installed license: " + e.getMessage());
        }
    }

    private void showLicenseStatus(LicenseInfo license) {
        licenseInfoBox.setVisible(true);
        licenseInfoBox.setManaged(true);
        pharmacyNameLabel.setText(license.getPharmacyName());
        if (license.isExpired()) {
            expiryLabel.setText("EXPIRED on " + license.getExpiryDate().toString());
            expiryLabel.setStyle("-fx-text-fill: #e74c3c; -fx-font-weight: bold;");
        } else if (license.isExpiresToday()) {
            expiryLabel.setText("EXPIRES TODAY (" + license.getExpiryDate().toString() + ")");
            expiryLabel.setStyle("-fx-text-fill: #e67e22; -fx-font-weight: bold;");
        } else if (license.isExpiringSoon()) {
            expiryLabel.setText("Expires: " + license.getExpiryDate().toString() +
                    " (" + license.getDaysRemaining() + " days remaining)");
            expiryLabel.setStyle("-fx-text-fill: #e67e22; -fx-font-weight: bold;");
        } else {
            expiryLabel.setText("Expires: " + license.getExpiryDate().toString() +
                    " (" + license.getDaysRemaining() + " days remaining)");
            expiryLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
        }
        licenseTypeLabel.setText("Plan: " + license.getPlanDisplayName() +
                " | Max Users: " + license.getMaxUsers());
    }

    public boolean isActivated() {
        return activated;
    }

    private void setBusy(boolean busy) {
        if (licenseKeyField != null) licenseKeyField.setDisable(busy);
        if (activateButton != null) activateButton.setDisable(busy);
        if (continueButton != null) continueButton.setDisable(busy);
        if (copyInstalledKeyButton != null) copyInstalledKeyButton.setDisable(busy || currentLicense == null);
        if (exportInstalledKeyButton != null) exportInstalledKeyButton.setDisable(busy || currentLicense == null);
    }

    private String buildLicenseExportContent(LicenseInfo license) {
        return Constants.APP_NAME + " Installed License Backup\n"
                + "Pharmacy: " + license.getPharmacyName() + "\n"
                + "Plan: " + license.getPlanDisplayName() + "\n"
                + "Expiry: " + license.getExpiryDate() + "\n"
                + "Machine ID: " + license.getHardwareFingerprint() + "\n"
                + "License Key:\n"
                + license.getLicenseKey() + "\n";
    }

    private String buildLicenseExportFileName(LicenseInfo license) {
        String pharmacy = license.getPharmacyName() != null ? license.getPharmacyName() : "license";
        String normalized = pharmacy.replaceAll("[^A-Za-z0-9_-]+", "_");
        return normalized + "_license_backup.txt";
    }
}
