package com.saitech.pos.controller;

import com.saitech.pos.dao.TaxDAO;
import com.saitech.pos.model.Tax;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.GstComplianceUtil;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.ComboBox;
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
    private ComboBox<String> taxTypeComboBox;
    @FXML
    private TextArea descriptionArea;
    @FXML
    private CheckBox defaultCheckBox;

    private TaxDAO taxDAO = new TaxDAO();
    private Tax tax;
    private boolean saveClicked = false;

    @FXML
    public void initialize() {
        if (taxTypeComboBox != null) {
            taxTypeComboBox.getItems().setAll(
                    GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE,
                    GstComplianceUtil.SUPPLY_CATEGORY_NIL_RATED,
                    GstComplianceUtil.SUPPLY_CATEGORY_EXEMPT,
                    GstComplianceUtil.SUPPLY_CATEGORY_NON_GST
            );
            taxTypeComboBox.setValue(GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
        }
    }

    public void setTax(Tax tax) {
        this.tax = tax;
        if (tax != null) {
            nameField.setText(tax.getName());
            percentageField.setText(tax.getPercentage().toString());
            if (taxTypeComboBox != null) {
                taxTypeComboBox.setValue(GstComplianceUtil.resolveSupplyCategory(tax.getTaxType()));
            }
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
        tax.setTaxType(taxTypeComboBox != null ? taxTypeComboBox.getValue() : GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE);
        tax.setDescription(descriptionArea.getText().trim());
        tax.setDefault(defaultCheckBox.isSelected());

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return taxDAO.save(tax);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save tax.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save tax.");
        });
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private void setBusy(boolean busy) {
        if (nameField.getScene() != null && nameField.getScene().getRoot() != null) {
            nameField.getScene().getRoot().setDisable(busy);
        }
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.ERROR);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
