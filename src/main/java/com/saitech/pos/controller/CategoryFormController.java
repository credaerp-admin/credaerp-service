package com.saitech.pos.controller;

import com.saitech.pos.dao.CategoryDAO;
import com.saitech.pos.model.Category;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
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

    private CategoryDAO categoryDAO = new CategoryDAO();
    private Category category;
    private boolean saveClicked = false;

    @FXML
    public void initialize() {
        loadParentCategories();
    }

    private void loadParentCategories() {
        List<Category> parents = categoryDAO.getParentCategories();
        parentCategoryCombo.setItems(FXCollections.observableArrayList(parents));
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
    }

    public void setCategory(Category category) {
        this.category = category;
        if (category != null) {
            nameField.setText(category.getName());
            descriptionArea.setText(category.getDescription());

            if (category.getParentId() != null && category.getParentId() > 0) {
                for (Category p : parentCategoryCombo.getItems()) {
                    if (p.getId() == category.getParentId()) {
                        parentCategoryCombo.getSelectionModel().select(p);
                        break;
                    }
                }
            }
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

        if (categoryDAO.save(category)) {
            saveClicked = true;
            closeStage();
        } else {
            showAlert("Error", "Could not save category.");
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