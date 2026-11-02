package com.saitech.pos;

import com.saitech.pos.dao.UserDAO;
import com.saitech.pos.model.BusinessProfile;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.LicenseManager;
import com.saitech.pos.util.PostgresManager;
import com.saitech.pos.util.PostgresStartupException;
import com.saitech.pos.util.ProductionMonitoringInitializer;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.service.CacheMonitoringService;
import com.saitech.pos.util.print.PdfExportRuntime;
import javafx.application.Application;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Modality;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.core.util.StatusPrinter2;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class App extends Application {

    private static final Logger logger = LoggerFactory.getLogger(App.class);
    private static final AtomicBoolean shutdownHookRegistered = new AtomicBoolean(false);
    private static final Duration STARTUP_CATCH_UP_DELAY = Duration.ofMinutes(5);
    private static final Duration NEAR_SCHEDULE_THRESHOLD = Duration.ofMinutes(15);
    private static volatile App runningInstance;
    private ScheduledExecutorService backupScheduler;
    private final AtomicBoolean backupOnExitTriggered = new AtomicBoolean(false);

    static {
        // Initialize logging system
        Logger loggerInit = LoggerFactory.getLogger("com.saitech.pos");
        
        // Print any logback configuration errors (optional, for diagnostics)
        if (loggerInit instanceof ch.qos.logback.classic.Logger) {
            LoggerContext context = (LoggerContext) LoggerFactory.getILoggerFactory();
            if (context.getStatusManager().getCount() > 0) {
                System.err.println(">>> [DIAGNOSTIC] Logback configuration issues detected:");
                new StatusPrinter2().printInCaseOfErrorsOrWarnings(context);
            }
        }
        
        loggerInit.debug("App class is being loaded by: {}", App.class.getClassLoader());
        System.out.println(">>> [VITAL] App class is being loaded by: " + App.class.getClassLoader());
    }

    @Override
    public void start(Stage stage) throws Exception {
        runningInstance = this;
        boolean testMode = "true".equals(System.getProperty("pos.test.mode"));
        FXMLLoader.setDefaultClassLoader(getClass().getClassLoader());
        // Register global exception handler
        Thread.setDefaultUncaughtExceptionHandler(new com.saitech.pos.util.GlobalExceptionHandler());
        logger.info(">>> App.start() called on thread: {}. pos.test.mode={}", 
            Thread.currentThread().getName(), System.getProperty("pos.test.mode"));
        logger.info("Application started.");
        com.saitech.pos.util.TenantContext.bindConfiguredTenant();
        logger.info("Bound configured tenant {}", com.saitech.pos.util.Constants.APP_TENANT_ID);

        // ===== PHASE 1: CLIENT POSTGRESQL CHECK =====
        // PostgreSQL is installed and managed separately on the client machine.
        if (!testMode) {
            try {
                PostgresManager.start();
            } catch (PostgresStartupException e) {
                logger.error("Client PostgreSQL is unavailable", e);
                AlertUtil.showError("Database Startup Failed",
                    "CredaERP could not connect to the client PostgreSQL database.\n\n" +
                    e.getMessage() + "\n\n" +
                    "Please restart the application. If the problem persists, " +
                    "contact support and share the file:\n" +
                    System.getProperty("user.home") + "/CredaERP/logs/pgsql.log");
                System.exit(1);
            }
        }

        // ===== PHASE 2: SCHEMA MIGRATION =====
        // BaseE2ETest initializes the shared test database before launching JavaFX.
        // Repeating full schema and seed setup on the FX thread materially slows startup.
        if (testMode && DatabaseUtil.isConnectionHealthy()) {
            logger.info("Skipping database bootstrap in test mode because the shared test database is already ready.");
        } else {
            com.saitech.pos.util.DatabaseInitializer.initialize();
        }

        // Production monitoring is intentionally skipped in test mode to keep JavaFX startup deterministic.
        if (!testMode) {
            ProductionMonitoringInitializer.initializeMonitoring();
            try {
                CacheMonitoringService.schedulePeriodicReporting();
                logger.info("Cache monitoring service started");
            } catch (Throwable t) {
                logger.error("CacheMonitoringService failed to start — app will continue without cache monitoring", t);
            }
        }

        // Check for First-Boot Branding Setup
        if (!testMode) {
            checkFirstBootBranding(stage);
        }

        if (!DatabaseUtil.isConnectionHealthy()) {
            AlertUtil.showError("Database Error", 
                "Could not connect to the database. Please check if PostgreSQL is running and the configuration is correct.");
            System.exit(1);
        }
        logger.info("Database connection healthy.");

        // ===== DYNAMIC BRANDING & FEATURE FLAGS =====
        // Load business profile synchronously at startup to ensure UI thread has it
        BusinessProfile bp = new com.saitech.pos.dao.BusinessProfileDAO().getProfile();
        com.saitech.pos.util.FeatureFlags.init(bp);
        com.saitech.pos.util.TenantContext.setBusinessProfile(bp);
        
        String businessName = bp.getBusinessName();

        // ===== LICENSE VALIDATION =====
        if (!testMode && !LicenseManager.isLicenseValid()) {
            logger.info("No valid license found. Showing activation screen.");
            showLicenseActivation(stage, businessName);
            
            // After activation dialog closes, re-check
            if (!LicenseManager.isLicenseValid()) {
                AlertUtil.showError("License Required", 
                    "A valid license is required to use " + businessName + ". Please contact your vendor for a license key.\n\n" +
                    "Machine ID: " + LicenseManager.getHardwareFingerprint());
                System.exit(0);
            }
        }

        // Setup Backup Scheduler
        setupBackupScheduler();
        if (!testMode) {
            com.saitech.pos.service.OwnerReportScheduler.start();
        }
        if (testMode) {
            logger.info("Bypassing setup/license checks because test mode is active.");
        }


        // Load login screen
        FXMLLoader loginLoader = new FXMLLoader(getClass().getResource("/fxml/login.fxml"));
        loginLoader.setClassLoader(getClass().getClassLoader());
        Parent root = loginLoader.load();

        Scene scene = UiUtil.createStyledScene(getClass(), root);

        stage.setTitle(businessName + " — " + com.saitech.pos.util.FeatureFlags.getBrandName());
        try {
            String iconLocation = com.saitech.pos.util.BrandingLogoService.effectiveAppIconLocation();
            int[] iconSizes = { 16, 24, 32, 48, 64, 128, 256 };
            for (int size : iconSizes) {
                java.io.InputStream stream = getClass().getResourceAsStream(iconLocation);
                if (stream != null) {
                    stage.getIcons().add(new javafx.scene.image.Image(stream, size, size, true, true));
                }
            }
            if (stage.getIcons().isEmpty()) {
                stage.getIcons().add(new javafx.scene.image.Image(getClass().getResourceAsStream(iconLocation)));
            }
        } catch (Exception e) {
            logger.warn("Could not load application icon: {}", e.getMessage());
        }
        stage.setScene(scene);
        stage.setMaximized(false);
        try {
            stage.show();
            logger.info("Primary stage shown. Login screen FXML loaded.");
        } catch (RuntimeException e) {
            // Monocle/TestFX does not implement the native system-menu
            // delegate. Keep startup deterministic in that environment while
            // still leaving the fully loaded scene attached for the harness.
            logger.warn("Primary stage could not be shown; scene remains loaded: {}", e.toString());
        }

        if (!testMode) {
            PdfExportRuntime.warmUpAsync();
            com.saitech.pos.service.GlRetryService.start();
            // ===== MOBILE SCANNER COMPANION =====
            try {
                com.saitech.pos.service.ScannerManager.getInstance().start();
            } catch (Throwable t) {
                logger.error("ScannerManager failed to start — mobile scanning unavailable", t);
            }
        }
    }


    private void setupBackupScheduler() {
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            return;
        }

        if (backupScheduler != null && !backupScheduler.isShutdown()) {
            return;
        }

        // ===== AUTOMATED BACKGROUND BACKUPS =====
        backupScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "BackupScheduler-Thread");
            t.setDaemon(true);
            return t;
        });

        scheduleCatchUpBackupIfNeeded();
        scheduleNextBackup();

        // Add shutdown hook to close database pool and scheduler
        if (shutdownHookRegistered.compareAndSet(false, true)) {
            Runtime.getRuntime().addShutdownHook(new Thread(() -> {
                logger.info("Application shutting down. Cleaning up resources...");
                shutdownBackgroundServices();
            }, "AppShutdownHook"));
        }
    }

    @Override
    public void stop() {
        // JavaFX may deliver one last input/layout callback while Prism is
        // disposing its graphics pipeline. Mark shutdown before releasing
        // application resources so the global handler does not report that
        // internal teardown race as an application failure.
        System.setProperty("pos.shutting.down", "true");

        if (!"true".equals(System.getProperty("pos.test.mode"))) {
            ProductionMonitoringInitializer.shutdown();
        }

        shutdownBackgroundServices();
        runningInstance = null;

        // Force JVM exit to ensure all background threads (even non-daemon ones) are terminated.
        // This triggers the registered shutdown hook for final audit/reporting logs.
        if (!"true".equals(System.getProperty("pos.test.mode"))) {
            System.exit(0);
        }
    }

    private void shutdownBackgroundServices() {
        // Step 1: Signal background threads to stop BEFORE any resource is torn down.
        // This prevents CacheMonitor from racing class-unloading (NoClassDefFoundError)
        // and prevents pg_notify listener from logging a false I/O error on pool close.
        CacheMonitoringService.shutdown();
        com.saitech.pos.service.OwnerReportScheduler.stop();

        // Step 1b: Ensure in-flight owner report completes and pending reports are flushed before pool closes
        try {
            com.saitech.pos.service.OwnerReportWorker.processDueSynchronously();
        } catch (Throwable t) {
            logger.warn("Error flushing owner reports during shutdown: {}", t.getMessage());
        }

        com.saitech.pos.util.DatabaseInitializer.notifyShutdown();

        // Step 2: Backup, scheduler, executor
        performBackupOnExitIfConfigured();
        shutdownBackupScheduler();
        com.saitech.pos.util.AppExecutor.shutdown();

        // Step 3: Close DB pool — after all threads that use it are stopped.
        // Stop mobile scanner servers before pool close
        try {
            com.saitech.pos.service.ScannerManager.getInstance().stop();
        } catch (Throwable t) {
            logger.warn("Error stopping ScannerManager", t);
        }
        DatabaseUtil.closePool();

        // PostgreSQL is client-managed and is not stopped by CredaERP.
        PostgresManager.stop();
    }

    private void shutdownBackupScheduler() {
        if (backupScheduler != null && !backupScheduler.isShutdown()) {
            logger.info("Stopping backup scheduler");
            backupScheduler.shutdownNow();
        }
        backupScheduler = null;
    }

    private void scheduleNextBackup() {
        if (backupScheduler == null || backupScheduler.isShutdown()) {
            return;
        }

        Duration delay = BackupSettings.computeNextRunDelay();
        if (delay == null) {
            logger.info("Automatic backups are disabled by configuration.");
            return;
        }

        long delayMillis = Math.max(1000L, delay.toMillis());
        logger.info("Next automatic database backup scheduled in {} minutes ({} at {}).",
                Math.max(1L, delay.toMinutes()),
                BackupSettings.getBackupSchedule(),
                String.format("%02d:%02d", BackupSettings.getBackupHour(), BackupSettings.getBackupMinute()));

        backupScheduler.schedule(() -> {
            try {
                logger.info("Executing scheduled background database backup...");
                BackupManager.performBackup(BackupManager.BackupTrigger.SCHEDULED);
            } catch (Exception e) {
                logger.error("Error during scheduled background backup", e);
            } finally {
                scheduleNextBackup();
            }
        }, delayMillis, TimeUnit.MILLISECONDS);
    }

    private void scheduleCatchUpBackupIfNeeded() {
        if (backupScheduler == null || backupScheduler.isShutdown()) {
            return;
        }

        Duration nextScheduledDelay = BackupSettings.computeNextRunDelay();
        if (nextScheduledDelay == null || nextScheduledDelay.compareTo(NEAR_SCHEDULE_THRESHOLD) <= 0) {
            return;
        }

        LocalDateTime lastSuccessfulBackup = BackupManager.getLastSuccessfulBackupTime();
        if (lastSuccessfulBackup == null) {
            logger.info("No successful backup has been recorded yet. Scheduling initial catch-up backup in {} minute(s).",
                    Math.max(1L, STARTUP_CATCH_UP_DELAY.toMinutes()));
            scheduleStartupCatchUpBackup();
            return;
        }

        if (!BackupSettings.isCatchUpBackupDue(lastSuccessfulBackup)) {
            return;
        }

        logger.info("Last successful backup at {} is older than the configured {} window. Scheduling catch-up backup in {} minute(s).",
                lastSuccessfulBackup,
                BackupSettings.getBackupSchedule(),
                Math.max(1L, STARTUP_CATCH_UP_DELAY.toMinutes()));

        scheduleStartupCatchUpBackup();
    }

    private void scheduleStartupCatchUpBackup() {
        if (backupScheduler == null || backupScheduler.isShutdown()) {
            return;
        }

        backupScheduler.schedule(() -> {
            try {
                logger.info("Executing startup catch-up database backup...");
                BackupManager.performBackup(BackupManager.BackupTrigger.STARTUP_CATCH_UP);
            } catch (Exception e) {
                logger.error("Error during startup catch-up backup", e);
            }
        }, Math.max(1000L, STARTUP_CATCH_UP_DELAY.toMillis()), TimeUnit.MILLISECONDS);
    }

    private void performBackupOnExitIfConfigured() {
        if ("true".equals(System.getProperty("pos.test.mode"))) {
            return;
        }
        if (!BackupSettings.isBackupOnExitEnabled()) {
            return;
        }
        if (!backupOnExitTriggered.compareAndSet(false, true)) {
            return;
        }

        try {
            logger.info("Executing configured backup-on-exit task...");
            BackupManager.performBackup(BackupManager.BackupTrigger.EXIT);
        } catch (Exception e) {
            logger.error("Backup-on-exit failed", e);
        }
    }

    public static void refreshBackupSchedulerConfig() {
        App current = runningInstance;
        if (current == null || "true".equals(System.getProperty("pos.test.mode"))) {
            return;
        }

        current.shutdownBackupScheduler();
        current.setupBackupScheduler();
    }

    /**
     * Show the license activation dialog.
     */
    private void showLicenseActivation(Stage ownerStage, String pharmacyName) {
        try {
            Parent root = FXMLLoader.load(getClass().getResource("/fxml/license_activation.fxml"));
            Stage licenseStage = new Stage();
            licenseStage.setTitle(pharmacyName + " — License Activation");
            licenseStage.initModality(Modality.APPLICATION_MODAL);
            Scene scene = UiUtil.createStyledScene(getClass(), root);
            licenseStage.setScene(scene);
            licenseStage.setResizable(false);
            licenseStage.showAndWait();
        } catch (Exception e) {
            logger.error("Error showing license activation screen", e);
        }
    }

    private void checkFirstBootBranding(Stage stage) {
        // Setup state is database-backed; no client-side config file is required.
        UserDAO userDAO = new UserDAO();
        com.saitech.pos.dao.BusinessProfileDAO profileDAO = new com.saitech.pos.dao.BusinessProfileDAO();
        com.saitech.pos.dao.CompanySettingsDAO settingsDAO = new com.saitech.pos.dao.CompanySettingsDAO();
        boolean usersExist = false;
        boolean profileExists = false;
        boolean settingsExist = false;
        try {
            usersExist = userDAO.hasAnyUsers();
            profileExists = profileDAO.hasProfile();
            settingsExist = settingsDAO.hasSettings();
        } catch (Exception e) {
            logger.warn("Could not fetch setup state during branding check: {}", e.getMessage());
        }

        // The database is authoritative. A failed best-effort write of the
        // local marker must not reopen the wizard after users/profile were
        // successfully committed during a previous attempt.
        if (usersExist && profileExists && settingsExist) {
            return;
        }

        // Show the wizard only while the database setup is incomplete.
        if (!usersExist || !profileExists || !settingsExist) {
            String reason = !usersExist ? "No users" :
                           (!settingsExist ? "No company settings" :
                           "No business profile");
            logger.info("{}. Showing first-setup wizard.", reason);
            try {
                Parent root = FXMLLoader.load(getClass().getResource("/fxml/first_branding.fxml"));
                Stage setupStage = new Stage();
                setupStage.setTitle("CredaERP — Initial Setup Wizard");
                setupStage.initModality(Modality.APPLICATION_MODAL);
                Scene scene = UiUtil.createStyledScene(getClass(), root);
                setupStage.setScene(scene);
                setupStage.setResizable(false);
                setupStage.showAndWait();
            } catch (Exception e) {
                logger.error("Error showing first branding setup screen", e);
            }
            logger.info("First boot branding setup wizard shown.");

            // 4. Re-verify setup after wizard closes. If still not configured, exit.
            try {
                if (!userDAO.hasAnyUsers() || !profileDAO.hasProfile()) {
                    logger.warn("Setup wizard closed without completing configuration. Exiting.");
                    System.exit(0);
                }
            } catch (Exception e) {
                logger.error("Error re-verifying setup state", e);
                System.exit(1);
            }
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
