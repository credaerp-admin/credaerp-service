package com.saitech.pos.controller;

import com.saitech.pos.dao.GroupDAO;
import com.saitech.pos.model.ItemGroup;
import com.saitech.pos.util.AppExecutor;
import javafx.concurrent.Task;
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

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return groupDAO.save(group);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save group.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save group.");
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
