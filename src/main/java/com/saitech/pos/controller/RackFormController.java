package com.saitech.pos.controller;

import com.saitech.pos.dao.RackDAO;
import com.saitech.pos.model.Rack;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

public class RackFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextField locationField;
    @FXML
    private TextArea descriptionArea;

    private RackDAO rackDAO = new RackDAO();
    private Rack rack;
    private boolean saveClicked = false;

    public void setRack(Rack rack) {
        this.rack = rack;
        if (rack != null) {
            nameField.setText(rack.getName());
            locationField.setText(rack.getLocation());
            descriptionArea.setText(rack.getDescription());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Rack name is required.");
            return;
        }

        if (rack == null) {
            rack = new Rack();
        }

        rack.setName(nameField.getText().trim().toUpperCase());
        rack.setLocation(locationField.getText().trim().toUpperCase());
        rack.setDescription(descriptionArea.getText().trim());

        if (rackDAO.save(rack)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save rack.");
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