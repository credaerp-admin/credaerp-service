package com.saitech.pos.controller;

import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.model.Category;
import com.saitech.pos.util.AppExecutor;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import javafx.util.StringConverter;

import java.util.List;

public class CategoryFormController {

    @FXML
    private TextField nameField;
    @FXML
    private ComboBox<Category> parentCategoryCombo;
    @FXML
    private TextArea descriptionArea;

    private final CategoryDAO categoryDAO = new CategoryDAO();
    private Category category;
    private boolean saveClicked = false;

    @FXML
    public void initialize() {
        loadParentCategories();
    }

    private void loadParentCategories() {
        parentCategoryCombo.setDisable(true);
        parentCategoryCombo.setPromptText("Loading...");
        Task<List<Category>> loadTask = new Task<>() {
            @Override
            protected List<Category> call() {
                return categoryDAO.getParentCategories();
            }
        };
        loadTask.setOnSucceeded(e -> {
            parentCategoryCombo.setItems(FXCollections.observableArrayList(loadTask.getValue()));
            parentCategoryCombo.setConverter(new StringConverter<Category>() {
                @Override
                public String toString(Category c) {
                    return c == null ? "" : c.getName();
                }

                @Override
                public Category fromString(String string) {
                    return null;
                }
            });
            selectParentCategoryIfNeeded();
            parentCategoryCombo.setDisable(false);
            parentCategoryCombo.setPromptText("");
        });
        loadTask.setOnFailed(e -> {
            parentCategoryCombo.setDisable(false);
            parentCategoryCombo.setPromptText("No parent category");
        });
        AppExecutor.runTask(loadTask);
    }

    public void setCategory(Category category) {
        this.category = category;
        if (category != null) {
            nameField.setText(category.getName());
            descriptionArea.setText(category.getDescription());
            selectParentCategoryIfNeeded();
        }
    }

    public boolean isSaveClicked() {
        return saveClicked;
    }

    @FXML
    private void handleSave() {
        if (nameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Category name is required.");
            return;
        }

        if (category == null) {
            category = new Category();
        }

        // Remove .toUpperCase() - keep as user entered
        category.setName(nameField.getText().trim());

        Category parent = parentCategoryCombo.getValue();
        if (parent != null) {
            category.setParentId(parent.getId());
        }

        category.setDescription(descriptionArea.getText().trim());

        setBusy(true);
        Task<Boolean> saveTask = new Task<>() {
            @Override
            protected Boolean call() {
                return categoryDAO.save(category);
            }
        };
        saveTask.setOnSucceeded(e -> {
            setBusy(false);
            if (Boolean.TRUE.equals(saveTask.getValue())) {
                saveClicked = true;
                closeStage();
            } else {
                showAlert("Error", "Could not save category.");
            }
        });
        saveTask.setOnFailed(e -> {
            setBusy(false);
            showAlert("Error", "Could not save category.");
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

    private void selectParentCategoryIfNeeded() {
        if (category == null || category.getParentId() == null || category.getParentId() <= 0) {
            return;
        }
        for (Category parent : parentCategoryCombo.getItems()) {
            if (parent.getId() == category.getParentId()) {
                parentCategoryCombo.getSelectionModel().select(parent);
                break;
            }
        }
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
