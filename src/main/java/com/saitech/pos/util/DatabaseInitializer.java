package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.File;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.stream.Collectors;
import java.util.concurrent.atomic.AtomicBoolean;
import com.saitech.pos.dao.MedicineMasterDAO;
import com.saitech.pos.dao.HsnMasterDAO;
import com.saitech.pos.dao.BusinessProfileDAO;
import com.saitech.pos.model.BusinessProfile;

public class DatabaseInitializer {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseInitializer.class);
    private static final AtomicBoolean initialized = new AtomicBoolean(false);
    private static final AtomicBoolean maintenanceTasksStarted = new AtomicBoolean(false);
    private static volatile String initializedDatabaseUrl;
    /** Set true before pool closure so the pg_notify listener can exit silently. */
    private static final AtomicBoolean shuttingDown = new AtomicBoolean(false);
    // Check CredaERP home dir
    private static final String APP_HOME_DIR = "CredaERP";
    private static final String UPDATE_FILE_NAME = "medicines_update.csv";
    private static final MedicineCatalogSyncService medicineCatalogSyncService = new MedicineCatalogSyncService();

    /**
     * Signal that the application is shutting down so long-running background
     * threads (pg_notify listener) can exit cleanly without logging false errors.
     */
    public static void notifyShutdown() {
        shuttingDown.set(true);
    }


    public static void initialize() {
        if (TenantContext.getOptionalTenantId() == null) {
            TenantContext.bindConfiguredTenant();
        }
        if (initialized.get() && DatabaseUtil.getActiveDatabaseUrl().equals(initializedDatabaseUrl)
                && DatabaseUtil.isConnectionHealthy()) {
            return;
        }

        synchronized (DatabaseInitializer.class) {
            if (initialized.get() && DatabaseUtil.getActiveDatabaseUrl().equals(initializedDatabaseUrl)
                    && DatabaseUtil.isConnectionHealthy()) {
                return;
            }

            logger.info("Starting database critical initialization (Flyway + pg_notify)...");
            try {
                // PHASE 1: Flyway Migration (Blocking)
                // Ensures schema is correct before app logic starts.
                org.flywaydb.core.Flyway flyway = org.flywaydb.core.Flyway.configure()
                    .dataSource(DatabaseUtil.getActiveDatabaseUrl(), Constants.DB_USER, Constants.DB_PASSWORD)
                    .baselineOnMigrate(Constants.FLYWAY_BASELINE_ON_MIGRATE)
                    .baselineVersion("1")
                    .locations("classpath:db/migration")
                    .outOfOrder(Constants.FLYWAY_OUT_OF_ORDER)
                    .validateOnMigrate(Constants.FLYWAY_VALIDATE_ON_MIGRATE)
                    .load();
                
                try {
                    flyway.migrate();
                } catch (org.flywaydb.core.api.FlywayException e) {
                    logger.warn("Flyway migration exception encountered: {}. Running flyway.repair() to align schema history...", e.getMessage());
                    try {
                        flyway.repair();
                        logger.info("Flyway repair completed. Retrying migration...");
                        flyway.migrate();
                    } catch (Exception ex) {
                        logger.error("Flyway migration retry failed after repair", ex);
                        throw ex;
                    }
                }
                logger.info("Flyway migrations applied successfully.");

                // Tests need the migrated schema, but they must not start the
                // production background workload (dashboard refresh listener,
                // scheduled maintenance, backup verification, and catalog
                // initialization). Those tasks keep a real Hikari pool alive
                // while the test suite is running and can starve its
                // housekeeper when the JVM is under test/CI load.
                if (Boolean.getBoolean("pos.test.mode")) {
                    initialized.set(true);
                    initializedDatabaseUrl = DatabaseUtil.getActiveDatabaseUrl();
                    logger.info("Test mode active; skipping database background tasks after Flyway migration.");
                    return;
                }

                // PHASE 2: Urgent Background Initialization (Dashboard readiness)
                AppExecutor.executeDbTask(() -> {
                    // Bind tenant context for this background thread
                    int tenantId = TenantContext.getOptionalTenantId() != null
                                 ? TenantContext.getOptionalTenantId()
                                 : Constants.APP_TENANT_ID;
                    TenantContext.runWithTenant(tenantId, () -> {
                        logger.info("Background task: Starting urgent DB initialization (MV Refresh)...");

                        try {
                            // Load business profile
                            BusinessProfile profile = new BusinessProfileDAO().getProfile();
                            FeatureFlags.initWithFallback(profile, com.saitech.pos.model.BusinessVertical.CLOTHING);
                            TenantContext.setBusinessProfile(profile);
                        } catch (Exception e) {
                            logger.error("Error in profile initialization", e);
                        }

                        // 1. Initial Dashboard Refresh. Use the concurrent
                        // path so a populated MV remains readable while it
                        // is refreshed; the refresh helper falls back to a
                        // one-time non-concurrent refresh only when the MV
                        // has never been populated.
                        DatabaseUtil.refreshDashboardMaterializedView(true);

                        // 2. Start MV refresh listener (pg_notify)
                        startDatabaseMaintenanceTasks();

                        // 3. Assess database recovery/shutdown health at startup
                        try {
                            logger.info("Checking database shutdown and disaster recovery health...");
                            DisasterRecoveryService.assessLastShutdownHealth();
                        } catch (Exception e) {
                            logger.error("Error assessing database recovery/shutdown health", e);
                        }

                        logger.info("Background task: Urgent DB initialization completed.");
                    });
                });

                // PHASE 3: Heavy Background Initialization (Catalog import)
                AppExecutor.executeDbTask(() -> {
                    // Bind tenant context for this background thread
                    int tenantId = TenantContext.getOptionalTenantId() != null
                                 ? TenantContext.getOptionalTenantId()
                                 : Constants.APP_TENANT_ID;
                    TenantContext.runWithTenant(tenantId, () -> {
                        logger.info("Background task: Starting heavy DB initialization (Medicine Catalog)...");

                        // Medicine catalog and HSN init. Schema/index DDL is Flyway-only.
                        if (FeatureFlags.isMedicineCatalogEnabled()) {
                            new MedicineMasterDAO().ensureInfrastructure();
                            new HsnMasterDAO().ensureInfrastructure(true); // HSN is small and vital, keep seeding

                            // NOTE: Medicine catalog sync is now manual-only.
                            // User must click "Sync now" to download medicines.
                            // On first sync with empty DB, system will auto-download.
                            // Subsequently, standard ETag caching applies.
                            MedicineMasterDAO medicineDAO = new MedicineMasterDAO();
                            if (medicineDAO.isEmpty()) {
                                logger.info("Medicine database is empty. User must click 'Sync now' to download the medicine catalog.");
                            }
                        } else {
                            new HsnMasterDAO().ensureInfrastructure(true);
                        }

                        logger.info("Background task: Heavy DB initialization completed.");
                    });
                });

                initialized.set(true);
                initializedDatabaseUrl = DatabaseUtil.getActiveDatabaseUrl();
                logger.info("Critical database initialization completed successfully.");
            } catch (Exception e) {
                initialized.set(false);
                logger.error("Failed to initialize database", e);
                throw new IllegalStateException("Database initialization failed", e);
            }
        }
    }


    /**
     * Replaces old 15-minute polling with event-driven refresh (pg_notify)
     * and weekly query planner maintenance (ANALYZE).
     */
    private static void startDatabaseMaintenanceTasks() {
        if (!maintenanceTasksStarted.compareAndSet(false, true)) {
            logger.info("Database maintenance tasks already started; skipping duplicate registration after database switch.");
            return;
        }
        // Capture tenant ID from current context (should be set by caller)
        Integer tenantId = TenantContext.getOptionalTenantId();
        if (tenantId == null || tenantId <= 0) {
            tenantId = Constants.APP_TENANT_ID;
        }
        final int contextTenantId = tenantId;

        // 1. Event-Driven MV Refresh (pg_notify)
        // Listen for 'dashboard_refresh' channel. Triggered by DAOs on write.
        AppExecutor.execute(() -> {
            TenantContext.runWithTenant(contextTenantId, () -> {
                logger.info("Starting pg_notify listener for dashboard refreshes...");
                // Use standalone connection to avoid pool leak detection on this long-running task
                try (Connection conn = DatabaseUtil.getStandaloneConnection()) {
                    try (Statement stmt = conn.createStatement()) {
                        stmt.execute("LISTEN dashboard_refresh");
                    }

                    // Get underlying PGConnection for notification polling
                    org.postgresql.PGConnection pgConn = conn.unwrap(org.postgresql.PGConnection.class);

                    while (!Thread.currentThread().isInterrupted()) {
                        // Poll for notifications every 5 seconds
                        org.postgresql.PGNotification[] notifications = pgConn.getNotifications(5000);
                        if (notifications != null) {
                            for (org.postgresql.PGNotification notification : notifications) {
                                if ("dashboard_refresh".equals(notification.getName())) {
                                    logger.debug("Received pg_notify: Refreshing MV concurrently...");
                                    try {
                                        DatabaseUtil.refreshDashboardMaterializedView(true);
                                    } catch (Exception e) {
                                        logger.warn("Failed to refresh MV on notification: {}", e.getMessage());
                                    }
                                }
                            }
                        }
                    }
                } catch (SQLException e) {
                    if (shuttingDown.get()) {
                        logger.debug("pg_notify listener closed cleanly during shutdown.");
                    } else {
                        logger.error("pg_notify listener failed: {}. Dashboard auto-refresh may be degraded.", e.getMessage());
                    }
                } catch (Exception e) {
                    if (!shuttingDown.get()) {
                        logger.error("Unexpected error in pg_notify listener", e);
                    }
                }
            });
        });

        // 2. Legacy Fallback Refresh (Every 5 mins) - in case LISTEN fails or is blocked
        AppExecutor.scheduleAtFixedRate(() -> {
            TenantContext.runWithTenant(contextTenantId, () -> {
                DatabaseUtil.refreshDashboardMaterializedView(true);
            });
        }, 5, 5, java.util.concurrent.TimeUnit.MINUTES);

        // 3. Weekly Maintenance (C3 Fix: Targeted ANALYZE)
        AppExecutor.scheduleAtFixedRate(() -> {
            TenantContext.runWithTenant(contextTenantId, () -> {
                logger.info("Running weekly query planner maintenance (ANALYZE)...");
                try (Connection conn = DatabaseUtil.getConnection();
                     Statement stmt = conn.createStatement()) {
                    stmt.execute("ANALYZE medicine_master, item, category, sales_invoice, sales_item, purchase_invoice, purchase_item, item_batch");
                    logger.info("Weekly maintenance completed.");
                } catch (Exception e) {
                    logger.warn("Weekly maintenance failed (non-critical): {}", e.getMessage());
                }
            });
        }, 60, 60L * 24 * 7, java.util.concurrent.TimeUnit.MINUTES);

        // 4. Daily Backup Verification & Retention Policy Enforcement (Every 24 hours)
        AppExecutor.scheduleAtFixedRate(() -> {
            TenantContext.runWithTenant(contextTenantId, () -> {
                logger.info("Running daily automated backup verification and retention enforcement...");
                try {
                    BackupVerificationService.runDailyVerification();
                    BackupVerificationService.enforceRetentionPolicy(30); // Default to 30 days
                    com.saitech.pos.service.SmartProcurementEvidenceService.enforceDiscardedRetention();
                } catch (Exception e) {
                    logger.error("Daily backup maintenance task failed", e);
                }
            });
        }, 120, 24L * 60, java.util.concurrent.TimeUnit.MINUTES);
    }


    private static void addColumnIfNotExists(Statement stmt, String table, String column, String definition) throws java.sql.SQLException {
        // Obsolete
    }


    private static void addUniqueConstraintIfNotExists(Statement stmt, String table, String constraintName, String columns) throws java.sql.SQLException {
        // Obsolete
    }

    /**
     * Executes schema SQL with proper handling of DO $$ ... END $$; blocks.
     * The naive split-by-semicolon approach destroyed PL/pgSQL blocks, causing
     * tables like sales_item, purchase_item, advance_order to never be created.
     */
    private static void executeSchema(Connection conn, String schema) {
        logger.info("Executing database schema initialization...");
        List<String> statements = splitSchemaStatements(schema);
        int success = 0, skipped = 0;

        try (Statement stmt = conn.createStatement()) {
            for (String sql : statements) {
                try {
                    stmt.execute(sql);
                    success++;
                } catch (Exception e) {
                    skipped++;
                    // Only log genuine errors, not expected idempotent failures
                    String msg = e.getMessage();
                    if (msg != null && (msg.contains("already exists") || msg.contains("does not exist"))) {
                        logger.trace("Schema idempotent skip: {}", msg);
                    } else {
                        logger.warn("Schema statement failed: {}", msg);
                    }
                }
            }
            logger.info("Schema initialization completed. {} statements succeeded, {} skipped.", success, skipped);
        } catch (Exception e) {
            logger.error("Error executing database schema", e);
            throw new RuntimeException("Failed to execute database schema", e);
        }
    }

    /**
     * Splits a schema SQL file into executable statements, preserving
     * DO $$ ... END $$; blocks as single atomic units.
     */
    private static List<String> splitSchemaStatements(String schema) {
        List<String> result = new ArrayList<>();
        StringBuilder current = new StringBuilder();
        boolean insideDollarBlock = false;

        for (String line : schema.split("\n")) {
            String trimmedLine = line.trim();

            // Skip pure comment lines and empty lines
            if (trimmedLine.startsWith("--") || trimmedLine.isEmpty()) {
                continue;
            }

            // Detect start of DO $$ block
            if (!insideDollarBlock && trimmedLine.startsWith("DO")) {
                insideDollarBlock = true;
                current.setLength(0);
                current.append(line).append("\n");
                continue;
            }

            // Inside a DO $$ block — accumulate until END $$;
            if (insideDollarBlock) {
                current.append(line).append("\n");
                if (trimmedLine.startsWith("END") && trimmedLine.contains("$$")) {
                    // Complete DO block — add as single statement
                    String block = current.toString().trim();
                    if (!block.endsWith(";")) block += ";";
                    result.add(block);
                    current.setLength(0);
                    insideDollarBlock = false;
                }
                continue;
            }

            // Normal mode: accumulate until semicolon
            current.append(line).append("\n");
            if (trimmedLine.endsWith(";")) {
                String statement = current.toString().trim();
                if (!statement.isEmpty()) {
                    result.add(statement);
                }
                current.setLength(0);
            }
        }

        // Handle any trailing statement without semicolon
        String remaining = current.toString().trim();
        if (!remaining.isEmpty()) {
            result.add(remaining);
        }

        return result;
    }

    /**
     * Manual medicine sync triggered by user clicking "Sync now".
     *
     * Behavior:
     * - If database is empty (first time): Force download, ignore ETag cache
     * - If database has medicines: Use standard ETag caching for efficiency
     * - Always requires explicit user action (click "Sync now")
     */
    public static void checkForMedicineUpdates(boolean forced) {
        try {
            MedicineMasterDAO medicineDAO = new MedicineMasterDAO();
            boolean databaseIsEmpty = medicineDAO.isEmpty();

            // First-time sync: Database is empty, so force download
            if (databaseIsEmpty) {
                logger.info("Medicine database is empty. User initiated first-time sync will force download...");
                forced = true;
            }

            medicineCatalogSyncService.stageRemoteUpdate(forced);
            File updateFile = findPendingMedicineUpdate();
            if (updateFile != null) {
                logger.info("Detected pending medicine update file: {}", updateFile.getAbsolutePath());
                medicineDAO.importUpdateFile(updateFile);
                medicineCatalogSyncService.markApplied(updateFile);

                File updatesDir = updateFile.getParentFile();
                String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
                File archivedFile = new File(updatesDir, "medicines_update_applied_" + timestamp + ".csv");
                if (updateFile.renameTo(archivedFile)) {
                    logger.info("Medicine update applied and archived to: {}", archivedFile.getName());
                } else {
                    logger.warn("Applied medicine update but failed to rename file for archiving.");
                }
            } else if (forced) {
                if (databaseIsEmpty) {
                    logger.warn("First-time sync requested but no medicine data available from source. Check internet connection.");
                } else {
                    logger.info("Sync complete: Medicine catalog is already up to date (no changes detected).");
                }
            }
        } catch (Exception e) {
            logger.error("Error during medicine sync (forced={}): {}", forced, e.getMessage());
            if (forced) {
                throw new RuntimeException("Medicine sync failed: " + e.getMessage(), e);
            }
        }
    }

    private static File findPendingMedicineUpdate() {
        List<File> candidateDirs = new ArrayList<>();
        File appHomeUpdates = new File(new File(System.getProperty("user.home"), APP_HOME_DIR), "updates");
        candidateDirs.add(appHomeUpdates);

        File legacyUpdates = new File("updates");
        if (!legacyUpdates.getAbsolutePath().equals(appHomeUpdates.getAbsolutePath())) {
            candidateDirs.add(legacyUpdates);
        }

        for (File dir : candidateDirs) {
            if (!dir.exists() || !dir.isDirectory()) {
                continue;
            }

            File preferredFile = new File(dir, UPDATE_FILE_NAME);
            if (preferredFile.exists() && preferredFile.isFile()) {
                return preferredFile;
            }
        }

        return null;
    }


    private static void initializeMaterializedViews(Connection conn) {
        // Obsolete: Replaced by R__Dashboard_Views.sql in Flyway
    }


    private static void startMaterializedViewRefresher() {
        // Obsolete: Replaced by startDatabaseMaintenanceTasks()
    }

    private static String readSchema() {
        try (InputStream is = DatabaseInitializer.class.getResourceAsStream("/schema.sql")) {
            if (is == null) return null;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, java.nio.charset.StandardCharsets.UTF_8))) {
                return reader.lines().collect(Collectors.joining("\n"));
            }
        } catch (Exception e) {
            logger.error("Failed to read schema.sql", e);
            return null;
        }
    }
}
