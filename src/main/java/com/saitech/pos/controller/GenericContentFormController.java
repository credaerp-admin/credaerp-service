package com.saitech.pos.controller;

import com.saitech.pos.dao.GenericContentDAO;
import com.saitech.pos.model.GenericContent;
import com.saitech.pos.util.AppExecutor;
import javafx.concurrent.Task;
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

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return contentDAO.save(content);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save content.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save content.");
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
