package com.saitech.pos.controller;

import com.saitech.pos.dao.GenericContentDAO;
import com.saitech.pos.model.GenericContent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;

public class GenericContentFormController {

    @FXML
    private TextField nameField;
    @FXML
    private TextArea descriptionArea;

    private GenericContentDAO contentDAO = new GenericContentDAO();
    private GenericContent content;
    private boolean saveClicked = false;

    public void setGenericContent(GenericContent content) {
        this.content = content;
        if (content != null) {
            nameField.setText(content.getName());
            descriptionArea.setText(content.getDescription());
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Content name is required.");
            return;
        }

        if (content == null) {
            content = new GenericContent();
        }

        content.setName(nameField.getText().trim());
        content.setDescription(descriptionArea.getText().trim());

        if (contentDAO.save(content)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save content.");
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
