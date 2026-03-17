package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.SessionManager;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.ResourceBundle;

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

    private UserDAO userDAO = new UserDAO();
    private AuditDAO auditDAO = new AuditDAO();
    private CompanySettingsDAO settingsDAO = new CompanySettingsDAO();

    // Track failed login attempts per username
    private static final Map<String, Integer> failedAttempts = new HashMap<>();
    private static final Map<String, LocalDateTime> lockoutUntil = new HashMap<>();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadBranding();
    }

    private void loadBranding() {
        CompanySettings cs = settingsDAO.getSettings();
        if (cs != null && cs.getPharmacyName() != null) {
            appNameLabel.setText(cs.getPharmacyName());
        }
    }

    @FXML
    void handleLogin() {
        String username = usernameField.getText().trim();
        String password = passwordField.getText().trim();

        if (username.isEmpty() || password.isEmpty()) {
            messageLabel.setText("Please enter username and password");
            messageLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: 600;");
            return;
        }

        // Check if account is locked out
        if (isLockedOut(username)) {
            long minutesLeft = getLockoutMinutesRemaining(username);
            messageLabel.setText("Account locked. Try again in " + minutesLeft + " minutes.");
            messageLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: 600;");
            auditDAO.logLogin(username, false);
            return;
        }

        messageLabel.setText("Logging in...");
        messageLabel.setStyle("-fx-text-fill: -t-primary; -fx-font-weight: 600;");
        loginButton.setDisable(true);

        javafx.concurrent.Task<User> loginTask = new javafx.concurrent.Task<>() {
            @Override
            protected User call() throws Exception {
                return userDAO.authenticate(username, password);
            }

            @Override
            protected void succeeded() {
                User user = getValue();
                if (user != null) {
                    failedAttempts.remove(username);
                    lockoutUntil.remove(username);
                    SessionManager.setCurrentUser(user);
                    auditDAO.logLogin(username, true);
                    loadMainScreen();
                } else {
                    loginButton.setDisable(false);
                    handleFailedLogin(username);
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

    private void handleFailedLogin(String username) {
        int attempts = failedAttempts.getOrDefault(username, 0) + 1;
        failedAttempts.put(username, attempts);
        auditDAO.logLogin(username, false);

        int remaining = Constants.MAX_LOGIN_ATTEMPTS - attempts;
        if (remaining <= 0) {
            lockoutUntil.put(username, LocalDateTime.now().plusMinutes(Constants.LOGIN_LOCKOUT_MINUTES));
            messageLabel.setText("Too many failed attempts. Account locked for " +
                    Constants.LOGIN_LOCKOUT_MINUTES + " minutes.");
        } else if (remaining <= 2) {
            messageLabel.setText("Invalid credentials. " + remaining + " attempts remaining.");
        } else {
            messageLabel.setText("Invalid username or password");
        }
        messageLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: 600;");
    }

    private boolean isLockedOut(String username) {
        LocalDateTime until = lockoutUntil.get(username);
        if (until == null) return false;
        if (LocalDateTime.now().isAfter(until)) {
            lockoutUntil.remove(username);
            failedAttempts.remove(username);
            return false;
        }
        return true;
    }

    private long getLockoutMinutesRemaining(String username) {
        LocalDateTime until = lockoutUntil.get(username);
        if (until == null) return 0;
        return java.time.Duration.between(LocalDateTime.now(), until).toMinutes() + 1;
    }

    private void loadMainScreen() {
        try {
            if (loginButton.getScene() == null || loginButton.getScene().getWindow() == null) {
                logger.warn("LoginButton or Scene is disconnected. Aborting main screen load.");
                return;
            }
            Parent root = FXMLLoader.load(getClass().getResource("/fxml/main.fxml"));
            Stage stage = (Stage) loginButton.getScene().getWindow();
            if (stage == null) return;
            
            Scene scene = new Scene(root);
            scene.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());
            stage.setScene(scene);
            stage.setMaximized(true);
            stage.show();
        } catch (IOException e) {
            logger.error("Error loading main application screen", e);
            messageLabel.setText("Error loading application");
        }
    }

}