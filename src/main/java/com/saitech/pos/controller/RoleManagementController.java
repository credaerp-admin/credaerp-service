package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.RoleDAO;
import com.saitech.pos.model.RoleEntry;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.Permission;
import com.saitech.pos.util.SessionManager;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URL;
import java.util.*;

public class RoleManagementController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(RoleManagementController.class);

    @FXML private VBox rootPane;
    @FXML private Button newRoleBtn;
    @FXML private ListView<RoleEntry> roleListView;
    @FXML private Label roleCountLabel;

    @FXML private javafx.scene.layout.StackPane rightPanel;
    @FXML private VBox noSelectionPane;
    @FXML private VBox editorPane;

    @FXML private Label roleTitleLabel;
    @FXML private Label systemBadge;
    @FXML private TextField descriptionField;

    // Checkboxes mapped to Permission enum names
    @FXML private CheckBox perm_SALES;
    @FXML private CheckBox perm_DISCOUNT_OVERRIDE;
    @FXML private CheckBox perm_PRICE_OVERRIDE;
    @FXML private CheckBox perm_SALE_RETURN;
    @FXML private CheckBox perm_PURCHASE_RETURN;
    @FXML private CheckBox perm_PURCHASE;
    @FXML private CheckBox perm_PURCHASE_EDIT;
    @FXML private CheckBox perm_INVENTORY_VIEW;
    @FXML private CheckBox perm_STOCK_ADJUSTMENT;
    @FXML private CheckBox perm_EXPIRY_MANAGEMENT;
    @FXML private CheckBox perm_DAY_CLOSURE;
    @FXML private CheckBox perm_YEAR_END;
    @FXML private CheckBox perm_JOURNAL_VOUCHER;
    @FXML private CheckBox perm_CA_DASHBOARD;
    @FXML private CheckBox perm_GST_FILING;
    @FXML private CheckBox perm_E_INVOICE;
    @FXML private CheckBox perm_REPORTS_VIEW;
    @FXML private CheckBox perm_REPORTS_EXPORT;
    @FXML private CheckBox perm_BUSINESS_ASSISTANT;
    @FXML private CheckBox perm_CLINICAL_DATA;
    @FXML private CheckBox perm_MASTER_DATA_EDIT;
    @FXML private CheckBox perm_USER_MANAGEMENT;
    @FXML private CheckBox perm_ROLE_MANAGEMENT;
    @FXML private CheckBox perm_DATABASE_SETTINGS;
    @FXML private CheckBox perm_AUDIT_LOGS;
    @FXML private CheckBox perm_SUPPORT_DIAGNOSTICS;
    @FXML private CheckBox perm_SYSTEM_SETTINGS;

    @FXML private Button deleteRoleBtn;
    @FXML private Button savePermissionsBtn;

    private final RoleDAO roleDAO = new RoleDAO();
    private final AuditDAO auditDAO = new AuditDAO();
    private final ObservableList<RoleEntry> roleList = FXCollections.observableArrayList();
    private final Map<String, CheckBox> checkboxMap = new HashMap<>();
    private RoleEntry selectedRole;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!AuthorizationService.requirePermission(Permission.ROLE_MANAGEMENT, rootPane)) {
            return;
        }

        mapCheckboxes();
        setupListView();
        loadRoles(null);

        // Hide pharmacy-only permissions for non-pharmacy verticals
        if (!FeatureFlags.isPharmacy()) {
            hidePermField(perm_CLINICAL_DATA);
            hidePermField(perm_EXPIRY_MANAGEMENT);
            // Also collapse the entire Clinical TitledPane (parent of parent of checkbox)
            if (perm_CLINICAL_DATA != null && perm_CLINICAL_DATA.getParent() != null
                    && perm_CLINICAL_DATA.getParent().getParent() instanceof TitledPane clinicalPane) {
                clinicalPane.setVisible(false);
                clinicalPane.setManaged(false);
            }
        }
    }

    /** Hides a permission checkbox from the UI (non-pharmacy verticals). */
    private void hidePermField(CheckBox cb) {
        if (cb == null) return;
        cb.setVisible(false);
        cb.setManaged(false);
    }

    private void mapCheckboxes() {
        checkboxMap.put("SALES", perm_SALES);
        checkboxMap.put("DISCOUNT_OVERRIDE", perm_DISCOUNT_OVERRIDE);
        checkboxMap.put("PRICE_OVERRIDE", perm_PRICE_OVERRIDE);
        checkboxMap.put("SALE_RETURN", perm_SALE_RETURN);
        checkboxMap.put("PURCHASE_RETURN", perm_PURCHASE_RETURN);
        checkboxMap.put("PURCHASE", perm_PURCHASE);
        checkboxMap.put("PURCHASE_EDIT", perm_PURCHASE_EDIT);
        checkboxMap.put("INVENTORY_VIEW", perm_INVENTORY_VIEW);
        checkboxMap.put("STOCK_ADJUSTMENT", perm_STOCK_ADJUSTMENT);
        checkboxMap.put("EXPIRY_MANAGEMENT", perm_EXPIRY_MANAGEMENT);
        checkboxMap.put("DAY_CLOSURE", perm_DAY_CLOSURE);
        checkboxMap.put("YEAR_END", perm_YEAR_END);
        checkboxMap.put("JOURNAL_VOUCHER", perm_JOURNAL_VOUCHER);
        checkboxMap.put("CA_DASHBOARD", perm_CA_DASHBOARD);
        checkboxMap.put("GST_FILING", perm_GST_FILING);
        checkboxMap.put("E_INVOICE", perm_E_INVOICE);
        checkboxMap.put("REPORTS_VIEW", perm_REPORTS_VIEW);
        checkboxMap.put("REPORTS_EXPORT", perm_REPORTS_EXPORT);
        checkboxMap.put("BUSINESS_ASSISTANT", perm_BUSINESS_ASSISTANT);
        checkboxMap.put("CLINICAL_DATA", perm_CLINICAL_DATA);
        checkboxMap.put("MASTER_DATA_EDIT", perm_MASTER_DATA_EDIT);
        checkboxMap.put("USER_MANAGEMENT", perm_USER_MANAGEMENT);
        checkboxMap.put("ROLE_MANAGEMENT", perm_ROLE_MANAGEMENT);
        checkboxMap.put("DATABASE_SETTINGS", perm_DATABASE_SETTINGS);
        checkboxMap.put("AUDIT_LOGS", perm_AUDIT_LOGS);
        checkboxMap.put("SUPPORT_DIAGNOSTICS", perm_SUPPORT_DIAGNOSTICS);
        checkboxMap.put("SYSTEM_SETTINGS", perm_SYSTEM_SETTINGS);
    }

    private void setupListView() {
        roleListView.setItems(roleList);
        roleListView.setCellFactory(lv -> new ListCell<>() {
            @Override
            protected void updateItem(RoleEntry item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    String prefix = item.isSystem() ? "🔒 " : "👤 ";
                    setText(prefix + item.getName());
                    setStyle("-fx-font-size: 13px; -fx-padding: 6 10; -fx-font-weight: " + (item.isSystem() ? "bold;" : "normal;"));
                }
            }
        });

        roleListView.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                showRoleDetails(newVal);
            } else if (oldVal != null && roleList.contains(oldVal)) {
                // Keep the previous selection active instead of dropping back to placeholder
                Platform.runLater(() -> roleListView.getSelectionModel().select(oldVal));
            } else if (!roleList.isEmpty()) {
                Platform.runLater(() -> roleListView.getSelectionModel().selectFirst());
            } else {
                showNoSelection();
            }
        });
    }

    private void loadRoles(Integer selectRoleId) {
        Task<List<RoleEntry>> task = new Task<>() {
            @Override
            protected List<RoleEntry> call() {
                return roleDAO.getAllRoles();
            }

            @Override
            protected void succeeded() {
                roleList.setAll(getValue());
                roleCountLabel.setText(roleList.size() + " Roles configured");
                if (selectRoleId != null) {
                    for (RoleEntry r : roleList) {
                        if (r.getId() == selectRoleId) {
                            roleListView.getSelectionModel().select(r);
                            return;
                        }
                    }
                }
                if (!roleList.isEmpty() && roleListView.getSelectionModel().getSelectedItem() == null) {
                    roleListView.getSelectionModel().selectFirst();
                } else if (roleList.isEmpty()) {
                    showNoSelection();
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load roles", getException());
                AlertUtil.showError("Error", "Could not load roles: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(task);
    }

    private void showNoSelection() {
        selectedRole = null;
        noSelectionPane.setVisible(true);
        noSelectionPane.setManaged(true);
        editorPane.setVisible(false);
        editorPane.setManaged(false);
    }

    private void showRoleDetails(RoleEntry role) {
        selectedRole = role;
        noSelectionPane.setVisible(false);
        noSelectionPane.setManaged(false);
        editorPane.setVisible(true);
        editorPane.setManaged(true);

        roleTitleLabel.setText(role.getName());
        descriptionField.setText(role.getDescription() != null ? role.getDescription() : "");

        boolean isSys = role.isSystem();
        systemBadge.setVisible(isSys);
        systemBadge.setManaged(isSys);

        // System roles cannot be deleted
        deleteRoleBtn.setVisible(!isSys);
        deleteRoleBtn.setManaged(!isSys);

        // Populate checkboxes
        Set<String> perms = role.getPermissions();
        checkboxMap.forEach((permKey, cb) -> {
            if (cb != null) {
                cb.setSelected(perms != null && perms.contains(permKey));

                // If ADMIN role, keep USER_MANAGEMENT, ROLE_MANAGEMENT, SYSTEM_SETTINGS locked
                if ("ADMIN".equalsIgnoreCase(role.getName()) &&
                        ("USER_MANAGEMENT".equals(permKey) || "ROLE_MANAGEMENT".equals(permKey) || "SYSTEM_SETTINGS".equals(permKey))) {
                    cb.setSelected(true);
                    cb.setDisable(true);
                } else {
                    cb.setDisable(false);
                }
            }
        });
    }

    @FXML
    private void handleNewRole() {
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Create New Role");
        dialog.setHeaderText("Enter details for the new role");
        dialog.setContentText("Role Name:");

        Optional<String> result = dialog.showAndWait();
        if (result.isPresent() && !result.get().trim().isEmpty()) {
            String roleName = result.get().trim().toUpperCase().replace(" ", "_");

            for (RoleEntry r : roleList) {
                if (r.getName().equalsIgnoreCase(roleName)) {
                    AlertUtil.showError("Validation Error", "A role with the name '" + roleName + "' already exists.");
                    return;
                }
            }

            Task<Integer> task = new Task<>() {
                @Override
                protected Integer call() {
                    return roleDAO.createRole(roleName, "Custom role created by admin");
                }

                @Override
                protected void succeeded() {
                    int newId = getValue();
                    if (newId > 0) {
                        auditDAO.log("role", newId, "CREATE_ROLE", "Created new custom role: " + roleName);
                        AlertUtil.showInfo("Role Created", "Role '" + roleName + "' created. You can now configure its permissions.");
                        loadRoles(newId);
                    } else {
                        AlertUtil.showError("Error", "Failed to create role.");
                    }
                }

                @Override
                protected void failed() {
                    logger.error("Error creating role", getException());
                    AlertUtil.showError("Error", "Error creating role: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(task);
        }
    }

    @FXML
    private void handleSavePermissions() {
        if (selectedRole == null) return;

        Set<String> selectedPerms = new HashSet<>();
        checkboxMap.forEach((key, cb) -> {
            if (cb != null && cb.isSelected()) {
                selectedPerms.add(key);
            }
        });

        // Ensure ADMIN always has critical administrative permissions
        if ("ADMIN".equalsIgnoreCase(selectedRole.getName())) {
            selectedPerms.add("USER_MANAGEMENT");
            selectedPerms.add("ROLE_MANAGEMENT");
            selectedPerms.add("SYSTEM_SETTINGS");
        }

        String updatedDesc = descriptionField.getText() != null ? descriptionField.getText().trim() : "";
        int roleId = selectedRole.getId();
        String roleName = selectedRole.getName();

        Task<Boolean> task = new Task<>() {
            @Override
            protected Boolean call() {
                boolean metaOk = true;
                if (!selectedRole.isSystem()) {
                    metaOk = roleDAO.updateRoleMeta(roleId, roleName, updatedDesc);
                }
                boolean permOk = roleDAO.setPermissions(roleId, selectedPerms);
                return metaOk && permOk;
            }

            @Override
            protected void succeeded() {
                if (Boolean.TRUE.equals(getValue())) {
                    selectedRole.setPermissions(selectedPerms);
                    selectedRole.setDescription(updatedDesc);
                    auditDAO.log("role", roleId, "UPDATE_PERMISSIONS",
                            String.format("Updated permissions for role %s: %d permissions granted", roleName, selectedPerms.size()));
                    AlertUtil.showInfo("Success", "Permissions for role '" + roleName + "' saved successfully.");
                } else {
                    AlertUtil.showError("Error", "Failed to save permissions.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error saving permissions for role {}", roleName, getException());
                AlertUtil.showError("Error", "Failed to save permissions: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(task);
    }

    @FXML
    private void handleDeleteRole() {
        if (selectedRole == null) return;
        if (selectedRole.isSystem()) {
            AlertUtil.showWarning("Operation Not Allowed", "Built-in system roles cannot be deleted.");
            return;
        }

        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
        confirm.setTitle("Confirm Deletion");
        confirm.setHeaderText("Delete Role: " + selectedRole.getName());
        confirm.setContentText("Are you sure you want to delete this role? Any permissions assigned will be removed.");

        Optional<ButtonType> res = confirm.showAndWait();
        if (res.isPresent() && res.get() == ButtonType.OK) {
            int roleId = selectedRole.getId();
            String roleName = selectedRole.getName();

            Task<RoleDAO.DeleteResult> task = new Task<>() {
                @Override
                protected RoleDAO.DeleteResult call() {
                    return roleDAO.deleteRole(roleId);
                }

                @Override
                protected void succeeded() {
                    RoleDAO.DeleteResult result = getValue();
                    if (result == RoleDAO.DeleteResult.OK) {
                        auditDAO.log("role", roleId, "DELETE_ROLE", "Deleted custom role: " + roleName);
                        AlertUtil.showInfo("Success", result.toUserMessage());
                        loadRoles(null);
                    } else {
                        AlertUtil.showError("Cannot Delete Role", result.toUserMessage());
                    }
                }

                @Override
                protected void failed() {
                    logger.error("Error deleting role {}", roleName, getException());
                    AlertUtil.showError("Error", "Could not delete role: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(task);
        }
    }
}
