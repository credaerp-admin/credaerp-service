package com.saitech.pos.controller;

import com.saitech.pos.dao.TaxDAO;
import com.saitech.pos.model.Tax;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.scene.control.CheckBox;
import javafx.stage.Stage;

import java.math.BigDecimal;

public class TaxFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextField percentageField;
    @FXML
    private TextArea descriptionArea;
    @FXML
    private CheckBox defaultCheckBox;

    private TaxDAO taxDAO = new TaxDAO();
    private Tax tax;
    private boolean saveClicked = false;

    public void setTax(Tax tax) {
        this.tax = tax;
        if (tax != null) {
            nameField.setText(tax.getName());
            percentageField.setText(tax.getPercentage().toString());
            descriptionArea.setText(tax.getDescription());
            defaultCheckBox.setSelected(tax.isDefault());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Tax name is required.");
            return;
        }

        if (percentageField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Tax percentage is required.");
            return;
        }

        BigDecimal percentage;
        try {
            percentage = new BigDecimal(percentageField.getText().trim());
        } catch (NumberFormatException e) {
            showAlert("Validation Error", "Tax percentage must be a valid number.");
            return;
        }

        if (tax == null) {
            tax = new Tax();
        }

        tax.setName(nameField.getText().trim().toUpperCase());
        tax.setPercentage(percentage);
        tax.setDescription(descriptionArea.getText().trim());
        tax.setDefault(defaultCheckBox.isSelected());

        if (taxDAO.save(tax)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save tax.");
        }
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}