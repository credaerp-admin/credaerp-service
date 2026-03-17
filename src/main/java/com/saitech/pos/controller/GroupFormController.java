package com.saitech.pos.controller;

import com.saitech.pos.dao.GroupDAO;
import com.saitech.pos.model.ItemGroup;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

public class GroupFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextArea descriptionArea;

    private GroupDAO groupDAO = new GroupDAO();
    private ItemGroup group;
    private boolean saveClicked = false;

    public void setGroup(ItemGroup group) {
        this.group = group;
        if (group != null) {
            nameField.setText(group.getName());
            descriptionArea.setText(group.getDescription());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Group name is required.");
            return;
        }

        if (group == null) {
            group = new ItemGroup();
        }

        group.setName(nameField.getText().trim().toUpperCase());
        group.setDescription(descriptionArea.getText().trim());

        if (groupDAO.save(group)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save group.");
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