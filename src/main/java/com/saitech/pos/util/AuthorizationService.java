package com.saitech.pos.util;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.model.LicenseFeature;
import javafx.application.Platform;
import javafx.scene.control.Alert;
import javafx.scene.layout.Region;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Centralized authorization service for controller-level access enforcement.
 *
 * Design:
 *  - Controllers call {@code requirePermission(Permission, rootPane)} at the top of initialize().
 *  - On denial: logs an AUTH_DENIED audit event, shows an alert, disables the root pane,
 *    and returns false so the controller can return early and skip initialization.
 *  - On approval: silently returns true.
 *
 * Usage:
 *   public void initialize(URL url, ResourceBundle rb) {
 *       if (!AuthorizationService.requirePermission(Permission.YEAR_END, rootPane)) return;
 *       // ... safe to initialize
 *   }
 */
public class AuthorizationService {
    private static final Logger logger = LoggerFactory.getLogger(AuthorizationService.class);
    private static final AuditDAO auditDAO = new AuditDAO();

    /**
     * Checks whether the currently logged-in user holds the given permission.
     * If not, disables the rootPane, logs the violation, and shows an alert.
     *
     * @param permission  The required permission.
     * @param rootPane    The JavaFX pane to disable on denial (may be null).
     * @return            true if access is granted, false if denied.
     */
    public static boolean requirePermission(Permission permission, Region rootPane) {
        String role = currentRole();

        if (permission.isAllowedFor(role)) {
            return true; // Access granted — silent path
        }

        // ── Access Denied ──────────────────────────────────────────
        String username = currentUsername();
        logger.warn("AUTH DENIED user={} role={} attempted={}", username, role, permission.displayName());

        // Mandatory audit log. Security denials are evidence, not telemetry.
        int userId = currentUserId();
        auditDAO.log("security", userId, "AUTH_DENIED",
            "User '" + username + "' (role=" + role + ") attempted to access: " + permission.displayName());

        // Disable root pane to prevent any residual interaction
        if (rootPane != null) {
            rootPane.setDisable(true);
        }

        // Skip the blocking dialog in headless / integration-test mode to avoid
        // JavaFX thread hangs in Alert.showAndWait() when there is no stage to attach to.
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            return false;
        }

        // Show user-facing alert on the JavaFX thread
        if (Platform.isFxApplicationThread()) {
            showDeniedAlert(permission);
        } else {
            Platform.runLater(() -> showDeniedAlert(permission));
        }

        return false;
    }

    /**
     * Lightweight permission check with no side effects — suitable for
     * conditionally enabling/disabling individual buttons or fields.
     */
    public static boolean can(Permission permission) {
        return permission != null
                && permission.isAllowedFor(currentRole());
    }

    /**
     * License feature check with validity enforcement. This is deliberately
     * separate from role authorization because a user must satisfy both.
     */
    public static boolean canFeature(LicenseFeature feature) {
        return feature != null && LicenseManager.hasFeature(feature);
    }

    /**
     * Logs a specific security event (price/discount override, etc.)
     * without blocking access.
     */
    public static void logSecurityEvent(String action, String description) {
        int userId = currentUserId();
        String username = currentUsername();
        logger.info("SECURITY EVENT user={} action={} detail={}", username, action, description);
        auditDAO.log("security", userId, action, description);
    }

    // ── Private helpers ─────────────────────────────────────────────────────

    private static String currentRole() {
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        if (user == null || user.getRole() == null) return "";
        return user.getRole().trim().toUpperCase();
    }

    private static String currentUsername() {
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        return user != null ? user.getUsername() : "ANONYMOUS";
    }

    private static int currentUserId() {
        com.saitech.pos.model.User user = SessionManager.getCurrentUser();
        return user != null ? user.getId() : 0;
    }

    private static void showDeniedAlert(Permission permission) {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Access Denied");
        alert.setHeaderText("You do not have permission to access this module.");
        alert.setContentText(
            "Required permission: " + permission.displayName() + "\n" +
            "Your role: " + currentRole() + "\n\n" +
            "Please contact your administrator if you believe this is an error."
        );
        alert.showAndWait();
    }
}
