package com.saitech.pos.controller;

import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.model.Brand;
import com.saitech.pos.util.AppExecutor;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import javafx.concurrent.Task;

public class BrandFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextArea descriptionArea;

    private BrandDAO brandDAO = new BrandDAO();
    private Brand brand;
    private boolean saveClicked = false;

    public void setBrand(Brand brand) {
        this.brand = brand;
        if (brand != null) {
            nameField.setText(brand.getName());
            descriptionArea.setText(brand.getDescription());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Brand name is required.");
            return;
        }

        if (brand == null) {
            brand = new Brand();
        }

        // Remove .toUpperCase() - keep as user entered
        brand.setName(nameField.getText().trim());
        brand.setDescription(descriptionArea.getText().trim());

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return brandDAO.save(brand);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save brand.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save brand.");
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
