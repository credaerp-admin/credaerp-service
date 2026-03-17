package com.saitech.pos.controller;

import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;

public class MasterFormController<T> {
    private static final Logger logger = LoggerFactory.getLogger(MasterFormController.class);

    @FXML
    private TextField nameField;
    @FXML
    private TextArea descriptionArea;
    @FXML
    private TextField codeField;
    @FXML
    private TextField additionalField1;
    @FXML
    private TextField additionalField2;

    private T entity;
    private Consumer<T> saveFunction;
    private Runnable onSaved;  // Changed from Consumer to Runnable

    public void setEntity(T entity) {
        this.entity = entity;
        if (entity != null) {
            try {
                // Try to populate fields using reflection
                nameField.setText((String) entity.getClass().getMethod("getName").invoke(entity));

                try {
                    String desc = (String) entity.getClass().getMethod("getDescription").invoke(entity);
                    descriptionArea.setText(desc);
                } catch (Exception e) {
                    // No description field
                }

                try {
                    String code = (String) entity.getClass().getMethod("getCode").invoke(entity);
                    codeField.setText(code);
                } catch (Exception e) {
                    codeField.setVisible(false);
                }
            } catch (Exception e) {
                logger.error("Error populating generic master form using reflection", e);
            }
        }
    }

    public void setSaveFunction(Consumer<T> saveFunction) {
        this.saveFunction = saveFunction;
    }

    public void setOnSaved(Runnable onSaved) {  // Changed parameter type
        this.onSaved = onSaved;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Name is required.");
            return;
        }

        if (entity == null) {
            // Create new entity - this would need to be implemented per entity type
            // For now, we'll just show a message
            showAlert("Info", "Entity creation not implemented in this generic form.");
            return;
        }

        try {
            // Update entity fields
            entity.getClass().getMethod("setName", String.class).invoke(entity, nameField.getText().trim());

            try {
                entity.getClass().getMethod("setDescription", String.class)
                        .invoke(entity, descriptionArea.getText().trim());
            } catch (Exception e) {
                // No description field
            }

            if (saveFunction != null) {
                saveFunction.accept(entity);
            }

            if (onSaved != null) {
                onSaved.run();  // Now calling run() instead of accept()
            }

            closeStage();
        } catch (Exception e) {
            logger.error("Error saving generic master entity using reflection", e);
            showAlert("Error", "Could not save: " + e.getMessage());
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