package com.saitech.pos.controller;

import com.saitech.pos.util.UiUtil;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.TextField;
import javafx.scene.control.TextArea;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.reflect.Method;
import java.util.function.Consumer;
import java.util.function.Supplier;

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
    private Supplier<T> entityFactory;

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

    public void setEntityFactory(Supplier<T> entityFactory) {
        this.entityFactory = entityFactory;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert(Alert.AlertType.WARNING, "Validation Error", "Name is required.");
            return;
        }

        if (entity == null) {
            entity = createEntity();
        }

        try {
            if (entity == null) {
                showAlert(Alert.AlertType.ERROR, "Configuration Error", "Generic master creation is not configured for this entity type.");
                return;
            }

            applyIfPresent(entity, nameField.getText().trim(), "setName");
            applyIfPresent(entity, descriptionArea.getText().trim(), "setDescription");
            applyIfPresent(entity, codeField.getText().trim(), "setCode", "setUnitCode");

            if (saveFunction == null) {
                showAlert(Alert.AlertType.ERROR, "Configuration Error", "Save handler is not configured for this form.");
                return;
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
            showAlert(Alert.AlertType.ERROR, "Error", "Could not save: " + e.getMessage());
        }
    }

    @FXML
    private void handleCancel() {
        closeStage();
    }

    private void closeStage() {
        ((Stage) nameField.getScene().getWindow()).close();
    }

    private T createEntity() {
        if (entityFactory == null) {
            return null;
        }
        try {
            return entityFactory.get();
        } catch (Exception e) {
            logger.error("Error creating generic master entity", e);
            return null;
        }
    }

    private void applyIfPresent(T target, String value, String... methodNames) throws Exception {
        if (target == null || methodNames == null) {
            return;
        }
        for (String methodName : methodNames) {
            try {
                Method setter = target.getClass().getMethod(methodName, String.class);
                setter.invoke(target, value);
                return;
            } catch (NoSuchMethodException ignored) {
                // Try next candidate.
            }
        }
    }

    private void showAlert(Alert.AlertType type, String title, String content) {
        Alert alert = new Alert(type);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        UiUtil.styleAlert(getClass(), alert);
        alert.showAndWait();
    }
}
