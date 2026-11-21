package com.saitech.pos.controller;

import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.CredentialPolicy;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.Permission;
import com.saitech.pos.util.SessionManager;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Insets;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.ResourceBundle;

public class UserManagementController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(UserManagementController.class);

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
    private com.saitech.pos.dao.AuditDAO auditDAO = new com.saitech.pos.dao.AuditDAO();
    private ObservableList<User> userList = FXCollections.observableArrayList();
    private User selectedUser;

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!AuthorizationService.requirePermission(Permission.USER_MANAGEMENT, rootPane)) return;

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
                buttons.setAlignment(javafx.geometry.Pos.CENTER);
                editBtn.setMinWidth(70);
                editBtn.setStyle("-fx-background-color: #3B82F6; -fx-text-fill: white; -fx-cursor: hand; -fx-padding: 4 10; -fx-font-weight: bold;");
                editBtn.setOnAction(event -> {
                    User user = getTableView().getItems().get(getIndex());
                    editUser(user);
                });

                resetPwdBtn.setMinWidth(100);
                resetPwdBtn.setStyle("-fx-background-color: #F59E0B; -fx-text-fill: white; -fx-cursor: hand; -fx-padding: 4 10; -fx-font-weight: bold;");
                resetPwdBtn.setOnAction(event -> {
                    User user = getTableView().getItems().get(getIndex());
                    if (user.isAdmin()) {
                        showAlert("Security Restriction", "Admin passwords cannot be reset from the UI for security reasons. Use the system recovery tool.");
                        return;
                    }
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
        Task<List<String>> task = new Task<>() {
            @Override
            protected List<String> call() {
                List<com.saitech.pos.model.RoleEntry> roles = new com.saitech.pos.dao.RoleDAO().getAllRoles();
                List<String> names = new ArrayList<>();
                for (com.saitech.pos.model.RoleEntry r : roles) {
                    names.add(r.getName());
                }
                return names;
            }

            @Override
            protected void succeeded() {
                List<String> roleNames = getValue();
                if (roleNames != null && !roleNames.isEmpty()) {
                    roleCombo.setItems(FXCollections.observableArrayList(roleNames));
                } else {
                    roleCombo.setItems(FXCollections.observableArrayList("ADMIN", "MANAGER", "CASHIER"));
                }
                if (!roleCombo.getItems().isEmpty() && roleCombo.getValue() == null) {
                    roleCombo.setValue(roleCombo.getItems().contains("CASHIER") ? "CASHIER" : roleCombo.getItems().get(0));
                }
            }

            @Override
            protected void failed() {
                roleCombo.setItems(FXCollections.observableArrayList("ADMIN", "MANAGER", "CASHIER"));
                roleCombo.setValue("CASHIER");
            }
        };
        AppExecutor.runTask(task);
    }

    private void loadUsers() {
        userTable.setDisable(true);
        userTable.setPlaceholder(new Label("Loading users..."));

        Task<List<User>> loadTask = new Task<>() {
            @Override
            protected List<User> call() {
                return userDAO.getAllUsers();
            }

            @Override
            protected void succeeded() {
                userList.setAll(getValue());
                if (getValue().isEmpty()) {
                    userTable.setPlaceholder(new Label("No users found."));
                }
                userTable.setDisable(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to load users", getException());
                userTable.setPlaceholder(new Label("Error loading users."));
                userTable.setDisable(false);
            }
        };
        AppExecutor.runTask(loadTask);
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
        Dialog<String> dialog = new Dialog<>();
        dialog.setTitle("Reset Password");
        dialog.setHeaderText("Set a new password for: " + user.getUsername());

        ButtonType resetButtonType = new ButtonType("Reset Password", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(resetButtonType, ButtonType.CANCEL);

        PasswordField newPasswordField = new PasswordField();
        newPasswordField.setPromptText("New password");
        PasswordField confirmPasswordField = new PasswordField();
        confirmPasswordField.setPromptText("Confirm new password");
        Label policyLabel = new Label("Enter a password for this user.");
        policyLabel.setWrapText(true);
        policyLabel.setStyle("-fx-text-fill: #64748b;");

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 20, 10, 20));
        grid.add(new Label("New Password"), 0, 0);
        grid.add(newPasswordField, 1, 0);
        grid.add(new Label("Confirm Password"), 0, 1);
        grid.add(confirmPasswordField, 1, 1);
        grid.add(policyLabel, 0, 2, 2, 1);
        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(button -> button == resetButtonType ? newPasswordField.getText() : null);

        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty()) {
            return;
        }

        String newPassword = result.get() != null ? result.get().trim() : "";
        String confirmPassword = confirmPasswordField.getText() != null ? confirmPasswordField.getText().trim() : "";
        if (!newPassword.equals(confirmPassword)) {
            showAlert("Validation Error", "Password confirmation does not match.");
            return;
        }

        CredentialPolicy.ValidationResult passwordValidation =
                CredentialPolicy.validatePassword(newPassword, user.getUsername(), user.getFullName());
        if (!passwordValidation.isValid()) {
            showAlert("Validation Error", passwordValidation.getMessage());
            return;
        }

        Task<Boolean> resetTask = new Task<>() {
            @Override
            protected Boolean call() {
                return userDAO.resetPassword(user.getId(), newPassword);
            }
        };
        resetTask.setOnSucceeded(e -> {
            if (Boolean.TRUE.equals(resetTask.getValue())) {
                showAlert("Success", "Password reset successfully for " + user.getUsername());
                auditDAO.log("app_user", user.getId(), "PASSWORD_RESET", "Password reset for user: " + user.getUsername());
            } else {
                showAlert("Error", "Failed to reset password.");
            }
        });
        resetTask.setOnFailed(e -> {
            logger.error("Failed to reset password for {}", user.getUsername(), resetTask.getException());
            showAlert("Error", "Failed to reset password.");
        });
        AppExecutor.runTask(resetTask);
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
        CredentialPolicy.ValidationResult usernameValidation =
                CredentialPolicy.validateUsername(usernameField.getText().trim());
        if (!usernameValidation.isValid()) {
            showAlert("Validation Error", usernameValidation.getMessage());
            return;
        }
        if (selectedUser == null && passwordField.getText().trim().isEmpty()) {
            showAlert("Validation Error", "Password is required for new users.");
            return;
        }
        if (selectedUser == null || !passwordField.getText().trim().isEmpty()) {
            CredentialPolicy.ValidationResult passwordValidation = CredentialPolicy.validatePassword(
                    passwordField.getText().trim(),
                    usernameField.getText().trim(),
                    fullNameField.getText().trim());
            if (!passwordValidation.isValid()) {
                showAlert("Validation Error", passwordValidation.getMessage());
                return;
            }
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
            }
        } else {
            // Update existing user
            String oldRole = selectedUser.getRole();
            String newRole = roleCombo.getValue();
            boolean activeChanged = selectedUser.isActive() != activeCheckBox.isSelected();

            selectedUser.setUsername(usernameField.getText().trim());
            if (!passwordField.getText().trim().isEmpty()) {
                selectedUser.setPassword(passwordField.getText().trim());
            }
            selectedUser.setFullName(fullNameField.getText().trim());
            selectedUser.setRole(newRole);
            selectedUser.setActive(activeCheckBox.isSelected());

            String rawPassword = passwordField.getText().trim();
            if (userDAO.updateUser(selectedUser, rawPassword.isEmpty() ? null : rawPassword)) {
                showAlert("Success", "User updated successfully.");
                
                // Audit role change
                if (!oldRole.equals(newRole)) {
                    auditDAO.log("app_user", selectedUser.getId(), "ROLE_CHANGE", 
                        String.format("Role changed from %s to %s for user %s", oldRole, newRole, selectedUser.getUsername()));
                }
                if (activeChanged) {
                    auditDAO.log("app_user", selectedUser.getId(), "STATUS_CHANGE", 
                        String.format("Status changed to %s for user %s", selectedUser.isActive() ? "ACTIVE" : "INACTIVE", selectedUser.getUsername()));
                }
                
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
