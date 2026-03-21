package com.saitech.pos.controller;

import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.SessionManager;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;

import java.net.URL;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;

public class UserManagementController implements Initializable {

    @FXML
    private TableView<User> userTable;
    @FXML
    private TableColumn<User, Integer> idCol;
    @FXML
    private TableColumn<User, String> usernameCol;
    @FXML
    private TableColumn<User, String> fullNameCol;
    @FXML
    private TableColumn<User, String> roleCol;
    @FXML
    private TableColumn<User, String> statusCol;
    @FXML
    private TableColumn<User, Void> actionCol;

    @FXML
    private TextField usernameField;
    @FXML
    private PasswordField passwordField;
    @FXML
    private TextField fullNameField;
    @FXML
    private ComboBox<String> roleCombo;
    @FXML
    private CheckBox activeCheckBox;
    @FXML
    private Button saveButton;
    @FXML
    private Button cancelButton;

    private UserDAO userDAO = new UserDAO();
    private ObservableList<User> userList = FXCollections.observableArrayList();
    private User selectedUser;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupTable();
        setupRoleCombo();
        loadUsers();
        clearForm();
    }

    private void setupTable() {
        idCol.setCellValueFactory(new PropertyValueFactory<>("id"));
        usernameCol.setCellValueFactory(new PropertyValueFactory<>("username"));
        fullNameCol.setCellValueFactory(new PropertyValueFactory<>("fullName"));
        roleCol.setCellValueFactory(new PropertyValueFactory<>("role"));

        statusCol.setCellValueFactory(cellData -> {
            boolean active = cellData.getValue().isActive();
            return new SimpleStringProperty(active ? "Active" : "Inactive");
        });
        statusCol.setCellFactory(column -> new TableCell<User, String>() {
            @Override
            protected void updateItem(String status, boolean empty) {
                super.updateItem(status, empty);
                if (empty || status == null) {
                    setText(null);
                    setStyle("");
                } else {
                    setText(status);
                    if ("Active".equals(status)) {
                        setStyle("-fx-text-fill: #10B981; -fx-font-weight: bold;");
                    } else {
                        setStyle("-fx-text-fill: #EF4444; -fx-font-weight: bold;");
                    }
                }
            }
        });

        actionCol.setCellFactory(param -> new TableCell<>() {
            private final Button editBtn = new Button("Edit");
            private final Button resetPwdBtn = new Button("Reset Pwd");
            private final HBox buttons = new HBox(5, editBtn, resetPwdBtn);

            {
                editBtn.setStyle("-fx-background-color: #3B82F6; -fx-text-fill: white; -fx-cursor: hand; -fx-padding: 3 8;");
                editBtn.setOnAction(event -> {
                    User user = getTableView().getItems().get(getIndex());
                    editUser(user);
                });

                resetPwdBtn.setStyle("-fx-background-color: #F59E0B; -fx-text-fill: white; -fx-cursor: hand; -fx-padding: 3 8;");
                resetPwdBtn.setOnAction(event -> {
                    User user = getTableView().getItems().get(getIndex());
                    resetPassword(user);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                setGraphic(empty ? null : buttons);
            }
        });

        userTable.setItems(userList);
    }

    private void setupRoleCombo() {
        roleCombo.setItems(FXCollections.observableArrayList("ADMIN", "MANAGER", "PHARMACIST", "CASHIER", "STAFF"));
        roleCombo.setValue("CASHIER");
    }

    private void loadUsers() {
        List<User> users = userDAO.getAllUsers();
        userList.setAll(users);
    }

    private void clearForm() {
        selectedUser = null;
        usernameField.clear();
        passwordField.clear();
        fullNameField.clear();
        roleCombo.setValue("CASHIER");
        activeCheckBox.setSelected(true);
        saveButton.setText("Save User");
    }

    private void editUser(User user) {
        selectedUser = user;
        usernameField.setText(user.getUsername());
        fullNameField.setText(user.getFullName());
        roleCombo.setValue(user.getRole());
        activeCheckBox.setSelected(user.isActive());
        passwordField.clear();
        saveButton.setText("Update User");
    }

    private void resetPassword(User user) {
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Reset Password");
        confirm.setHeaderText("Reset password for: " + user.getUsername());
        confirm.setContentText("Password will be reset to default 'password123'. Continue?");

        Optional<ButtonType> result = confirm.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            if (userDAO.resetPassword(user.getId(), "password123")) {
                showAlert("Success", "Password reset successfully for " + user.getUsername());
            } else {
                showAlert("Error", "Failed to reset password.");
            }
        }
    }

    @FXML
    private void handleSave() {
        if (usernameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Username is required.");
            return;
        }
        if (fullNameField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Full name is required.");
            return;
        }
        if (selectedUser == null && passwordField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Password is required for new users.");
            return;
        }

        if (selectedUser == null) {
            // New user
            User user = new User();
            user.setUsername(usernameField.getText().trim());
            user.setPassword(passwordField.getText().trim());
            user.setFullName(fullNameField.getText().trim());
            user.setRole(roleCombo.getValue());
            user.setActive(activeCheckBox.isSelected());

            if (userDAO.saveUser(user)) {
                showAlert("Success", "User created successfully.");
                loadUsers();
                clearForm();
            } else {
                showAlert("Error", "Failed to create user. Username may already exist.");
            }
        } else {
            // Update existing user
            selectedUser.setUsername(usernameField.getText().trim());
            if (!passwordField.getText().trim().isEmpty()) {
                selectedUser.setPassword(passwordField.getText().trim());
            }
            selectedUser.setFullName(fullNameField.getText().trim());
            selectedUser.setRole(roleCombo.getValue());
            selectedUser.setActive(activeCheckBox.isSelected());

            String rawPassword = passwordField.getText().trim();
            if (userDAO.updateUser(selectedUser, rawPassword.isEmpty() ? null : rawPassword)) {
                showAlert("Success", "User updated successfully.");
                loadUsers();
                clearForm();
            } else {
                showAlert("Error", "Failed to update user.");
            }
        }
    }

    @FXML
    private void handleCancel() {
        clearForm();
    }

    @FXML
    private void handleClose() {
        ((Stage) userTable.getScene().getWindow()).close();
    }

    private void showAlert(String title, String content) {
        Alert alert = new Alert(Alert.AlertType.INFORMATION);
        alert.setTitle(title);
        alert.setHeaderText(null);
        alert.setContentText(content);
        alert.showAndWait();
    }
}
