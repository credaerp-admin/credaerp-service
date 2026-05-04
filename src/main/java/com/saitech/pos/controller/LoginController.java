package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.CredentialPolicy;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.UiUtil;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.geometry.Insets;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Dialog;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.layout.GridPane;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.concurrent.ConcurrentHashMap;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.model.CompanySettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class LoginController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(LoginController.class);

    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private Button loginButton;
    @FXML private Label messageLabel;
    @FXML private Label appNameLabel;
    @FXML private Label taglineLabel;
    @FXML private Label verticalIconLabel;
    @FXML private Label customerFeatureLabel;

    private UserDAO userDAO = new UserDAO();
    private AuditDAO auditDAO = new AuditDAO();
    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    // Track failed login attempts per username
    private static final Map<String, Integer> failedAttempts = new ConcurrentHashMap<>();
    private static final Map<String, LocalDateTime> lockoutUntil = new ConcurrentHashMap<>();
    private static final Map<String, LocalDateTime> lastAttemptAt = new ConcurrentHashMap<>();
    private static final Duration LOGIN_TRACKING_TTL = Duration.ofHours(24);
    private static final int MAX_TRACKED_LOGINS = 5000;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadBranding();
    }

    private void loadBranding() {
        javafx.concurrent.Task<com.saitech.pos.model.BusinessProfile> brandingTask = new javafx.concurrent.Task<>() {
            @Override
            protected com.saitech.pos.model.BusinessProfile call() {
                // Try TenantContext first, fallback to DAO
                com.saitech.pos.model.BusinessProfile bp = TenantContext.getBusinessProfile();
                if (bp == null) {
                    bp = new com.saitech.pos.dao.BusinessProfileDAO().getProfile();
                }
                return bp;
            }

            @Override
            protected void succeeded() {
                com.saitech.pos.model.BusinessProfile bp = getValue();
                if (bp != null) {
                    appNameLabel.setText(bp.getBusinessName());
                    taglineLabel.setText(bp.getEffectiveTagline());
                    verticalIconLabel.setText(bp.getEffectiveIcon());
                    
                    String term = bp.getVertical().getCustomerTerm();
                    customerFeatureLabel.setText("✓ " + term + " Billing Compliance");
                }
            }

            @Override
            protected void failed() {
                logger.warn("Failed to load login branding", getException());
            }
        };
        AppExecutor.runTask(brandingTask);
    }

    @FXML
    void handleLogin() {
        String username = usernameField.getText().trim();
        String trackingKey = normalizeTrackingKey(username);
        String password = passwordField.getText().trim();
        cleanupStaleLoginTracking();

        if (username.isEmpty() || password.isEmpty()) {
            messageLabel.setText("Please enter username and password");
            messageLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: 600;");
            return;
        }

        // Check if account is locked out
        if (isLockedOut(trackingKey)) {
            long minutesLeft = getLockoutMinutesRemaining(trackingKey);
            showErrorMessage("Account locked. Try again in " + minutesLeft + " minutes.");
            auditDAO.logLogin(username, false);
            return;
        }

        loginButton.setDisable(true);
        showInfoMessage("Logging in...");

        javafx.concurrent.Task<User> loginTask = new javafx.concurrent.Task<>() {
            @Override
            protected User call() throws Exception {
                return userDAO.authenticate(username, password);
            }

            @Override
            protected void succeeded() {
                User user = getValue();
                if (user != null) {
                    clearLoginTracking(trackingKey);
                    SessionManager.setCurrentUser(user);
                    auditDAO.logLogin(username, true);
                    com.saitech.pos.util.LicenseManager.checkAndNotifyExpiry();
                    loadMainScreen();
                } else {
                    loginButton.setDisable(false);
                    handleFailedLogin(username, trackingKey);
                }
            }

            @Override
            protected void failed() {
                loginButton.setDisable(false);
                logger.error("Login task failed", getException());
                messageLabel.setText("System error during login.");
            }
        };

        AppExecutor.runTask(loginTask);
    }

    private void handleFailedLogin(String username, String trackingKey) {
        cleanupStaleLoginTracking();
        int attempts = failedAttempts.getOrDefault(trackingKey, 0) + 1;
        failedAttempts.put(trackingKey, attempts);
        lastAttemptAt.put(trackingKey, LocalDateTime.now());
        auditDAO.logLogin(username, false);

        int remaining = Constants.MAX_LOGIN_ATTEMPTS - attempts;
        if (remaining <= 0) {
            lockoutUntil.put(trackingKey, LocalDateTime.now().plusMinutes(Constants.LOGIN_LOCKOUT_MINUTES));
            showErrorMessage("Too many failed attempts. Account locked for " +
                    Constants.LOGIN_LOCKOUT_MINUTES + " minutes.");
        } else if (remaining <= 2) {
            showErrorMessage("Invalid credentials. " + remaining + " attempts remaining.");
        } else {
            showErrorMessage("Invalid username or password");
        }
    }

    private void showErrorMessage(String msg) {
        updateMessageUI(msg, "login-message-error");
    }

    private void showInfoMessage(String msg) {
        updateMessageUI(msg, "login-message-info");
    }

    private void updateMessageUI(String msg, String styleClass) {
        Platform.runLater(() -> {
            messageLabel.setText(msg);
            messageLabel.getStyleClass().removeAll("login-message-error", "login-message-info");
            messageLabel.getStyleClass().add(styleClass);
        });
    }

    private boolean isLockedOut(String trackingKey) {
        LocalDateTime until = lockoutUntil.get(trackingKey);
        if (until == null) return false;
        if (LocalDateTime.now().isAfter(until)) {
            clearLoginTracking(trackingKey);
            return false;
        }
        return true;
    }

    private long getLockoutMinutesRemaining(String trackingKey) {
        LocalDateTime until = lockoutUntil.get(trackingKey);
        if (until == null) return 0;
        return java.time.Duration.between(LocalDateTime.now(), until).toMinutes() + 1;
    }

    private void clearLoginTracking(String trackingKey) {
        failedAttempts.remove(trackingKey);
        lockoutUntil.remove(trackingKey);
        lastAttemptAt.remove(trackingKey);
    }

    private void cleanupStaleLoginTracking() {
        LocalDateTime cutoff = LocalDateTime.now().minus(LOGIN_TRACKING_TTL);
        lastAttemptAt.entrySet().removeIf(entry -> entry.getValue().isBefore(cutoff));
        failedAttempts.keySet().removeIf(key -> !lastAttemptAt.containsKey(key));
        lockoutUntil.entrySet().stream()
                .filter(entry -> LocalDateTime.now().isAfter(entry.getValue()))
                .map(Map.Entry::getKey)
                .toList()
                .forEach(this::clearLoginTracking);

        if (lastAttemptAt.size() > MAX_TRACKED_LOGINS) {
            lastAttemptAt.entrySet().stream()
                    .sorted(Map.Entry.comparingByValue(Comparator.naturalOrder()))
                    .limit(lastAttemptAt.size() - MAX_TRACKED_LOGINS)
                    .map(Map.Entry::getKey)
                    .toList()
                    .forEach(this::clearLoginTracking);
        }
    }

    private String normalizeTrackingKey(String username) {
        return username == null ? "" : username.trim().toLowerCase(Locale.ROOT);
    }

    private void loadMainScreen() {
        try {
            if (loginButton.getScene() == null || loginButton.getScene().getWindow() == null) {
                logger.warn("LoginButton or Scene is disconnected. Aborting main screen load.");
                return;
            }
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/main.fxml"));
            loader.setClassLoader(getClass().getClassLoader());
            Parent root = loader.load();
            Stage stage = (Stage) loginButton.getScene().getWindow();
            if (stage == null) return;
            
            Scene scene = UiUtil.createStyledScene(getClass(), root);
            stage.setScene(scene);
            stage.setMaximized(true);
            stage.show();
        } catch (IOException e) {
            logger.error("Error loading main application screen", e);
            messageLabel.setText("Error loading application");
        }
    }

}
