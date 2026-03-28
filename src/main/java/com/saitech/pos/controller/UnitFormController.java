package com.saitech.pos.controller;

import com.saitech.pos.dao.UnitDAO;
import com.saitech.pos.model.Unit;
import com.saitech.pos.util.AppExecutor;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.CheckBox;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

public class UnitFormController {

    @FXML
    private TextField unitCodeField;
    @FXML
    private TextField nameField;
    @FXML
    private TextField symbolField;
    @FXML
    private TextArea descriptionArea;
    @FXML
    private CheckBox isLooseUnitCheck;
    @FXML
    private CheckBox isPackingUnitCheck;

    private UnitDAO unitDAO = new UnitDAO();
    private Unit unit;
    private boolean saveClicked = false;

    public void setUnit(Unit unit) {
        this.unit = unit;
        if (unit != null) {
            unitCodeField.setText(unit.getUnitCode());
            nameField.setText(unit.getName());
            symbolField.setText(unit.getSymbol());
            descriptionArea.setText(unit.getDescription());
            isLooseUnitCheck.setSelected(unit.isLooseUnit());
            isPackingUnitCheck.setSelected(unit.isPackingUnit());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (unitCodeField.getText().trim().isEmpty() || nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Unit code and name are required.");
            return;
        }

        if (unit == null) {
            unit = new Unit();
        }

        // Remove .toUpperCase() - keep as user entered
        unit.setUnitCode(unitCodeField.getText().trim());
        unit.setName(nameField.getText().trim());
        unit.setSymbol(symbolField.getText().trim());
        unit.setDescription(descriptionArea.getText().trim());
        unit.setLooseUnit(isLooseUnitCheck.isSelected());
        unit.setPackingUnit(isPackingUnitCheck.isSelected());

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return unitDAO.save(unit);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save unit.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save unit.");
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
