package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.User;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.FeatureFlags;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.stage.Stage;

import java.io.IOException;
import java.net.URL;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Comparator;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.concurrent.ConcurrentHashMap;

import com.saitech.pos.dao.CompanySettingsDAO;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * LoginController — Enterprise Authentication Portal
 *
 * Manages three authentication states:
 *   LOGIN         — primary credential form
 *   FORGOT        — administrator reset instructions
 *   LOCKED        — account lockout with countdown
 *
 * Features:
 *   - Async branding load from BusinessProfile/TenantContext
 *   - Async DB health check indicator
 *   - Caps Lock detection on password field
 *   - Password show/hide toggle (PasswordField ↔ TextField)
 *   - Attempt dots (visual feedback for remaining attempts)
 *   - Lockout countdown label
 *   - Clean state transitions (visible/managed toggling)
 *   - Keyboard: Enter = submit, Esc = back to login
 */
public class LoginController implements Initializable {

    private static final Logger logger = LoggerFactory.getLogger(LoginController.class);

    // ─── Auth State Enum ───────────────────────────────────────────────────────
    private enum AuthState { LOGIN, FORGOT, LOCKED }

    // ─── FXML Bindings — Left Panel ────────────────────────────────────────────
    @FXML private Label verticalIconLabel;
    @FXML private ImageView brandLogoImage;
    @FXML private Label appNameLabel;
    @FXML private Label taglineLabel;
    @FXML private Label customerFeatureLabel;
    @FXML private Label dbHealthLabel;
    @FXML private Label sysHealthLabel;
    @FXML private HBox mainCard;
    @FXML private Rectangle mainCardClip;

    // ─── FXML Bindings — Right Panel Cards ────────────────────────────────────
    @FXML private VBox loginCard;
    @FXML private VBox forgotCard;
    @FXML private VBox lockedCard;

    // ─── FXML Bindings — Login Form Controls ──────────────────────────────────
    @FXML private TextField usernameField;
    @FXML private PasswordField passwordField;
    @FXML private TextField passwordVisible;
    @FXML private Button togglePasswordBtn;
    @FXML private Button loginButton;
    @FXML private Button forgotPasswordLink;
    @FXML private Label messageLabel;
    @FXML private Label capsLockWarning;

    // ─── FXML Bindings — Attempt Indicator ────────────────────────────────────
    @FXML private HBox attemptIndicator;
    @FXML private Label attemptDot1;
    @FXML private Label attemptDot2;
    @FXML private Label attemptDot3;
    @FXML private Label attemptDotLabel;

    // ─── FXML Bindings — Locked Card ──────────────────────────────────────────
    @FXML private Label lockoutCountdown;

    // ─── FXML Bindings — Footer ───────────────────────────────────────────────
    @FXML private Label versionLabel;

    // ─── DAOs ─────────────────────────────────────────────────────────────────
    private final UserDAO userDAO = new UserDAO();
    private final AuditDAO auditDAO = new AuditDAO();

    // ─── Security Tracking (static → shared across instances) ─────────────────
    private static final Map<String, Integer>       failedAttempts  = new ConcurrentHashMap<>();
    private static final Map<String, LocalDateTime> lockoutUntil    = new ConcurrentHashMap<>();
    private static final Map<String, LocalDateTime> lastAttemptAt   = new ConcurrentHashMap<>();
    private static final Duration  LOGIN_TRACKING_TTL   = Duration.ofHours(24);
    private static final int       MAX_TRACKED_LOGINS   = 5000;

    // ─── UI State ─────────────────────────────────────────────────────────────
    private boolean passwordShowing = false;
    private AuthState currentState  = AuthState.LOGIN;

    // ═══════════════════════════════════════════════════════════════════════════
    //  INITIALIZE
    // ═══════════════════════════════════════════════════════════════════════════

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        bindMainCardClip();
        setupKeyboardHandlers();
        applyPackagedProductBranding();
        loadBrandingAsync();
        initializeHealthIndicators();
        checkDbHealthAsync();
        hideMessage();
        if (versionLabel != null) {
            versionLabel.setText(FeatureFlags.getBrandName() + " v" + Constants.APP_VERSION + "  ·  © 2026 SAI TECH");
        }
    }

    /** Keep the rounded clipping in sync if the login card is resized. */
    private void bindMainCardClip() {
        if (mainCard == null || mainCardClip == null) return;
        mainCardClip.widthProperty().bind(mainCard.widthProperty());
        mainCardClip.heightProperty().bind(mainCard.heightProperty());
    }

    /** Apply product branding immediately so a vertical build never flashes CredaERP defaults. */
    private void applyPackagedProductBranding() {
        com.saitech.pos.model.ProductProfile product = FeatureFlags.getProductProfile();
        if (product == null) return;
        com.saitech.pos.model.BusinessProfile cachedProfile = TenantContext.getBusinessProfile();
        String clientName = cachedProfile == null ? null : cachedProfile.getBusinessName();
        if (clientName == null || clientName.isBlank()) clientName = product.getDisplayName();
        if (appNameLabel != null) appNameLabel.setText(clientName);
        if (taglineLabel != null) taglineLabel.setText(product.getTagline());
        loadProductLogo(product);
    }

    /** Applies the initial visual state through the JavaFX style-class list. */
    private void initializeHealthIndicators() {
        if (dbHealthLabel != null) {
            dbHealthLabel.getStyleClass().removeAll(
                    "login-health-checking", "login-health-ok", "login-health-error");
            dbHealthLabel.getStyleClass().add("login-health-checking");
        }
        if (sysHealthLabel != null) {
            sysHealthLabel.getStyleClass().removeAll(
                    "login-health-checking", "login-health-ok", "login-health-error", "login-system-ready");
            sysHealthLabel.getStyleClass().add("login-system-ready");
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  KEYBOARD SHORTCUTS
    // ═══════════════════════════════════════════════════════════════════════════

    private void setupKeyboardHandlers() {
        // Caps Lock detection on both password fields
        passwordField.addEventFilter(KeyEvent.ANY, this::detectCapsLock);
        passwordVisible.addEventFilter(KeyEvent.ANY, this::detectCapsLock);

        // Escape key: return to login state from any other state
        passwordField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) handleBackToLogin();
        });
        passwordVisible.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) handleBackToLogin();
        });
        usernameField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE) handleBackToLogin();
            if (e.getCode() == KeyCode.ENTER || e.getCode() == KeyCode.TAB) {
                if (passwordShowing) {
                    passwordVisible.requestFocus();
                } else {
                    passwordField.requestFocus();
                }
                e.consume();
            }
        });
    }

    private void detectCapsLock(KeyEvent event) {
        boolean capsOn = false;
        try {
            capsOn = java.awt.Toolkit.getDefaultToolkit().getLockingKeyState(java.awt.event.KeyEvent.VK_CAPS_LOCK);
        } catch (Throwable t) {
            // Fallback for headless environments or unsupported platforms
        }
        final boolean finalCapsOn = capsOn;
        Platform.runLater(() -> {
            capsLockWarning.setVisible(finalCapsOn);
            capsLockWarning.setManaged(finalCapsOn);
        });
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  ASYNC BRANDING LOAD
    // ═══════════════════════════════════════════════════════════════════════════

    private void loadBrandingAsync() {
        javafx.concurrent.Task<com.saitech.pos.model.BusinessProfile> task =
                new javafx.concurrent.Task<>() {
                    @Override
                    protected com.saitech.pos.model.BusinessProfile call() {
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
                            String clientName = bp.getBusinessName();
                            if (clientName == null || clientName.isBlank()) {
                                clientName = FeatureFlags.getBrandName();
                            }
                            appNameLabel.setText(clientName);
                            taglineLabel.setText(FeatureFlags.getProductTagline());
                            loadProductLogo(FeatureFlags.getProductProfile());
                            verticalIconLabel.setText(bp.getEffectiveIcon());
                            String term = bp.getVertical().getCustomerTerm();
                            customerFeatureLabel.setText("✓   " + term + " Billing Compliance");
                        }
                    }

                    @Override
                    protected void failed() {
                        logger.warn("Failed to load login branding", getException());
                    }
                };
        AppExecutor.runTask(task);
    }

    private void loadProductLogo(com.saitech.pos.model.ProductProfile product) {
        try {
            String location = com.saitech.pos.util.BrandingLogoService.effectiveLogoLocation();
            if (brandLogoImage != null) {
                Image image = com.saitech.pos.util.BrandingLogoService.loadImage(location, 1024, 1024);
                if (image == null) {
                    logger.warn("Custom logo could not be decoded from {}; using packaged logo", location);
                    image = com.saitech.pos.util.BrandingLogoService.loadImage(
                            com.saitech.pos.util.BrandingLogoService.defaultLogoLocation(), 1024, 1024);
                }
                if (image == null) return;
                brandLogoImage.setImage(image);
                brandLogoImage.setViewport(null);
            }
        } catch (RuntimeException ex) {
            logger.warn("Could not load effective tenant logo", ex);
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  ASYNC DB HEALTH CHECK
    // ═══════════════════════════════════════════════════════════════════════════

    private void checkDbHealthAsync() {
        javafx.concurrent.Task<Boolean> task = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                return DatabaseUtil.isConnectionHealthy();
            }

            @Override
            protected void succeeded() {
                boolean healthy = getValue();
                Platform.runLater(() -> {
                    if (healthy) {
                        dbHealthLabel.setText("● Database");
                        dbHealthLabel.getStyleClass().removeAll(
                                "login-health-checking", "login-health-error");
                        dbHealthLabel.getStyleClass().add("login-health-ok");
                    } else {
                        dbHealthLabel.setText("● Database");
                        dbHealthLabel.getStyleClass().removeAll(
                                "login-health-checking", "login-health-ok");
                        dbHealthLabel.getStyleClass().add("login-health-error");
                    }
                });
            }

            @Override
            protected void failed() {
                Platform.runLater(() -> {
                    dbHealthLabel.setText("● Database");
                    dbHealthLabel.getStyleClass().removeAll(
                            "login-health-checking", "login-health-ok");
                    dbHealthLabel.getStyleClass().add("login-health-error");
                });
            }
        };
        AppExecutor.runTask(task);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  PASSWORD VISIBILITY TOGGLE
    // ═══════════════════════════════════════════════════════════════════════════

    @FXML
    void handleTogglePassword() {
        if (!passwordShowing) {
            // Switch to visible
            passwordVisible.setText(passwordField.getText());
            passwordField.setVisible(false);
            passwordField.setManaged(false);
            passwordVisible.setVisible(true);
            passwordVisible.setManaged(true);
            togglePasswordBtn.setText("🙈");
            passwordShowing = true;
            passwordVisible.positionCaret(passwordVisible.getText().length());
            passwordVisible.requestFocus();
        } else {
            // Switch back to hidden
            passwordField.setText(passwordVisible.getText());
            passwordVisible.setVisible(false);
            passwordVisible.setManaged(false);
            passwordField.setVisible(true);
            passwordField.setManaged(true);
            togglePasswordBtn.setText("👁");
            passwordShowing = false;
            passwordField.positionCaret(passwordField.getText().length());
            passwordField.requestFocus();
        }
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  STATE TRANSITIONS
    // ═══════════════════════════════════════════════════════════════════════════

    private void changeState(AuthState newState) {
        currentState = newState;

        // Hide all cards first
        setCardVisible(loginCard, false);
        setCardVisible(forgotCard, false);
        setCardVisible(lockedCard, false);

        // Show the target card
        switch (newState) {
            case LOGIN   -> setCardVisible(loginCard,  true);
            case FORGOT  -> setCardVisible(forgotCard, true);
            case LOCKED  -> setCardVisible(lockedCard, true);
        }
    }

    private void setCardVisible(VBox card, boolean visible) {
        card.setVisible(visible);
        card.setManaged(visible);
    }

    @FXML
    void handleForgotPassword() {
        changeState(AuthState.FORGOT);
    }

    @FXML
    void handleBackToLogin() {
        hideMessage();
        changeState(AuthState.LOGIN);
        usernameField.requestFocus();
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  LOGIN HANDLER
    // ═══════════════════════════════════════════════════════════════════════════

    @FXML
    void handleLogin() {
        String username     = usernameField.getText().trim();
        String trackingKey  = normalizeTrackingKey(username);
        String password     = passwordShowing
                ? passwordVisible.getText()
                : passwordField.getText();

        cleanupStaleLoginTracking();

        if (username.isEmpty() || password.isEmpty()) {
            showErrorMessage("Please enter your username and password.");
            return;
        }

        // Check lockout
        if (isLockedOut(trackingKey)) {
            long minutesLeft = getLockoutMinutesRemaining(trackingKey);
            lockoutCountdown.setText("Account locked. Please wait " + minutesLeft + " minute(s) before trying again.");
            auditDAO.logLogin(username, false);
            changeState(AuthState.LOCKED);
            return;
        }

        loginButton.setDisable(true);
        loginButton.setText("Signing in…");
        showInfoMessage("Authenticating, please wait…");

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
                    com.saitech.pos.service.OwnerReportScheduler.start();
                    loadMainScreen();
                } else {
                    loginButton.setDisable(false);
                    loginButton.setText("SIGN IN  →");
                    handleFailedLogin(username, trackingKey);
                }
            }

            @Override
            protected void failed() {
                Platform.runLater(() -> {
                    loginButton.setDisable(false);
                    loginButton.setText("SIGN IN  →");
                    logger.error("Login task failed", getException());
                    showErrorMessage("A system error occurred. Please try again.");
                });
            }
        };

        AppExecutor.runTask(loginTask);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  FAILED LOGIN HANDLING
    // ═══════════════════════════════════════════════════════════════════════════

    private void handleFailedLogin(String username, String trackingKey) {
        cleanupStaleLoginTracking();
        int attempts  = failedAttempts.getOrDefault(trackingKey, 0) + 1;
        failedAttempts.put(trackingKey, attempts);
        lastAttemptAt.put(trackingKey, LocalDateTime.now());
        auditDAO.logLogin(username, false);

        int remaining = Constants.MAX_LOGIN_ATTEMPTS - attempts;

        if (remaining <= 0) {
            lockoutUntil.put(trackingKey,
                    LocalDateTime.now().plusMinutes(Constants.LOGIN_LOCKOUT_MINUTES));
            lockoutCountdown.setText(
                    "Account locked for " + Constants.LOGIN_LOCKOUT_MINUTES + " minutes due to too many failed attempts.");
            changeState(AuthState.LOCKED);
        } else {
            // Show attempt dots and error
            updateAttemptDots(remaining);
            if (remaining <= 2) {
                showErrorMessage("Invalid credentials. " + remaining + " attempt(s) remaining before lockout.");
            } else {
                showErrorMessage("Invalid username or password. Please try again.");
            }
        }
    }

    /**
     * Updates the attempt dots indicator.
     * Dots turn red (used) for each failed attempt, remaining dots are grey.
     */
    private void updateAttemptDots(int remaining) {
        int used = Constants.MAX_LOGIN_ATTEMPTS - remaining;

        Label[] dots = { attemptDot1, attemptDot2, attemptDot3 };
        for (int i = 0; i < dots.length && i < Constants.MAX_LOGIN_ATTEMPTS; i++) {
            dots[i].getStyleClass().removeAll("login-attempt-used");
            if (i < used) {
                dots[i].getStyleClass().add("login-attempt-used");
            }
        }

        attemptDotLabel.setText(remaining + " attempt" + (remaining == 1 ? "" : "s") + " remaining");
        attemptIndicator.setVisible(true);
        attemptIndicator.setManaged(true);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  MESSAGE UI HELPERS
    // ═══════════════════════════════════════════════════════════════════════════

    private void showErrorMessage(String msg) {
        updateMessageUI(msg, "login-message-error");
    }

    private void showInfoMessage(String msg) {
        updateMessageUI(msg, "login-message-info");
    }

    private void updateMessageUI(String msg, String styleClass) {
        Platform.runLater(() -> {
            messageLabel.setText(msg);
            messageLabel.getStyleClass().removeAll(
                    "login-message-error", "login-message-info", "login-message-success");
            messageLabel.getStyleClass().add(styleClass);
            messageLabel.setVisible(true);
            messageLabel.setManaged(true);
        });
    }

    private void hideMessage() {
        messageLabel.setText("");
        messageLabel.setVisible(false);
        messageLabel.setManaged(false);
        attemptIndicator.setVisible(false);
        attemptIndicator.setManaged(false);
    }

    // ═══════════════════════════════════════════════════════════════════════════
    //  LOCKOUT HELPERS
    // ═══════════════════════════════════════════════════════════════════════════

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
        lastAttemptAt.entrySet().removeIf(e -> e.getValue().isBefore(cutoff));
        failedAttempts.keySet().removeIf(k -> !lastAttemptAt.containsKey(k));
        lockoutUntil.entrySet().stream()
                .filter(e -> LocalDateTime.now().isAfter(e.getValue()))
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

    // ═══════════════════════════════════════════════════════════════════════════
    //  NAVIGATION: LOAD MAIN SCREEN
    // ═══════════════════════════════════════════════════════════════════════════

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
        } catch (IOException | RuntimeException e) {
            logger.error("Error loading main application screen", e);
            Platform.runLater(() -> showErrorMessage("Error loading application. Please restart."));
        }
    }
}
