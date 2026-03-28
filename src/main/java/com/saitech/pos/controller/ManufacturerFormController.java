package com.saitech.pos.controller;

import com.saitech.pos.dao.ManufacturerDAO;
import com.saitech.pos.model.Manufacturer;
import com.saitech.pos.util.AppExecutor;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

public class ManufacturerFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextField contactPersonField;
    @FXML
    private TextField phoneField;
    @FXML
    private TextField emailField;
    @FXML
    private TextArea addressArea;
    @FXML
    private TextField gstNoField;

    private ManufacturerDAO manufacturerDAO = new ManufacturerDAO();
    private Manufacturer manufacturer;
    private boolean saveClicked = false;

    public void setManufacturer(Manufacturer manufacturer) {
        this.manufacturer = manufacturer;
        if (manufacturer != null) {
            nameField.setText(manufacturer.getName());
            contactPersonField.setText(manufacturer.getContactPerson());
            phoneField.setText(manufacturer.getPhone());
            emailField.setText(manufacturer.getEmail());
            addressArea.setText(manufacturer.getAddress());
            gstNoField.setText(manufacturer.getGstNo());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Manufacturer name is required.");
            return;
        }

        if (manufacturer == null) {
            manufacturer = new Manufacturer();
        }

        manufacturer.setName(nameField.getText().trim().toUpperCase());
        manufacturer.setContactPerson(contactPersonField.getText().trim());
        manufacturer.setPhone(phoneField.getText().trim());
        manufacturer.setEmail(emailField.getText().trim());
        manufacturer.setAddress(addressArea.getText().trim());
        manufacturer.setGstNo(gstNoField.getText().trim());

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return manufacturerDAO.save(manufacturer);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save manufacturer.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save manufacturer.");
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
