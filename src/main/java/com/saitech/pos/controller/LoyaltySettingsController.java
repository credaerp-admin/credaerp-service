package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.AppExecutor;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;

public class LoyaltySettingsController {
    private static final Logger logger = LoggerFactory.getLogger(LoyaltySettingsController.class);

    @FXML
    private CheckBox loyaltyEnabledCheckBox;
    @FXML
    private TextField pointsPer100Field;
    @FXML
    private TextField minRedeemPointsField;
    @FXML
    private TextField valuePerPointField;
    @FXML
    private Label previewLabel;
    @FXML
    private Button saveBtn;
    @FXML
    private Button cancelBtn;

    private final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private CompanySettings currentSettings;

    @FXML
    public void initialize() {
        loyaltyEnabledCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        pointsPer100Field.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        minRedeemPointsField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        valuePerPointField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        setFormBusy(true);
        loadSettings();
    }

    @FXML
    private void handleSave() {
        try {
            CompanySettings snapshot = buildSettingsSnapshot();
            setFormBusy(true);

            javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
                @Override
                protected Boolean call() {
                    return settingsDAO.saveSettings(snapshot);
                }

                @Override
                protected void succeeded() {
                    setFormBusy(false);
                    if (!Boolean.TRUE.equals(getValue())) {
                        showAlert(Alert.AlertType.ERROR, "Could not save loyalty settings.");
                        return;
                    }
                    currentSettings = snapshot;
                    CompanySettingsDAO.invalidateCache();
                    showAlert(Alert.AlertType.INFORMATION, "Loyalty settings saved successfully.");
                    handleClose();
                }

                @Override
                protected void failed() {
                    logger.error("Failed to save loyalty settings", getException());
                    setFormBusy(false);
                    showAlert(Alert.AlertType.ERROR, "Could not save loyalty settings: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(saveTask);
        } catch (IllegalArgumentException ex) {
            showAlert(Alert.AlertType.ERROR, ex.getMessage());
        }
    }

    @FXML
    private void handleClose() {
        ((Stage) previewLabel.getScene().getWindow()).close();
    }

    private int parsePositiveInt(String value, String fieldName) {
        try {
            int parsed = Integer.parseInt(value.trim());
            if (parsed < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Enter a valid whole number for " + fieldName + ".");
        }
    }

    private BigDecimal parsePositiveAmount(String value, String fieldName) {
        try {
            BigDecimal parsed = new BigDecimal(value.trim());
            if (parsed.compareTo(BigDecimal.ZERO) < 0) {
                throw new IllegalArgumentException(fieldName + " cannot be negative.");
            }
            return parsed;
        } catch (NumberFormatException ex) {
            throw new IllegalArgumentException("Enter a valid amount for " + fieldName + ".");
        }
    }

    private void updatePreview() {
        if (!loyaltyEnabledCheckBox.isSelected()) {
            previewLabel.setText("Loyalty is disabled. Sales will not accrue customer points.");
            return;
        }

        try {
            int pointsPer100 = parsePositiveInt(pointsPer100Field.getText(), "Points per Rs.100");
            int minRedeemPoints = parsePositiveInt(minRedeemPointsField.getText(), "Minimum redeem points");
            BigDecimal valuePerPoint = parsePositiveAmount(valuePerPointField.getText(), "Value per point");
            BigDecimal redeemValue = valuePerPoint.multiply(BigDecimal.valueOf(minRedeemPoints));

            previewLabel.setText(String.format(
                    "Preview: a Rs. 1,000 sale earns %d points. %d points can later be valued at Rs. %,.2f.",
                    pointsPer100 * 10, minRedeemPoints, redeemValue));
        } catch (IllegalArgumentException ex) {
            previewLabel.setText(ex.getMessage());
        }
    }

    private void showAlert(Alert.AlertType type, String message) {
        Alert alert = new Alert(type);
        alert.setTitle("Loyalty Settings");
        alert.setHeaderText(null);
        alert.setContentText(message);
        alert.showAndWait();
    }

    private void loadSettings() {
        javafx.concurrent.Task<CompanySettings> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() {
                return settingsDAO.loadSettings();
            }

            @Override
            protected void succeeded() {
                currentSettings = getValue() != null ? getValue() : new CompanySettings();
                populateForm(currentSettings);
                setFormBusy(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to load loyalty settings", getException());
                currentSettings = new CompanySettings();
                populateForm(currentSettings);
                setFormBusy(false);
            }
        };
        AppExecutor.runTask(loadTask);
    }

    private void populateForm(CompanySettings settings) {
        loyaltyEnabledCheckBox.setSelected(settings.isLoyaltyEnabled());
        pointsPer100Field.setText(String.valueOf(Math.max(settings.getLoyaltyPointsPer100(), 1)));
        minRedeemPointsField.setText(String.valueOf(Math.max(settings.getLoyaltyMinimumRedeemPoints(), 1)));
        valuePerPointField.setText(settings.getLoyaltyValuePerPoint() != null
                ? settings.getLoyaltyValuePerPoint().toPlainString()
                : "1.00");
        updatePreview();
    }

    private CompanySettings buildSettingsSnapshot() {
        CompanySettings snapshot = currentSettings != null ? currentSettings.copy() : new CompanySettings();
        snapshot.setLoyaltyEnabled(loyaltyEnabledCheckBox.isSelected());
        snapshot.setLoyaltyPointsPer100(parsePositiveInt(pointsPer100Field.getText(), "Points per Rs.100"));
        snapshot.setLoyaltyMinimumRedeemPoints(parsePositiveInt(minRedeemPointsField.getText(), "Minimum redeem points"));
        snapshot.setLoyaltyValuePerPoint(parsePositiveAmount(valuePerPointField.getText(), "Value per point"));
        return snapshot;
    }

    private void setFormBusy(boolean busy) {
        if (loyaltyEnabledCheckBox != null) loyaltyEnabledCheckBox.setDisable(busy);
        if (pointsPer100Field != null) pointsPer100Field.setDisable(busy);
        if (minRedeemPointsField != null) minRedeemPointsField.setDisable(busy);
        if (valuePerPointField != null) valuePerPointField.setDisable(busy);
        if (saveBtn != null) saveBtn.setDisable(busy);
        if (cancelBtn != null) cancelBtn.setDisable(busy);
    }
}
