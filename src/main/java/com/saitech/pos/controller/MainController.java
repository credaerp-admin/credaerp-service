package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.DashboardDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.DayClosure;
import com.saitech.pos.model.LicenseFeature;
import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.model.LicenseInfo;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.LicenseManager;
import com.saitech.pos.model.User;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TrainingModeService;
import com.saitech.pos.util.FeatureFlags;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.model.BusinessProfile;
import javafx.animation.Animation;
import javafx.animation.KeyFrame;
import javafx.animation.Timeline;
import javafx.fxml.FXML;
import javafx.fxml.FXMLLoader;
import javafx.fxml.Initializable;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.ToggleButton;
import javafx.scene.Cursor;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import java.nio.file.Path;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.stage.Modality;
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
    private static volatile MainController activeController;

    @FXML private Label dateLabel;
    @FXML private Label userLabel;
    @FXML private Label inventoryLabel;
    @FXML private Label saleLabel;
    @FXML private Label purchaseLabel;
    @FXML private Label expiryLabel;
    @FXML private Label customersLabel;
    @FXML private Label vendorsLabel;
    @FXML private Label pharmacyNameLabel;
    @FXML private Label licenseStatusLabel;
    @FXML private Button licenseRenewalBtn;
    @FXML private Label sidebarBrandLabel;
    @FXML private Label sidebarIconLabel;
    @FXML private ImageView sidebarBrandLogo;
    @FXML private Label sidebarSubtitleLabel;
    @FXML private Label taglineLabel;
    @FXML private Label statusBarVersionLabel;
    @FXML private Label versionLabel;
    @FXML private Label environmentLabel;
    @FXML private Label trainingModeBadge;
    @FXML private Button updateBtn;
    @FXML private StackPane contentArea;
    @FXML private VBox navMenu;
    @FXML private ToggleButton trainingModeToggle;
    @FXML private Button posNavBtn;
    @FXML private Button inventoryNavBtn;
    @FXML private Button purchaseNavBtn;
    @FXML private Button advanceOrderNavBtn;
    @FXML private Button deliveryChallanNavBtn;
    @FXML private Button gstFilingNavBtn;
    @FXML private Button reportsNavBtn;
    @FXML private Button clinicalNavBtn;
    @FXML private Button intelligenceNavBtn;
    @FXML private Button eodNavBtn;
    @FXML private Button yearEndNavBtn;
    @FXML private Button supportNavBtn;
    @FXML private Button eInvoiceNavBtn;
    @FXML private Button caDashboardNavBtn;
    @FXML private Button journalVoucherNavBtn;
    @FXML private Button businessChatNavBtn;
    @FXML private Button customersNavBtn;
    @FXML private Button vendorsNavBtn;
    @FXML private Button mastersNavBtn;
    @FXML private Button mobileAppNavBtn;
    @FXML private Button retailAssistantNavBtn;
    @FXML private StackPane assistantLayer;
    @FXML private StackPane assistantPanel;
    @FXML private Button assistantFab;
    @FXML private Label assistantFabIcon;

    // ── Accordion section groups and their chevron indicators ──
    @FXML private VBox coreSalesGroup;
    @FXML private VBox operationsGroup;
    @FXML private VBox financialsGroup;
    @FXML private VBox insightsGroup;
    @FXML private VBox maintenanceGroup;
    @FXML private Label coreSalesChevron;
    @FXML private Label operationsChevron;
    @FXML private Label financialsChevron;
    @FXML private Label insightsChevron;
    @FXML private Label maintenanceChevron;

    private DashboardDAO dashboardDAO = new DashboardDAO();
    private AuditDAO auditDAO = new AuditDAO();
    private CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private final TrainingModeService trainingModeService = new TrainingModeService();
    
    private Timeline clock;
    private Timeline dailyCleanupTimeline;
    private Timeline sessionTimeline;
    private boolean isLoggedOut = false;
    private boolean sessionExpiryDialogShown = false;
    private boolean updatingTrainingToggle = false;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        activeController = this;
        applyPackagedProductBranding();
        if (updateBtn != null) {
            com.saitech.pos.service.AutoUpdateService svc = com.saitech.pos.service.AutoUpdateService.getInstance();
            // Check if download already completed before this listener was registered
            if (svc.downloadedUpdateProperty().get() != null) {
                updateBtn.setVisible(true);
                updateBtn.setManaged(true);
            }
            svc.downloadedUpdateProperty().addListener((obs, oldV, newV) -> {
                if (newV != null) {
                    updateBtn.setVisible(true);
                    updateBtn.setManaged(true);
                }
            });
        }
        
        updateDateTime();
        updateQuickStats();
        loadUserInfo();
        updateEnvironmentIndicators();
        javafx.application.Platform.runLater(this::loadPharmacyBranding);
        checkLicenseStatus();
        installLicenseRenewalEntryPoint();
        applyRoleBasedAccess();
        applyFeatureGuards();
        showDashboard();
        checkShiftStatusOnStartup();
        javafx.application.Platform.runLater(this::installOpenShiftCloseGuard);

        // Background cleanup tasks (Held sales, uncollected Advance Orders, and Archive rotations)
        AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
            @Override protected Void call() {
                new com.saitech.pos.dao.HeldSaleDAO().cleanupExpiredHeldSales();
                new com.saitech.pos.dao.AdvanceOrderDAO().autoCancelUnpaidOrders();
                new com.saitech.pos.dao.InventoryLedgerDAO().archiveOldData();
                new com.saitech.pos.dao.AuditDAO().archiveOldData();
                
                // Only start E-Invoice background processor if feature is enabled in settings
                try {
                    CompanySettings settings = CompanySettingsDAO.getCachedSettings();
                    if (settings != null && settings.isEInvoiceEnabled()) {
                        new com.saitech.pos.service.IRNQueueService().startQueueProcessor();
                    } else {
                        logger.info("SYSTEM BACKGROUND_JOB action=irn_processor status=skipped reason=disabled");
                    }
                } catch (Exception e) {
                    logger.error("Error checking E-Invoice status for background processor", e);
                }
                return null;
            }
        });

        // Refresh quick stats every 60 seconds + check session
        sessionTimeline = new Timeline(new KeyFrame(Duration.minutes(1), e -> {
            updateQuickStats();
            checkLicenseStatus();
            SessionManager.touchSession();
            checkSessionTimeout();
        }));
        sessionTimeline.setCycleCount(Animation.INDEFINITE);
        sessionTimeline.play();
        // Daily background cleanup: re-runs auto-cancel + held-sale cleanup
        // every 24 hours so orders crossing their cancel threshold while the app
        // is open are processed without needing a restart.
        dailyCleanupTimeline = new Timeline(new KeyFrame(Duration.hours(24), e ->
            AppExecutor.runTask(new javafx.concurrent.Task<Void>() {
                @Override protected Void call() {
                    new com.saitech.pos.dao.HeldSaleDAO().cleanupExpiredHeldSales();
                    new com.saitech.pos.dao.AdvanceOrderDAO().autoCancelUnpaidOrders();
                    return null;
                }
            })
        ));
        dailyCleanupTimeline.setCycleCount(Animation.INDEFINITE);
        dailyCleanupTimeline.play();


        // Register global keyboard shortcuts after scene is ready
        javafx.application.Platform.runLater(this::registerGlobalShortcuts);
    }

    /** Apply product branding immediately so a vertical build never flashes CredaERP defaults. */
    private void applyPackagedProductBranding() {
        com.saitech.pos.model.ProductProfile product = FeatureFlags.getEffectiveProductProfile();
        if (product == null) return;
        loadProductLogo(product);
        if (taglineLabel != null) taglineLabel.setText(product.getTagline());
    }

    /** Navigates the current workspace to Day Closure after a blocked operation. */
    public static void openDayClosureFromShiftGuard() {
        MainController controller = activeController;
        if (controller != null) {
            javafx.application.Platform.runLater(controller::showDayClosure);
        }
    }

    /**
     * Shows the shift-required message and navigates only after the modal alert
     * has been dismissed. This prevents asynchronous controller alerts from
     * remaining visible over the Day Closure screen.
     */
    public static void showShiftRequiredAndOpenDayClosure(String message) {
        Runnable action = () -> {
            Alert alert = new Alert(Alert.AlertType.WARNING);
            alert.setTitle("Shift Required");
            alert.setHeaderText("Till is Closed / No Active Shift");
            alert.setContentText(message);
            alert.getButtonTypes().setAll(ButtonType.OK);
            alert.showAndWait();

            MainController controller = activeController;
            if (controller != null) {
                controller.showDayClosure();
            }
        };

        if (javafx.application.Platform.isFxApplicationThread()) {
            action.run();
        } else {
            javafx.application.Platform.runLater(action);
        }
    }

    // ── Sidebar accordion toggle handlers ─────────────────────────────────────

    @FXML private void toggleCoreSales()   { toggleNavSection(coreSalesGroup,   coreSalesChevron); }
    @FXML private void toggleOperations()  { toggleNavSection(operationsGroup,  operationsChevron); }
    @FXML private void toggleFinancials()  { toggleNavSection(financialsGroup,  financialsChevron); }
    @FXML private void toggleInsights()    { toggleNavSection(insightsGroup,    insightsChevron); }
    @FXML private void toggleMaintenance() { toggleNavSection(maintenanceGroup, maintenanceChevron); }

    /**
     * Toggle a sidebar section group open/closed and update the chevron indicator.
     * Uses visible+managed so collapsed sections take no layout space.
     */
    private void toggleNavSection(VBox group, Label chevron) {
        if (group == null) return;
        boolean nowVisible = !group.isVisible();
        group.setVisible(nowVisible);
        group.setManaged(nowVisible);
        if (chevron != null) chevron.setText(nowVisible ? "▾" : "▸");
    }

    // ──────────────────────────────────────────────────────────────────────────

    @FXML
    private void showMobileAppDownload() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/mobile_app_download.fxml"));
            Parent view = loader.load();
            Window ownerWindow = contentArea != null && contentArea.getScene() != null
                    ? contentArea.getScene().getWindow()
                    : null;
            Stage dialog = new Stage();
            if (ownerWindow instanceof Stage owner) {
                dialog.initOwner(owner);
                dialog.initModality(Modality.WINDOW_MODAL);
            }
            dialog.setTitle("Install " + FeatureFlags.getBrandName() + " Mobile App");
            dialog.setScene(new Scene(view));
            dialog.setResizable(false);
            dialog.showAndWait();
        } catch (Exception e) {
            logger.error("Unable to open mobile app download dialog", e);
            AlertUtil.showError("Mobile App", "The mobile app download screen could not be opened.");
        }
    }

    @FXML
    private void showAssistantAppDownload() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/assistant_app_download.fxml"));
            Parent view = loader.load();
            Window ownerWindow = contentArea != null && contentArea.getScene() != null
                    ? contentArea.getScene().getWindow()
                    : null;
            Stage dialog = new Stage();
            if (ownerWindow instanceof Stage owner) {
                dialog.initOwner(owner);
                dialog.initModality(Modality.WINDOW_MODAL);
            }
            dialog.setTitle("Install CredaERP Assistant");
            dialog.setScene(new Scene(view));
            dialog.setResizable(false);
            dialog.showAndWait();
        } catch (Exception e) {
            logger.error("Unable to open CredaERP Assistant download dialog", e);
            AlertUtil.showError("CredaERP Assistant", "The Assistant app download screen could not be opened.");
        }
    }

    @FXML
    private void showRetailAssistantBills() {
        SessionManager.touchSession();
        if (!SessionManager.isSeniorStaff()) {
            AlertUtil.showError("Assistant Bills", "Only owner or senior staff can review provisional bills.");
            return;
        }
        loadView("retail_assistant_bills.fxml");
    }

    private void installOpenShiftCloseGuard() {
        if (contentArea == null || contentArea.getScene() == null
                || !(contentArea.getScene().getWindow() instanceof Stage stage)) {
            return;
        }
        stage.setOnCloseRequest(event -> {
            if (hasOpenShift()) {
                event.consume();
                showOpenShiftWarningAndDayClosure();
            }
        });
    }

    private boolean hasOpenShift() {
        if (!DayClosureDAO.isDayClosureEnforced()) {
            return false;
        }
        DayClosureDAO dao = new DayClosureDAO();
        return dao.hasActiveShift() || dao.findStaleShift() != null;
    }

    /** Blocks both application exit and logout until the till is reconciled. */
    private void showOpenShiftWarningAndDayClosure() {
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Open Shift");
        alert.setHeaderText("Please close the shift before exiting");
        alert.setContentText("The till is still open. Complete Day Closure first so sales, payments, and cash reconciliation are captured correctly.");
        alert.showAndWait();
        showDayClosure();
    }

    private void checkShiftStatusOnStartup() {
        if (!DayClosureDAO.isDayClosureEnforced()) {
            return;
        }
        javafx.application.Platform.runLater(() -> {
            try {
                com.saitech.pos.dao.DayClosureDAO dcDAO = new com.saitech.pos.dao.DayClosureDAO();
                com.saitech.pos.model.DayClosure stale = dcDAO.findStaleShift();
                if (stale != null) {
                    javafx.scene.control.Alert alert = new javafx.scene.control.Alert(javafx.scene.control.Alert.AlertType.WARNING);
                    alert.setTitle("Pending Day Closure");
                    alert.setHeaderText("Previous Day Shift Not Closed");
                    alert.setContentText("The shift/day for " + stale.getClosureDate() + " was not closed.\nPlease perform a Day Closure to reconcile cash and generate reports.");
                    
                    javafx.scene.control.ButtonType btnCloseShift = new javafx.scene.control.ButtonType("Go to Day Closure");
                    javafx.scene.control.ButtonType btnIgnore = new javafx.scene.control.ButtonType("Remind Later", javafx.scene.control.ButtonBar.ButtonData.CANCEL_CLOSE);
                    alert.getButtonTypes().setAll(btnCloseShift, btnIgnore);
                    
                    java.util.Optional<javafx.scene.control.ButtonType> res = alert.showAndWait();
                    if (res.isPresent() && res.get() == btnCloseShift) {
                        showDayClosure();
                    }
                }
            } catch (Exception e) {
                logger.error("Failed to check shift status on startup", e);
            }
        });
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
            String suffix = SessionManager.isTrainingMode() ? " • Training" : "";
            userLabel.setText("👤 " + user.getFullName() + " (" + user.getRole() + ")" + suffix);
        }
    }

    /**
     * Load branding from the cached business profile.
     * Offloaded to background task to prevent JavaFX thread micro-stutters during DB access.
     */
    private void loadPharmacyBranding() {
        javafx.concurrent.Task<BusinessProfile> brandingTask = new javafx.concurrent.Task<>() {
            @Override
            protected BusinessProfile call() {
                BusinessProfile bp = TenantContext.getBusinessProfile();
                if (bp == null) {
                    bp = new com.saitech.pos.dao.BusinessProfileDAO().getProfile();
                    TenantContext.setBusinessProfile(bp);
                }
                return bp;
            }
        };

        brandingTask.setOnSucceeded(e -> {
            BusinessProfile bp = brandingTask.getValue();
            if (bp == null) return;

            String businessName = bp.getBusinessName();
            String icon = bp.getEffectiveIcon();
            String tagline = bp.getEffectiveTagline();

            if (pharmacyNameLabel != null) {
                pharmacyNameLabel.setText(businessName);
                pharmacyNameLabel.setMinWidth(javafx.scene.layout.Region.USE_PREF_SIZE);
            }
            if (sidebarBrandLabel != null) {
                sidebarBrandLabel.setText(businessName);
                sidebarBrandLabel.setWrapText(true);
                sidebarBrandLabel.setMaxWidth(206);
                sidebarBrandLabel.setAlignment(javafx.geometry.Pos.CENTER);
                sidebarBrandLabel.setTextAlignment(javafx.scene.text.TextAlignment.CENTER);
                if (businessName != null && businessName.length() > 16) {
                    sidebarBrandLabel.setStyle("-fx-text-fill: -t-primary; -fx-font-size: 15px; -fx-font-weight: 800; -fx-text-alignment: center;");
                } else {
                    sidebarBrandLabel.setStyle("-fx-text-fill: -t-primary; -fx-font-size: 17px; -fx-font-weight: 800; -fx-text-alignment: center;");
                }
            }
            if (sidebarIconLabel != null) sidebarIconLabel.setText(icon);
            // Training uses a separate database and may still contain the
            // legacy/shared CREDERP profile. Resolve the product from the
            // active vertical so CredaRx keeps its pharmacy icon there too.
            loadProductLogo(FeatureFlags.getEffectiveProductProfile());
            if (taglineLabel != null) taglineLabel.setText(tagline);
            if (sidebarSubtitleLabel != null) {
                sidebarSubtitleLabel.setText(FeatureFlags.isPharmacy() ? "Pharmacy Management" : "Retail Management");
            }
            
            applyFeatureGuards();
            updateWindowTitle(businessName);

            if (versionLabel != null) {
                versionLabel.setText("Version " + Constants.APP_VERSION);
            }
            if (statusBarVersionLabel != null) {
                statusBarVersionLabel.setText("v" + Constants.APP_VERSION);
            }
        });

        AppExecutor.runTask(brandingTask);
    }

    private void loadProductLogo(com.saitech.pos.model.ProductProfile product) {
        if (sidebarBrandLogo == null || sidebarIconLabel == null || product == null) return;
        boolean pharmacyIcon = product == com.saitech.pos.model.ProductProfile.CREDARX;
        sidebarIconLabel.setText(product.getIcon());
        sidebarIconLabel.setVisible(pharmacyIcon);
        sidebarIconLabel.setManaged(pharmacyIcon);
        sidebarBrandLogo.setVisible(!pharmacyIcon);
        sidebarBrandLogo.setManaged(!pharmacyIcon);
        if (pharmacyIcon) {
            sidebarBrandLogo.setImage(null);
            return;
        }
        try {
            String location = com.saitech.pos.util.BrandingLogoService.effectiveLogoLocation();
            Image image = com.saitech.pos.util.BrandingLogoService.loadImage(location, 1024, 1024);
            if (image == null) {
                logger.warn("Packaged product logo could not be decoded from {}; using default logo", location);
                image = com.saitech.pos.util.BrandingLogoService.loadImage(
                        com.saitech.pos.util.BrandingLogoService.defaultLogoLocation(), 1024, 1024);
            }
            if (image == null) return;
            sidebarBrandLogo.setImage(image);
            sidebarBrandLogo.setViewport(null);
        } catch (RuntimeException ex) {
            logger.warn("Could not load packaged product logo", ex);
        }
    }

    /**
     * Check license status and update the UI label asynchronously
     */
    private void checkLicenseStatus() {
        if (licenseStatusLabel == null) return;
        
        javafx.concurrent.Task<LicenseInfo> licenseTask = new javafx.concurrent.Task<>() {
            @Override
            protected LicenseInfo call() throws Exception {
                // This call triggers DB access on first load
                return LicenseManager.getLicenseInfo();
            }
        };

        licenseTask.setOnSucceeded(e -> {
            LicenseInfo license = licenseTask.getValue();
            java.time.format.DateTimeFormatter df = java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd");
            if (license == null) {
                licenseStatusLabel.setText("⚠️ NO LICENSE");
                licenseStatusLabel.setStyle("-fx-text-fill: -t-danger;");
                return;
            }

            String plan = license.getPlanDisplayName() != null ? license.getPlanDisplayName() : (license.getLicenseType() != null ? license.getLicenseType() : "UNKNOWN");
            String expiry = license.getExpiryDate() != null ? license.getExpiryDate().format(df) : "Unknown";
            LicenseInfo pending = LicenseManager.getPendingLicense();
            String renewalSuffix = pending != null && pending.getActivationDate() != null
                    ? " · Renewal " + pending.getActivationDate().format(df)
                    : "";

            // Always display plan and expiry date in footer
            if (pending != null && pending.getActivationDate() != null) {
                licenseStatusLabel.setText("✅ " + plan + " · Renewal scheduled (activates "
                        + pending.getActivationDate().format(df) + ")");
                licenseStatusLabel.setStyle("-fx-text-fill: -color-primary;");
            } else if (license.isExpired()) {
                licenseStatusLabel.setText("❌ " + plan + " · Expired " + expiry + renewalSuffix);
                licenseStatusLabel.setStyle("-fx-text-fill: -t-danger;");
            } else if (license.isExpiresToday()) {
                licenseStatusLabel.setText("⌛ " + plan + " · Expires Today (" + expiry + ")" + renewalSuffix);
                licenseStatusLabel.setStyle("-fx-text-fill: -t-warning;");
            } else if (license.isExpiringSoon()) {
                long days = license.getDaysRemaining();
                licenseStatusLabel.setText("⌛ " + plan + " · Expires " + expiry + " (" + days + " days)" + renewalSuffix);
                licenseStatusLabel.setStyle("-fx-text-fill: -t-warning;");
            } else {
                licenseStatusLabel.setText("✅ " + plan + " · Expires " + expiry + renewalSuffix);
                licenseStatusLabel.setStyle("-fx-text-fill: -color-primary;");
            }
            // Re-evaluate feature access after every refresh. This matters on
            // the first refresh after a staged renewal is promoted at expiry.
            applyLicenseBasedAccess();
        });

        AppExecutor.runTask(licenseTask);
    }

    /**
     * The footer license indicator is also the renewal entry point. This lets
     * an operator install a replacement before expiry without interrupting
     * the currently valid license.
     */
    private void installLicenseRenewalEntryPoint() {
        if (licenseStatusLabel == null) {
            return;
        }
        licenseStatusLabel.setCursor(Cursor.HAND);
        licenseStatusLabel.setTooltip(new javafx.scene.control.Tooltip(
                "Click to view license details or install a renewal"));
        licenseStatusLabel.setOnMouseClicked(event -> showLicenseRenewalDialog());
    }

    @FXML
    private void openLicenseRenewal() {
        showLicenseRenewalDialog();
    }

    private void showLicenseRenewalDialog() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/license_activation.fxml"));
            loader.setClassLoader(getClass().getClassLoader());
            Parent root = loader.load();
            Stage renewalStage = new Stage();
            renewalStage.setTitle(FeatureFlags.getBrandName() + " — License Renewal");
            Window owner = licenseStatusLabel.getScene() != null
                    ? licenseStatusLabel.getScene().getWindow() : null;
            if (owner != null) {
                renewalStage.initOwner(owner);
            }
            renewalStage.initModality(Modality.WINDOW_MODAL);
            renewalStage.setScene(UiUtil.createStyledScene(getClass(), root));
            renewalStage.setResizable(true);
            renewalStage.showAndWait();
            LicenseManager.invalidateCache();
            checkLicenseStatus();
            applyLicenseBasedAccess();
        } catch (Exception e) {
            logger.error("Could not open license renewal screen", e);
            AlertUtil.showError("License Renewal", "Could not open the license renewal screen.");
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
        logger.info("AUTH ROLE_ACCESS_APPLIED user={} role={}", user.getUsername(), role);

        applyPermission(posNavBtn, com.saitech.pos.util.Permission.SALES);
        applyPermission(inventoryNavBtn, com.saitech.pos.util.Permission.INVENTORY_VIEW);
        applyPermission(purchaseNavBtn, com.saitech.pos.util.Permission.PURCHASE);
        applyPermission(gstFilingNavBtn, com.saitech.pos.util.Permission.GST_FILING);
        applyPermission(reportsNavBtn, com.saitech.pos.util.Permission.REPORTS_VIEW);
        applyPermission(clinicalNavBtn, com.saitech.pos.util.Permission.CLINICAL_DATA);
        applyPermission(eodNavBtn, com.saitech.pos.util.Permission.DAY_CLOSURE);
        applyPermission(yearEndNavBtn, com.saitech.pos.util.Permission.YEAR_END);
        applyPermission(supportNavBtn, com.saitech.pos.util.Permission.SUPPORT_DIAGNOSTICS);
        applyPermission(eInvoiceNavBtn, com.saitech.pos.util.Permission.E_INVOICE);
        applyPermission(caDashboardNavBtn, com.saitech.pos.util.Permission.CA_DASHBOARD);
        applyPermission(journalVoucherNavBtn, com.saitech.pos.util.Permission.JOURNAL_VOUCHER);
        applyPermission(businessChatNavBtn, com.saitech.pos.util.Permission.BUSINESS_ASSISTANT);
        applyPermission(customersNavBtn, com.saitech.pos.util.Permission.MASTER_DATA_EDIT);
        applyPermission(vendorsNavBtn, com.saitech.pos.util.Permission.MASTER_DATA_EDIT);
        applyPermission(mastersNavBtn, com.saitech.pos.util.Permission.SYSTEM_SETTINGS);
        applyPermission(intelligenceNavBtn, com.saitech.pos.util.Permission.INVENTORY_VIEW);
        applyPermission(advanceOrderNavBtn, com.saitech.pos.util.Permission.SALES);

        // Assistant bills are a business-neutral owner review/conversion
        // workflow. The mobile app only captures barcode, price, quantity,
        // discount, and customer details; the active POS vertical remains
        // responsible for pharmacy or retail validation during review.
        boolean assistantBillsVisible = SessionManager.isSeniorStaff();
        if (retailAssistantNavBtn != null) {
            retailAssistantNavBtn.setVisible(assistantBillsVisible);
            retailAssistantNavBtn.setManaged(assistantBillsVisible);
        }

        applyLicenseBasedAccess();
        applyFeatureBasedAccess();
    }

    private void applyPermission(Button btn, com.saitech.pos.util.Permission permission) {
        if (btn == null) return;
        boolean allowed = com.saitech.pos.util.AuthorizationService.can(permission);
        if (!allowed) {
            btn.setDisable(true);
            btn.setOpacity(0.6);
        } else {
            btn.setDisable(false);
            btn.setOpacity(1.0);
        }
    }

    private void applyFeatureBasedAccess() {
        applyFeatureGuards();
    }

    private void applyFeatureGuards() {
        boolean isPharmacy = FeatureFlags.isPharmacy();
        if (clinicalNavBtn != null) {
            boolean enabled = isPharmacy && FeatureFlags.isClinicalEnabled();
            clinicalNavBtn.setVisible(enabled);
            clinicalNavBtn.setManaged(enabled);
        }
        if (eInvoiceNavBtn != null) {
            boolean eInvoiceEnabled = false;
            try {
                com.saitech.pos.model.CompanySettings settings = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
                eInvoiceEnabled = settings != null && settings.isEInvoiceEnabled();
            } catch (Exception e) {
                logger.error("Error checking e-invoice status", e);
            }
            eInvoiceNavBtn.setVisible(eInvoiceEnabled);
            eInvoiceNavBtn.setManaged(eInvoiceEnabled);
        }
        if (purchaseNavBtn != null) {
            purchaseNavBtn.setText(isPharmacy ? "Procurement" : "Purchase");
        }
        if (purchaseLabel != null) {
            purchaseLabel.setText(isPharmacy ? "📥 Procurement: Rs. 0" : "📥 Purchase: Rs. 0");
        }
        if (expiryLabel != null) {
            expiryLabel.setVisible(isPharmacy);
            expiryLabel.setManaged(isPharmacy);
            if (isPharmacy) {
                expiryLabel.setText("⚠️ Expiring: 0");
            }
        }
        if (advanceOrderNavBtn != null) {
            // Usually pharmacy specific in this context, but let's keep it for now unless requested
        }
        // Phase 6: show delivery challan menu only for supported verticals (CLOTHING etc.)
        if (deliveryChallanNavBtn != null) {
            boolean dcSupported = com.saitech.pos.util.Capabilities.supportsDeliveryChallan();
            deliveryChallanNavBtn.setVisible(dcSupported);
            deliveryChallanNavBtn.setManaged(dcSupported);
        }
    }

    private void checkSessionTimeout() {
        if (Boolean.getBoolean("pos.test.mode")) {
            return;
        }
        // Do not call SessionManager.isLoggedIn() here: it performs the
        // timeout audit and clears the tenant while this Timeline callback is
        // still running. That races with dashboard refresh tasks and leaves
        // the JavaFX thread without a tenant context.
        if (SessionManager.getCurrentUser() != null
                && SessionManager.isSessionExpired()
                && !isLoggedOut
                && !sessionExpiryDialogShown) {
            sessionExpiryDialogShown = true;
            if (sessionTimeline != null) {
                sessionTimeline.stop();
            }
            if (dailyCleanupTimeline != null) {
                dailyCleanupTimeline.stop();
            }
            javafx.application.Platform.runLater(() -> {
                if (isLoggedOut) return;
                Alert alert = new Alert(Alert.AlertType.WARNING);
                alert.setTitle("Session Expired");
                alert.setHeaderText("Your session has expired due to inactivity.");
                alert.setContentText("Please log in again to continue.");
                alert.setOnHidden(event -> logout());
                // A Timeline callback is part of JavaFX pulse/layout
                // processing; showAndWait() is illegal at that point.
                alert.show();
            });
        }
    }

    private void updateQuickStats() {
        if (isLoggedOut || SessionManager.getCurrentUser() == null
                || TenantContext.getOptionalTenantId() == null) {
            return;
        }
        javafx.concurrent.Task<DashboardStats> statsTask = new javafx.concurrent.Task<>() {
            @Override
            protected DashboardStats call() throws Exception {
                return dashboardDAO.getDashboardStats();
            }
        };

        statsTask.setOnSucceeded(e -> {
            DashboardStats stats = statsTask.getValue();
            if (stats != null) {
                if (inventoryLabel != null) {
                    inventoryLabel.setText("📦 Stock: " + stats.getTotalItems() + "/" + stats.getLowStockItems());
                }
                if (saleLabel != null) {
                    java.math.BigDecimal todayNet = stats.getTodaySaleNet() != null ? stats.getTodaySaleNet() : stats.getTodaySale();
                    saleLabel.setText("💰 Today: Rs. " + String.format("%,.2f", todayNet != null ? todayNet : java.math.BigDecimal.ZERO));
                }
                if (purchaseLabel != null) {
                    String prefix = FeatureFlags.isPharmacy() ? "📥 Procurement: Rs. " : "📥 Purchase: Rs. ";
                    purchaseLabel.setText(prefix + String.format("%,.0f", stats.getTodayPurchase()));
                }
                if (expiryLabel != null && FeatureFlags.isPharmacy()) {
                    expiryLabel.setText("⚠️ Expiring: " + stats.getExpiringSoonItems());
                }
                
                // NOTE: customersLabel and vendorsLabel have been removed from this controller
                // as they are not defined in main.fxml. If you want to display them,
                // add them to main.fxml first and then uncomment below:
                // if (customersLabel != null) {
                //     customersLabel.setText("👥 Customers: " + stats.getTotalCustomers());
                // }
                // if (vendorsLabel != null) {
                //     vendorsLabel.setText("🏭 Vendors: " + stats.getTotalVendors());
                // }
            }
        });

        statsTask.setOnFailed(e -> {
            logger.warn("Error refreshing quick stats: {}", statsTask.getException() != null ? 
                    statsTask.getException().getMessage() : "Unknown error");
        });

        AppExecutor.executeDbTask(statsTask);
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
    private void showGstFiling() {
        SessionManager.touchSession();
        loadView("gst_filing.fxml");
    }

    @FXML
    private void showCaDashboard() {
        SessionManager.touchSession();
        loadView("ca_dashboard.fxml");
    }

    @FXML
    private void showJournalVoucher() {
        SessionManager.touchSession();
        loadView("journal_voucher.fxml");
    }

    @FXML
    private void showBusinessChat() {
        if (!requireFeature(LicenseFeature.BUSINESS_ASSISTANT)) return;
        SessionManager.touchSession();
        toggleBusinessChat();
    }

    @FXML
    private void toggleBusinessChat() {
        if (!requireFeature(LicenseFeature.BUSINESS_ASSISTANT)) return;
        boolean open = assistantPanel != null && assistantPanel.isVisible();
        if (assistantPanel != null) {
            assistantPanel.setVisible(!open);
            assistantPanel.setManaged(!open);
        }
        if (assistantFabIcon != null) assistantFabIcon.setText(open ? "💬" : "×");
        if (assistantFab != null) assistantFab.setAccessibleText(open ? "Open Business Assistant" : "Close Business Assistant");
    }

    @FXML
    private void showEInvoice() {
        SessionManager.touchSession();
        loadView("einvoice_dashboard.fxml");
    }

    @FXML
    private void showReports() {
        SessionManager.touchSession();
        if (!requireFeature(LicenseFeature.ADVANCED_REPORTS)) {
            return;
        }
        loadView("reports.fxml");
    }

    @FXML
    private void showClinical() {
        SessionManager.touchSession();
        if (!requireFeature(LicenseFeature.CLINICAL_ANALYTICS)) {
            return;
        }
        loadView("clinical.fxml");
    }

    @FXML
    private void showIntelligence() {
        SessionManager.touchSession();
        if (!requireFeature(LicenseFeature.STOCK_FORECASTING)) {
            return;
        }
        loadView("inventory_intelligence.fxml");
    }

    @FXML
    private void showMasters() {
        SessionManager.touchSession();
        loadView("masters.fxml");
    }

    @FXML
    private void showAdvanceOrders() {
        SessionManager.touchSession();
        if (!requireFeature(LicenseFeature.ADVANCE_ORDERS)) {
            return;
        }
        loadView("advance_orders.fxml");
    }

    @FXML
    private void showDeliveryChallan() {
        SessionManager.touchSession();
        if (!com.saitech.pos.util.Capabilities.supportsDeliveryChallan()) {
            AlertUtil.showError("Not Available",
                    "Delivery Challan is not supported for your business vertical.");
            return;
        }
        loadView("delivery_challan.fxml");
    }

    @FXML
    private void showCustomers() {
        SessionManager.touchSession();
        loadView("customer.fxml");
    }

    @FXML
    private void showSupport() {
        SessionManager.touchSession();
        if (!requireFeature(LicenseFeature.SUPPORT_DIAGNOSTICS)) {
            return;
        }
        loadView("support_diagnostics.fxml");
    }

    @FXML
    private void showDayClosure() {
        SessionManager.touchSession();
        if (!requireFeature(LicenseFeature.DAY_CLOSURE)) {
            return;
        }
        loadView("day_closure.fxml");
    }

    @FXML
    private void showYearEnd() {
        SessionManager.touchSession();
        loadView("year_end_wizard.fxml");
    }

    @FXML
    private void showVendors() {
        SessionManager.touchSession();
        loadView("vendor.fxml");
    }

    @FXML
    private void logout() {
        if (isLoggedOut) return;

        if (hasOpenShift()) {
            showOpenShiftWarningAndDayClosure();
            return;
        }

        isLoggedOut = true;

        if (clock != null) clock.stop();
        if (sessionTimeline != null) sessionTimeline.stop();
        if (dailyCleanupTimeline != null) dailyCleanupTimeline.stop();

        if (SessionManager.getCurrentUser() != null && TenantContext.getOptionalTenantId() != null) {
            auditDAO.log("app_user",
                    SessionManager.getCurrentUser().getId(),
                    "LOGOUT", "User logged out");
        }
        SessionManager.logout();
        TenantContext.bindConfiguredTenant();
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/login.fxml"));
            loader.setClassLoader(getClass().getClassLoader());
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
            loader.setClassLoader(getClass().getClassLoader());
            Parent view = loader.load();
            UiUtil.applyAppStyles(getClass(), view);
            contentArea.getChildren().setAll(view);
            resetContentScroll();
        } catch (IOException e) {
            logger.error("Error loading FXML view: {}", fxml, e);
        }
    }
    
    private void resetContentScroll() {
        if (contentArea.getParent() instanceof javafx.scene.control.ScrollPane sp) {
            sp.setVvalue(0.0);
        }
    }

    private void applyLicenseBasedAccess() {
        applyFeatureLock(advanceOrderNavBtn, LicenseFeature.ADVANCE_ORDERS);
        applyFeatureLock(reportsNavBtn, LicenseFeature.ADVANCED_REPORTS);
        applyFeatureLock(eodNavBtn, LicenseFeature.DAY_CLOSURE);
        applyFeatureLock(supportNavBtn, LicenseFeature.SUPPORT_DIAGNOSTICS);
        applyFeatureLock(clinicalNavBtn, LicenseFeature.CLINICAL_ANALYTICS);
        applyFeatureLock(intelligenceNavBtn, LicenseFeature.STOCK_FORECASTING);
        applyFeatureLock(eInvoiceNavBtn, LicenseFeature.E_INVOICE);
        applyFeatureLock(businessChatNavBtn, LicenseFeature.BUSINESS_ASSISTANT);
        applyBusinessAssistantLock();
    }

    private void applyBusinessAssistantLock() {
        boolean enabled = LicenseManager.isLicenseValid()
                && LicenseManager.hasFeature(LicenseFeature.BUSINESS_ASSISTANT);
        if (assistantFab != null) {
            assistantFab.setDisable(!enabled);
            assistantFab.setVisible(enabled);
            assistantFab.setManaged(enabled);
            if (!enabled) assistantFab.setTooltip(new javafx.scene.control.Tooltip(
                    "Business Assistant is available in Premium plan only."));
        }
        if (!enabled && assistantPanel != null) {
            assistantPanel.setVisible(false);
            assistantPanel.setManaged(false);
        }
    }

    private void applyFeatureLock(Button button, LicenseFeature feature) {
        if (button == null || feature == null) {
            return;
        }
        if (!LicenseManager.hasFeature(feature)) {
            button.setDisable(true);
            button.setOpacity(0.6);
            button.setTooltip(new javafx.scene.control.Tooltip(
                    feature.getDisplayName() + " is available in " + feature.getMinimumPlan().getDisplayName() + " plan and above."));
        }
    }

    private boolean requireFeature(LicenseFeature feature) {
        if (feature == null || LicenseManager.hasFeature(feature)) {
            return true;
        }
        AlertUtil.showInfo(
                "Upgrade Required",
                feature.getDisplayName() + " requires " + feature.getMinimumPlan().getDisplayName()
                        + " plan. Please upgrade your license to unlock this module.");
        return false;
    }

    @FXML
    private void toggleTrainingMode() {
        if (updatingTrainingToggle || trainingModeToggle == null) {
            return;
        }

        boolean enableTraining = trainingModeToggle.isSelected();
        if (enableTraining == SessionManager.isTrainingMode()) {
            return;
        }

        SessionManager.touchSession();

        if (enableTraining) {
            boolean confirmed = AlertUtil.showConfirm(
                    "Enable Training Mode",
                    "Switch this session to an isolated training sandbox?",
                    "New bills, purchases, returns, vendor payments, stock updates, and reports will stay separate from live business data. The workspace will reload.");
            if (!confirmed) {
                setTrainingToggleSelected(false);
                return;
            }

            User liveUser = SessionManager.getLiveUser() != null
                    ? SessionManager.getLiveUser()
                    : SessionManager.getCurrentUser();
            setTrainingModeBusy(true, "Environment: Preparing training sandbox...");

            javafx.concurrent.Task<User> enableTrainingTask = new javafx.concurrent.Task<>() {
                @Override
                protected User call() {
                    return trainingModeService.prepareTrainingUser(liveUser);
                }
            };

            enableTrainingTask.setOnSucceeded(event -> {
                try {
                    SessionManager.enableTrainingMode(enableTrainingTask.getValue());
                    TenantContext.setSessionTenantId(enableTrainingTask.getValue().getTenantId());
                    reloadActiveBusinessProfile();
                    CompanySettingsDAO.invalidateCache();
                    LicenseManager.invalidateCache();
                    reloadMainScene();
                } catch (Exception ex) {
                    logger.error("Unable to enable training mode", ex);
                    AlertUtil.showError("Training Mode", "Unable to start training mode. Please try again.");
                    setTrainingToggleSelected(false);
                    setTrainingModeBusy(false, null);
                }
            });

            enableTrainingTask.setOnFailed(event -> {
                logger.error("Unable to enable training mode", enableTrainingTask.getException());
                AlertUtil.showError("Training Mode", "Unable to start training mode. Please try again.");
                setTrainingToggleSelected(false);
                setTrainingModeBusy(false, null);
            });

            AppExecutor.runTask(enableTrainingTask);
            return;
        }

        boolean confirmed = AlertUtil.showConfirm(
                "Exit Training Mode",
                "Return this session to live operations?",
                "The workspace will reload back to live data. Existing training entries will remain isolated inside the training sandbox.");
        if (!confirmed) {
            setTrainingToggleSelected(true);
            return;
        }

        try {
            setTrainingModeBusy(true, "Environment: Returning to production...");
            SessionManager.disableTrainingMode();
            TenantContext.setSessionTenantId(SessionManager.getLiveUser().getTenantId());
            DatabaseUtil.switchDatabase(Constants.DB_URL);
            DatabaseInitializer.initialize();
            reloadActiveBusinessProfile();
            CompanySettingsDAO.invalidateCache();
            LicenseManager.invalidateCache();
            reloadMainScene();
        } catch (Exception e) {
            logger.error("Unable to exit training mode", e);
            AlertUtil.showError("Training Mode", "Unable to return to live mode. Please log in again if this continues.");
            setTrainingToggleSelected(true);
            setTrainingModeBusy(false, null);
        }
    }

    private void updateEnvironmentIndicators() {
        boolean training = SessionManager.isTrainingMode();
        setTrainingToggleSelected(training);

        if (trainingModeBadge != null) {
            trainingModeBadge.setVisible(training);
            trainingModeBadge.setManaged(training);
        }

        if (environmentLabel != null) {
            environmentLabel.setText(training ? "Environment: Training Sandbox" : "Environment: Production");
        }
    }

    private void setTrainingToggleSelected(boolean selected) {
        if (trainingModeToggle == null) {
            return;
        }
        updatingTrainingToggle = true;
        trainingModeToggle.setSelected(selected);
        updatingTrainingToggle = false;
    }

    private void setTrainingModeBusy(boolean busy, String environmentText) {
        if (trainingModeToggle != null) {
            trainingModeToggle.setDisable(busy);
        }
        if (environmentLabel != null) {
            environmentLabel.setText(environmentText != null
                    ? environmentText
                    : (SessionManager.isTrainingMode() ? "Environment: Training Sandbox" : "Environment: Production"));
        }
    }

    private void reloadMainScene() {
        try {
            if (contentArea.getScene() == null) {
                return;
            }
            if (clock != null) {
                clock.stop();
            }
            if (sessionTimeline != null) {
                sessionTimeline.stop();
            }
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/main.fxml"));
            loader.setClassLoader(getClass().getClassLoader());
            Parent root = loader.load();
            contentArea.getScene().setRoot(root);
        } catch (IOException e) {
            logger.error("Error reloading main workspace", e);
        }
    }

    /** Refresh profile-driven branding after changing the active database/tenant. */
    private void reloadActiveBusinessProfile() {
        BusinessProfile profile = new com.saitech.pos.dao.BusinessProfileDAO().getProfile();
        TenantContext.setBusinessProfile(profile);
        FeatureFlags.init(profile);
    }

    private void updateWindowTitle(String businessName) {
        if (contentArea == null) {
            return;
        }
        Scene scene = contentArea.getScene();
        if (scene == null || !(scene.getWindow() instanceof Stage stage)) {
            return;
        }
        String suffix = SessionManager.isTrainingMode()
                ? " — " + FeatureFlags.getBrandName() + " Training Sandbox"
                : " — " + FeatureFlags.getBrandName();
        stage.setTitle(businessName + suffix);
    }

    /**
     * Register global keyboard shortcuts on the scene.
     * F1=POS, F2=Procurement, F3=Advance Orders, F5=Customers, F8=Reports, F9=Inventory, Ctrl+L=Logout
     */
    private void registerGlobalShortcuts() {
        if (contentArea.getScene() == null) return;

        contentArea.getScene().addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (isLoggedOut) return;
            SessionManager.touchSession();

            if (event.getCode() == KeyCode.F1) {
                showPOS();
                event.consume();
            } else if (event.getCode() == KeyCode.F2) {
                showPurchase();
                event.consume();
            } else if (event.getCode() == KeyCode.F5) {
                showCustomers();
                event.consume();
            } else if (event.getCode() == KeyCode.F8) {
                showReports();
                event.consume();
            } else if (event.getCode() == KeyCode.F3) {
                showAdvanceOrders();
                event.consume();
            } else if (event.getCode() == KeyCode.F9) {
                showInventory();
                event.consume();
            } else if (event.getCode() == KeyCode.L && event.isControlDown()) {
                logout();
                event.consume();
            }
        });
        logger.info("SYSTEM STARTUP action=register_shortcuts status=completed");
    }

    @FXML
    private void handleApplyUpdate() {
        com.saitech.pos.service.AutoUpdateService.getInstance().applyUpdateAndRestart();
    }
}
