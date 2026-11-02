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
    @FXML private Label productIconLabel;
    @FXML private Label footerBrandLabel;
    @FXML private Label fingerprintLabel;
    @FXML private Label pharmacyNameLabel;
    @FXML private Label expiryLabel;
    @FXML private Label licenseTypeLabel;
    @FXML private Label pendingRenewalLabel;
    @FXML private VBox licenseInfoBox;
    @FXML private Button activateButton;
    @FXML private Button continueButton;


    private final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    static record LicenseScreenState(
        String fingerprint,
        String branding,
        LicenseInfo existingLicense,
        LicenseInfo pendingLicense
    ) {}

    private boolean activated = false;
    private LicenseInfo currentLicense;

    @Override
    public void initialize(java.net.URL location, java.util.ResourceBundle resources) {
        String productName = com.saitech.pos.util.FeatureFlags.getBrandName();
        if (brandingLabel != null) brandingLabel.setText(productName);
        if (productIconLabel != null) productIconLabel.setText(com.saitech.pos.util.FeatureFlags.getProductProfile().getIcon());
        if (footerBrandLabel != null) footerBrandLabel.setText("© 2026 " + productName + " — All Rights Reserved");
        statusLabel.setText("Loading license details...");
        statusLabel.setStyle("-fx-text-fill: #dfe6e9; -fx-font-weight: bold;");
        setBusy(true);

        javafx.concurrent.Task<LicenseScreenState> loadTask = new javafx.concurrent.Task<LicenseScreenState>() {
            @Override
            protected LicenseScreenState call() {
                String fingerprint = LicenseManager.getHardwareFingerprint();
                com.saitech.pos.model.CompanySettings cs = settingsDAO.getSettings();
                String branding = cs != null && cs.getPharmacyName() != null ? cs.getPharmacyName() : com.saitech.pos.util.FeatureFlags.getBrandName();
                return new LicenseScreenState(fingerprint, branding,
                        LicenseManager.getLicenseInfo(), LicenseManager.getPendingLicense());
            }

            @Override
            protected void succeeded() {
                LicenseScreenState screenState = getValue();
                fingerprintLabel.setText("Machine ID: " + screenState.fingerprint());
                brandingLabel.setText(screenState.branding());
                if (screenState.existingLicense() != null) {
                    currentLicense = screenState.existingLicense();
                    showLicenseStatus(screenState.existingLicense());
                    showPendingStatus(screenState.pendingLicense());
                    statusLabel.setText("Existing license detected.");
                    statusLabel.setStyle("-fx-text-fill: #dfe6e9; -fx-font-weight: bold;");
                } else {
                    currentLicense = null;
                    licenseInfoBox.setVisible(false);
                    licenseInfoBox.setManaged(false);
                    showPendingStatus(null);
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
                    LicenseInfo pending = LicenseManager.getPendingLicense();
                    statusLabel.setText(pending != null
                            ? "Renewal saved. The current license remains active until it expires."
                            : "License activated successfully.");
                    statusLabel.setStyle("-fx-text-fill: #27ae60; -fx-font-weight: bold;");
                    showLicenseStatus(result);
                    showPendingStatus(pending);
                    activateButton.setText(pending != null ? "Renewal Saved" : "Activated");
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

    private void showPendingStatus(LicenseInfo pending) {
        if (pendingRenewalLabel == null) {
            return;
        }
        if (pending == null) {
            pendingRenewalLabel.setText("");
            pendingRenewalLabel.setVisible(false);
            pendingRenewalLabel.setManaged(false);
            return;
        }
        pendingRenewalLabel.setText("Renewal scheduled: starts " + pending.getActivationDate()
                + " · expires " + pending.getExpiryDate()
                + " · " + pending.getPlanDisplayName());
        pendingRenewalLabel.setVisible(true);
        pendingRenewalLabel.setManaged(true);
    }

    public boolean isActivated() {
        return activated;
    }

    private void setBusy(boolean busy) {
        if (licenseKeyField != null) licenseKeyField.setDisable(busy);
        if (activateButton != null) activateButton.setDisable(busy);
        if (continueButton != null) continueButton.setDisable(busy);
    }


}
