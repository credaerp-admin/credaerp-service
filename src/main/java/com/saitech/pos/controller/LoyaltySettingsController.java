package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import java.math.BigDecimal;

public class LoyaltySettingsController {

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

    private final CompanySettingsDAO settingsDAO = new CompanySettingsDAO();
    private CompanySettings currentSettings;

    @FXML
    public void initialize() {
        currentSettings = settingsDAO.loadSettings();
        loyaltyEnabledCheckBox.setSelected(currentSettings.isLoyaltyEnabled());
        pointsPer100Field.setText(String.valueOf(Math.max(currentSettings.getLoyaltyPointsPer100(), 1)));
        minRedeemPointsField.setText(String.valueOf(Math.max(currentSettings.getLoyaltyMinimumRedeemPoints(), 1)));
        valuePerPointField.setText(currentSettings.getLoyaltyValuePerPoint() != null
                ? currentSettings.getLoyaltyValuePerPoint().toPlainString()
                : "1.00");

        loyaltyEnabledCheckBox.selectedProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        pointsPer100Field.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        minRedeemPointsField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        valuePerPointField.textProperty().addListener((obs, oldVal, newVal) -> updatePreview());
        updatePreview();
    }

    @FXML
    private void handleSave() {
        try {
            currentSettings.setLoyaltyEnabled(loyaltyEnabledCheckBox.isSelected());
            currentSettings.setLoyaltyPointsPer100(parsePositiveInt(pointsPer100Field.getText(), "Points per Rs.100"));
            currentSettings.setLoyaltyMinimumRedeemPoints(parsePositiveInt(minRedeemPointsField.getText(), "Minimum redeem points"));
            currentSettings.setLoyaltyValuePerPoint(parsePositiveAmount(valuePerPointField.getText(), "Value per point"));

            if (!settingsDAO.saveSettings(currentSettings)) {
                showAlert(Alert.AlertType.ERROR, "Could not save loyalty settings.");
                return;
            }

            showAlert(Alert.AlertType.INFORMATION, "Loyalty settings saved successfully.");
            handleClose();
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
}
