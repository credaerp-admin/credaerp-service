package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.LicenseManager;
import com.saitech.pos.model.User;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.SessionManager;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;
import java.io.IOException;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ResourceBundle;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class MainController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(MainController.class);

    @FXML private Label dateLabel;
    @FXML private Label userLabel;
    @FXML private Label inventoryLabel;
    @FXML private Label saleLabel;
    @FXML private Label purchaseLabel;
    @FXML private Label expiryLabel;
    @FXML private Label pharmacyNameLabel;
    @FXML private Label licenseStatusLabel;
    @FXML private Label sidebarBrandLabel;
    @FXML private Label versionLabel;
    @FXML private StackPane contentArea;
    @FXML private VBox navMenu;

    private DashboardDAO dashboardDAO = new DashboardDAO();
    private AuditDAO auditDAO = new AuditDAO();
    private CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    
    private Timeline clock;
    private Timeline sessionTimeline;
    private boolean isLoggedOut = false;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        updateDateTime();
        updateQuickStats();
        loadUserInfo();
        javafx.application.Platform.runLater(this::loadPharmacyBranding);
        checkLicenseStatus();
        applyRoleBasedAccess();
        showDashboard();

        // Refresh quick stats every 60 seconds + check session
        sessionTimeline = new Timeline(new KeyFrame(Duration.minutes(1), e -> {
            updateQuickStats();
            checkLicenseStatus();
            SessionManager.touchSession();
            checkSessionTimeout();
        }));
        sessionTimeline.setCycleCount(Animation.INDEFINITE);
        sessionTimeline.play();

        // Register global keyboard shortcuts after scene is ready
        javafx.application.Platform.runLater(this::registerGlobalShortcuts);
    }

    private void updateDateTime() {
        clock = new Timeline(new KeyFrame(Duration.ZERO, e -> {
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
            dateLabel.setText(LocalDateTime.now().format(formatter));
        }), new KeyFrame(Duration.seconds(1)));
        clock.setCycleCount(Animation.INDEFINITE);
        clock.play();
    }

    private void loadUserInfo() {
        User user = SessionManager.getCurrentUser();
        if (user != null) {
            userLabel.setText("👤 " + user.getFullName() + " (" + user.getRole() + ")");
        }
    }

    /**
     * Load pharmacy name from CompanySettings for branding
     */
    private void loadPharmacyBranding() {
        javafx.concurrent.Task<CompanySettings> loadTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() throws Exception {
                return companySettingsDAO.getSettings();
            }
        };

        loadTask.setOnSucceeded(e -> {
            CompanySettings cs = loadTask.getValue();
            if (cs != null) {
                String pharmacyName = cs.getPharmacyName();
                if (pharmacyNameLabel != null) {
                    pharmacyNameLabel.setText("🏥 " + pharmacyName);
                }
                if (sidebarBrandLabel != null) {
                    sidebarBrandLabel.setText(pharmacyName);
                }
            }
        });

        if (versionLabel != null) {
            versionLabel.setText("Version 2.1.0-PRO");
        }
        
        AppExecutor.runTask(loadTask);
    }

    /**
     * Check license status and update the UI label
     */
    private void checkLicenseStatus() {
        if (licenseStatusLabel == null) return;
        
        LicenseInfo license = LicenseManager.getLicenseInfo();
        if (license == null) {
            licenseStatusLabel.setText("⚠️ NO LICENSE");
            licenseStatusLabel.setStyle("-fx-text-fill: -t-danger;");
            return;
        }

        long days = license.getDaysRemaining();
        if (days <= 0) {
            licenseStatusLabel.setText("❌ LICENSE EXPIRED");
            licenseStatusLabel.setStyle("-fx-text-fill: -t-danger;");
        } else if (days <= 30) {
            licenseStatusLabel.setText("⌛ RENEW SOON: " + days + " DAYS");
            licenseStatusLabel.setStyle("-fx-text-fill: -t-warning;");
        } else {
            // Only show detailed status if it's "safe" but keep it professional
            licenseStatusLabel.setText("✅ Licensed to: " + license.getPharmacyName());
            licenseStatusLabel.setStyle("-fx-text-fill: -color-primary;");
        }
    }

    /**
     * Apply role-based access — disable/hide nav items based on user role
     */
    private void applyRoleBasedAccess() {
        if (navMenu == null) {
            logger.warn("navMenu is null, cannot apply role-based access.");
            return;
        }
        User user = SessionManager.getCurrentUser();
        if (user == null) {
            logger.warn("Current user is null in SessionManager. Security logic skipped.");
            return;
        }

        String role = user.getRole();
        logger.info("Applying role-based access for user: {} with role: {}", user.getUsername(), role);

        // Find nav buttons and disable based on role
        navMenu.getChildren().forEach(node -> {
            if (node instanceof Button) {
                Button btn = (Button) node;
                String text = btn.getText();
                if (text == null) return;
                
                text = text.trim();
                logger.debug("Checking nav button: '{}'", text);

                if (text.contains("Settings")) {
                    boolean canSettings = SessionManager.isAdmin();
                    btn.setDisable(!canSettings);
                    btn.setOpacity(canSettings ? 1.0 : 0.6);
                    logger.debug("Button 'Settings' access: {}", canSettings);
                } else if (text.contains("Purchase")) {
                    boolean canManage = SessionManager.isManager();
                    btn.setDisable(!canManage);
                    btn.setOpacity(canManage ? 1.0 : 0.6);
                    logger.debug("Button 'Purchase' access: {}", canManage);
                } else if (text.contains("Reports")) {
                    boolean canManage = SessionManager.isManager();
                    btn.setDisable(!canManage);
                    btn.setOpacity(canManage ? 1.0 : 0.6);
                    logger.debug("Button 'Reports' access: {}", canManage);
                } else if (text.contains("Inventory")) {
                    boolean canInventory = SessionManager.hasAccess("INVENTORY");
                    btn.setDisable(!canInventory);
                    btn.setOpacity(canInventory ? 1.0 : 0.6);
                    logger.debug("Button 'Inventory' access: {}", canInventory);
                } else {
                    // POS, Dashboard, Customers, Vendors — fully accessible
                    btn.setDisable(false);
                    btn.setOpacity(1.0);
                }
            }
        });
    }

    private void checkSessionTimeout() {
        if (!SessionManager.isLoggedIn() && !isLoggedOut) {
            javafx.application.Platform.runLater(() -> {
                if (isLoggedOut) return;
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Session Expired");
                alert.setHeaderText("Your session has expired due to inactivity.");
                alert.setContentText("Please log in again to continue.");
                alert.showAndWait();
                logout();
            });
        }
    }

    private void updateQuickStats() {
        javafx.concurrent.Task<DashboardStats> statsTask = new javafx.concurrent.Task<>() {
            @Override
            protected DashboardStats call() throws Exception {
                return dashboardDAO.getDashboardStats();
            }
        };

        statsTask.setOnSucceeded(e -> {
            DashboardStats stats = statsTask.getValue();
            if (stats != null) {
                inventoryLabel.setText("📦 Stock: " + stats.getTotalItems() + "/" + stats.getLowStockItems());
                saleLabel.setText("💰 Today: Rs. " + String.format("%,.0f", stats.getTodaySale()));
                purchaseLabel.setText("📥 Purchase: Rs. " + String.format("%,.0f", stats.getTodayPurchase()));
                expiryLabel.setText("⚠️ Expiring: " + stats.getExpiringSoonItems());
            }
        });

        statsTask.setOnFailed(e -> {
            logger.warn("Error refreshing quick stats: {}", statsTask.getException().getMessage());
        });

        AppExecutor.runTask(statsTask);
    }

    @FXML
    private void showDashboard() {
        SessionManager.touchSession();
        loadView("dashboard.fxml");
    }

    @FXML
    private void showPOS() {
        SessionManager.touchSession();
        loadView("pos.fxml");
    }

    @FXML
    private void showInventory() {
        SessionManager.touchSession();
        loadView("inventory.fxml");
    }

    @FXML
    private void showPurchase() {
        SessionManager.touchSession();
        loadView("purchase.fxml");
    }

    @FXML
    private void showReports() {
        SessionManager.touchSession();
        loadView("reports.fxml");
    }

    @FXML
    private void showClinical() {
        SessionManager.touchSession();
        loadView("clinical.fxml");
    }

    @FXML
    private void showIntelligence() {
        SessionManager.touchSession();
        loadView("inventory_intelligence.fxml");
    }

    @FXML
    private void showMasters() {
        SessionManager.touchSession();
        loadView("masters.fxml");
    }

    @FXML
    private void showCustomers() {
        SessionManager.touchSession();
        loadView("customer.fxml");
    }

    @FXML
    private void showVendors() {
        SessionManager.touchSession();
        loadView("vendor.fxml");
    }

    @FXML
    private void logout() {
        if (isLoggedOut) return;
        isLoggedOut = true;

        if (clock != null) clock.stop();
        if (sessionTimeline != null) sessionTimeline.stop();

        auditDAO.log("app_user",
                SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 0,
                "LOGOUT", "User logged out");
        SessionManager.logout();
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/login.fxml"));
            Parent loginView = loader.load();
            if (contentArea.getScene() != null) {
                contentArea.getScene().setRoot(loginView);
            }
        } catch (IOException e) {
            logger.error("Error loading login view during logout", e);
        }
    }

    private void loadView(String fxml) {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/" + fxml));
            Parent view = loader.load();
            contentArea.getChildren().setAll(view);
        } catch (IOException e) {
            logger.error("Error loading FXML view: {}", fxml, e);
        }
    }

    /**
     * Register global keyboard shortcuts on the scene.
     * F1=POS, F2=Purchase, F5=Customers, F8=Reports, F9=Inventory, Ctrl+L=Logout
     */
    private void registerGlobalShortcuts() {
        if (contentArea.getScene() == null) return;

        contentArea.getScene().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (isLoggedOut) return;
            SessionManager.touchSession();

            switch (event.getCode()) {
                case F1:
                    showPOS();
                    event.consume();
                    break;
                case F2:
                    showPurchase();
                    event.consume();
                    break;
                case F5:
                    showCustomers();
                    event.consume();
                    break;
                case F8:
                    showReports();
                    event.consume();
                    break;
                case F9:
                    showInventory();
                    event.consume();
                    break;
                case L:
                    if (event.isControlDown()) {
                        logout();
                        event.consume();
                    }
                    break;
                default:
                    break;
            }
        });
        logger.info("Global keyboard shortcuts registered (F1-F9, Ctrl+L)");
    }
}