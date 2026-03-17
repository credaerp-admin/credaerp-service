package com.saitech.pos.controller;

import com.saitech.pos.dao.BrandDAO;
import com.saitech.pos.model.Brand;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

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

        if (brandDAO.save(brand)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save brand.");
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