package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.File;
import java.sql.Connection;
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
import com.saitech.pos.util.MedicineCatalogSyncService;
import com.saitech.pos.util.FeatureFlags;

public class DatabaseInitializer {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseInitializer.class);
    private static final AtomicBoolean initialized = new AtomicBoolean(false);
    // Check Tillio home dir first, fallback to legacy ArogyaPOS
    private static final String APP_HOME_DIR = resolveAppHomeDir();
    private static final String UPDATE_FILE_NAME = "medicines_update.csv";
    private static final MedicineCatalogSyncService medicineCatalogSyncService = new MedicineCatalogSyncService();

    private static String resolveAppHomeDir() {
        File tillio = new File(System.getProperty("user.home"), "Tillio");
        if (tillio.exists()) return "Tillio";
        File legacy = new File(System.getProperty("user.home"), "ArogyaPOS");
        if (legacy.exists()) return "ArogyaPOS";
        return "Tillio"; // default for new installs
    }

    public static void initialize() {
        if (initialized.get() && DatabaseUtil.isConnectionHealthy()) {
            return;
        }

        synchronized (DatabaseInitializer.class) {
            if (initialized.get() && DatabaseUtil.isConnectionHealthy()) {
                return;
            }

            logger.info("Starting database critical initialization...");
            try (Connection conn = DatabaseUtil.getConnection()) {
                // PHASE 1: Critical (Blocking) Initialization
                // Just check if we can connect and if core table exists
                if (!isCoreSchemaPresent(conn)) {
                    logger.info("Core schema missing. Running initial schema setup...");
                    String schema = readSchema();
                    executeSchema(conn, schema);
                }

                // PHASE 2: Non-Critical (Asynchronous) Initialization
                // Move migrations, indexes, and master data to background
                AppExecutor.execute(() -> {
                    logger.info("Background task: Starting secondary DB initialization (Migrations, Indexes, Master Data)...");
                    
                    // 1. Run migrations and views
                    try (Connection bgConn = DatabaseUtil.getConnection()) {
                        applyMigrations(bgConn);
                        initializeMaterializedViews(bgConn);
                        
                        // Load business profile
                        BusinessProfile profile = new BusinessProfileDAO().getProfile();
                        FeatureFlags.init(profile);
                        TenantContext.setBusinessProfile(profile);
                    } catch (Exception e) {
                        logger.error("Error in migration/view/profile initialization", e);
                    }

                    // 2. Initialize performance indexes (manages its own connection)
                    DatabaseUtil.initializeIndexes();

                    // 3. Medicine catalog and HSN init (manage their own connections)
                    if (FeatureFlags.isMedicineCatalogEnabled()) {
                        new MedicineMasterDAO().initializeMasterData();
                        new HsnMasterDAO().initializeMasterData();
                        checkForMedicineUpdates(false);
                    } else {
                        new HsnMasterDAO().initializeMasterData();
                    }
                    
                    // 4. Start background refresh scheduler for materialized views
                    startMaterializedViewRefresher();

                    logger.info("Background task: Secondary DB initialization completed.");
                });

                initialized.set(true);
                logger.info("Critical database initialization completed successfully.");
            } catch (Exception e) {
                initialized.set(false);
                logger.error("Failed to initialize database", e);
                throw new IllegalStateException("Database initialization failed", e);
            }
        }
    }

    private static boolean isCoreSchemaPresent(Connection conn) {
        try (Statement stmt = conn.createStatement();
             var rs = stmt.executeQuery("SELECT 1 FROM information_schema.tables WHERE table_name = 'app_user' LIMIT 1")) {
            return rs.next();
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Checks whether this is a first-boot scenario (no users exist yet).
     * On first boot, the setup wizard hasn't been completed so the business
     * vertical is unknown — we must not eagerly load vertical-specific data.
     */
    private static boolean isFirstBootState(Connection conn) {
        try (Statement stmt = conn.createStatement();
             var rs = stmt.executeQuery("SELECT COUNT(*) FROM app_user")) {
            if (rs.next()) {
                return rs.getInt(1) == 0;
            }
        } catch (Exception e) {
            logger.debug("Could not check first-boot state: {}", e.getMessage());
        }
        return false;
    }

    private static void applyMigrations(Connection conn) {
        logger.info("Ensuring database schema is up to date (running migrations)...");
        try (Statement stmt = conn.createStatement()) {
            
            // Migration: v1_core_gst (Missing transactional columns)
            if (!DatabaseUtil.isMigrationApplied("v1_core_gst")) {
                addColumnIfNotExists(stmt, "sales_invoice", "filing_period", "VARCHAR(7)");
                addColumnIfNotExists(stmt, "purchase_invoice", "filing_period", "VARCHAR(7)");
                addColumnIfNotExists(stmt, "purchase_invoice", "vendor_invoice_no", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "purchase_invoice", "place_of_supply_state_code", "VARCHAR(2)");
                addColumnIfNotExists(stmt, "purchase_invoice", "is_reverse_charge", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "customer", "opening_balance", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "customer", "credit_limit", "DECIMAL(10,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "customer", "credit_balance", "DECIMAL(10,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "tax", "tax_type", "VARCHAR(20) DEFAULT 'TAXABLE'");
                addColumnIfNotExists(stmt, "item", "color", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "item", "size", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "item", "style_code", "VARCHAR(100)");
                addColumnIfNotExists(stmt, "item", "material", "VARCHAR(100)");
                DatabaseUtil.markMigrationApplied("v1_core_gst");
            }

            // Migration: v2_audit_and_loyalty
            if (!DatabaseUtil.isMigrationApplied("v2_audit_and_loyalty")) {
                addColumnIfNotExists(stmt, "sales_invoice", "loyalty_points_redeemed", "INTEGER DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_invoice", "loyalty_amount_redeemed", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_invoice", "applied_credit_note_no", "VARCHAR(100)");
                addColumnIfNotExists(stmt, "sales_invoice", "applied_credit_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_invoice", "reissued_credit_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "held_sale_item", "loose_quantity", "INTEGER DEFAULT 0");
                addColumnIfNotExists(stmt, "held_sale_item", "unit_ratio", "DECIMAL(10,2) DEFAULT 1");
                addColumnIfNotExists(stmt, "held_sale_item", "is_loose", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "held_sale_item", "free_quantity", "INTEGER DEFAULT 0");
                addUniqueConstraintIfNotExists(stmt, "sales_invoice", "uk_invoice_no_tenant", "invoice_no, tenant_id");
                addColumnIfNotExists(stmt, "sales_return", "redeemable_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_return", "refund_mode", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "sales_return", "refund_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_return", "credit_status", "VARCHAR(20) DEFAULT 'Available'");
                DatabaseUtil.markMigrationApplied("v2_audit_and_loyalty");
            }

            // Migration: v3_gst_full_compliance
            if (!DatabaseUtil.isMigrationApplied("v3_gst_full_compliance")) {
                addColumnIfNotExists(stmt, "sales_invoice", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_item", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_item", "is_interstate", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "sales_return", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_return_item", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "purchase_invoice", "cgst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "purchase_invoice", "sgst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "purchase_invoice", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "purchase_invoice", "itc_eligibility", "VARCHAR(20) DEFAULT 'ELIGIBLE'");
                addColumnIfNotExists(stmt, "purchase_item", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "purchase_item", "is_interstate", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "purchase_item", "hsn_code", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "purchase_item", "itc_eligibility", "VARCHAR(20) DEFAULT 'ELIGIBLE'");
                addColumnIfNotExists(stmt, "purchase_item", "blocked_reason", "TEXT");
                DatabaseUtil.markMigrationApplied("v3_gst_full_compliance");
            }

            // Migration: v4_portal_recon
            if (!DatabaseUtil.isMigrationApplied("v4_portal_recon")) {
                stmt.execute("CREATE TABLE IF NOT EXISTS gst_2b_import (" +
                        "id SERIAL PRIMARY KEY, " +
                        "tenant_id INTEGER NOT NULL, " +
                        "gstin VARCHAR(15), " +
                        "supplier_gstin VARCHAR(15), " +
                        "invoice_no VARCHAR(50), " +
                        "invoice_date DATE, " +
                        "taxable_value DECIMAL(18,2), " +
                        "cgst DECIMAL(18,2), " +
                        "sgst DECIMAL(18,2), " +
                        "igst DECIMAL(18,2), " +
                        "source_json TEXT, " +
                        "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");

                stmt.execute("CREATE TABLE IF NOT EXISTS gst_upload_log (" +
                        "id SERIAL PRIMARY KEY, " +
                        "tenant_id INTEGER NOT NULL, " +
                        "period VARCHAR(10) NOT NULL, " +
                        "upload_type VARCHAR(20) NOT NULL, " +
                        "status VARCHAR(20), " +
                        "message TEXT, " +
                        "response_payload TEXT, " +
                        "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");

                stmt.execute("CREATE TABLE IF NOT EXISTS gst_return_snapshot (" +
                        "id SERIAL PRIMARY KEY, " +
                        "tenant_id INTEGER NOT NULL, " +
                        "gstin VARCHAR(15), " +
                        "period VARCHAR(10) NOT NULL, " +
                        "type VARCHAR(20) NOT NULL, " +
                        "json_data TEXT, " +
                        "status VARCHAR(20), " +
                        "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)");

                addColumnIfNotExists(stmt, "gst_filing_period", "status", "VARCHAR(20) DEFAULT 'OPEN'");
                addColumnIfNotExists(stmt, "gst_filing_period", "locked_at", "TIMESTAMP");
                addColumnIfNotExists(stmt, "sales_invoice", "locked", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "purchase_invoice", "locked", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "sales_return", "locked", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "purchase_return", "locked", "BOOLEAN DEFAULT FALSE");
                addColumnIfNotExists(stmt, "audit_log", "old_values", "JSONB");
                addColumnIfNotExists(stmt, "audit_log", "new_values", "JSONB");
                addColumnIfNotExists(stmt, "audit_log", "ip_address", "VARCHAR(45)");
                DatabaseUtil.markMigrationApplied("v4_portal_recon");
            }

            // Migration: v5_einvoice_and_uqc
            if (!DatabaseUtil.isMigrationApplied("v5_einvoice_and_uqc")) {
                addColumnIfNotExists(stmt, "sales_invoice", "irn", "VARCHAR(100)");
                addColumnIfNotExists(stmt, "sales_invoice", "ack_no", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "sales_invoice", "ack_date", "TIMESTAMP");
                addColumnIfNotExists(stmt, "sales_invoice", "signed_qr_code", "TEXT");
                addColumnIfNotExists(stmt, "sales_invoice", "irn_status", "VARCHAR(30) DEFAULT 'PENDING'");
                addColumnIfNotExists(stmt, "sales_invoice", "irn_error_msg", "TEXT");
                addColumnIfNotExists(stmt, "sales_invoice", "irn_retry_count", "INTEGER DEFAULT 0");
                addColumnIfNotExists(stmt, "sales_invoice", "last_retry_at", "TIMESTAMP");
                addColumnIfNotExists(stmt, "sales_invoice", "transporter_id", "VARCHAR(50)");
                addColumnIfNotExists(stmt, "sales_invoice", "distance", "DECIMAL(10,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "unit", "uqc_code", "VARCHAR(10)");
                addColumnIfNotExists(stmt, "sales_item", "scheme_discount_percent", "DECIMAL(5,2) DEFAULT 0");
                addColumnIfNotExists(stmt, "purchase_item", "scheme_discount_percent", "DECIMAL(5,2) DEFAULT 0");

                // Dashboard Performance Indexes
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_doctor_name ON sales_invoice (tenant_id, doctor_name) WHERE doctor_name IS NOT NULL AND doctor_name != ''");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_sales_invoice_analytics ON sales_invoice (tenant_id, invoice_date, status) INCLUDE (id)");
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_sales_item_analytics ON sales_item (tenant_id, sales_id, item_id, quantity)");

                // Performance: E-Invoice worker queue
                stmt.execute("CREATE INDEX IF NOT EXISTS idx_sales_invoice_irn_queue ON sales_invoice (irn_status, irn_retry_count, created_at) " +
                        "WHERE irn_status IN ('PENDING', 'FAILED')");

                // NOTE: ANALYZE removed from migration (C3 fix).
                // PostgreSQL autovacuum handles routine stats refresh.
                // A targeted weekly ANALYZE runs via the background scheduler.

                DatabaseUtil.markMigrationApplied("v5_einvoice_and_uqc");
            }

            logger.info("Schema migrations check completed.");
        } catch (Exception e) {
            logger.error("Error during schema migrations", e);
        }
    }

    private static void addColumnIfNotExists(Statement stmt, String table, String column, String definition) throws java.sql.SQLException {
        String checkSql = String.format(
            "SELECT count(*) FROM information_schema.columns WHERE table_name = '%s' AND column_name = '%s'",
            table.toLowerCase(), column.toLowerCase()
        );
        
        try (java.sql.ResultSet rs = stmt.executeQuery(checkSql)) {
            if (rs.next() && rs.getInt(1) == 0) {
                logger.info("Migration required: Adding column {} to table {}", column, table);
                String alterSql = String.format("ALTER TABLE %s ADD COLUMN %s %s", table, column, definition);
                stmt.execute(alterSql);
                logger.info("Successfully added column {} to table {}", column, table);
            }
        }
    }

    private static void addUniqueConstraintIfNotExists(Statement stmt, String table, String constraintName, String columns) throws java.sql.SQLException {
        String checkSql = String.format(
            "SELECT count(*) FROM information_schema.table_constraints WHERE table_name = '%s' AND constraint_name = '%s'",
            table.toLowerCase(), constraintName.toLowerCase()
        );
        
        try (java.sql.ResultSet rs = stmt.executeQuery(checkSql)) {
            if (rs.next() && rs.getInt(1) == 0) {
                logger.info("Migration required: Adding unique constraint {} to table {}", constraintName, table);
                String alterSql = String.format("ALTER TABLE %s ADD CONSTRAINT %s UNIQUE (%s)", table, constraintName, columns);
                stmt.execute(alterSql);
                logger.info("Successfully added unique constraint {} to table {}", constraintName, table);
            }
        }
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

    public static void checkForMedicineUpdates(boolean forced) {
        try {
            medicineCatalogSyncService.stageRemoteUpdate(forced);
            File updateFile = findPendingMedicineUpdate();
            if (updateFile != null) {
                logger.info("Detected pending medicine update file: {}", updateFile.getAbsolutePath());
                new MedicineMasterDAO().importUpdateFile(updateFile);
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
                logger.info("Forced sync complete: No new medicine updates found at source.");
            }
        } catch (Exception e) {
            logger.error("Error during medicine update check (forced={}): {}", forced, e.getMessage());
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
        // v4: Fixed N+1 correlated subquery in monthly_profit CTE + per-tenant RANK() for top-selling
        if (DatabaseUtil.isMigrationApplied("mvw_dashboard_stats_v4")) {
            return;
        }

        logger.info("Initializing Materialized Views for dashboard performance (v4)...");
        try (InputStream is = DatabaseInitializer.class.getResourceAsStream("/mvw_dashboard_stats.sql")) {
            if (is == null) {
                logger.warn("mvw_dashboard_stats.sql not found in resources.");
                return;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is));
                 Statement stmt = conn.createStatement()) {
                String sql = reader.lines().collect(Collectors.joining("\n"));
                for (String statement : splitSchemaStatements(sql)) {
                    stmt.execute(statement);
                }
                DatabaseUtil.markMigrationApplied("mvw_dashboard_stats_v4");
                logger.info("Materialized Views v4 initialized successfully.");
            }
        } catch (Exception e) {
            logger.error("Error initializing Materialized Views", e);
        }
    }

    private static void startMaterializedViewRefresher() {
        // Refresh MV every 15 minutes (non-blocking CONCURRENTLY — does not lock reads)
        AppExecutor.scheduleAtFixedRate(() -> {
            logger.debug("Background task: Refreshing Materialized Views...");
            try (Connection conn = DatabaseUtil.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.execute("REFRESH MATERIALIZED VIEW CONCURRENTLY mvw_dashboard_stats");
                logger.debug("Background task: Materialized Views refreshed.");
            } catch (Exception e) {
                logger.warn("Background task: Failed to refresh Materialized Views: {}", e.getMessage());
            }
        }, 15, 15, java.util.concurrent.TimeUnit.MINUTES);

        // C3 Fix: Run targeted ANALYZE weekly to keep planner statistics current.
        // PostgreSQL autovacuum handles routine stats, but a weekly explicit pass
        // ensures freshness after bulk imports (medicine catalog, purchase imports).
        AppExecutor.scheduleAtFixedRate(() -> {
            logger.info("Background task: Running weekly ANALYZE for query planner...");
            try (Connection conn = DatabaseUtil.getConnection();
                 Statement stmt = conn.createStatement()) {
                stmt.execute("ANALYZE sales_invoice");
                stmt.execute("ANALYZE sales_item");
                stmt.execute("ANALYZE purchase_invoice");
                stmt.execute("ANALYZE purchase_item");
                stmt.execute("ANALYZE item_batch");
                logger.info("Background task: Weekly ANALYZE completed.");
            } catch (Exception e) {
                logger.warn("Background task: ANALYZE failed (non-critical): {}", e.getMessage());
            }
        }, 60, 60L * 24 * 7, java.util.concurrent.TimeUnit.MINUTES);
    }

    private static String readSchema() {
        try (InputStream is = DatabaseInitializer.class.getResourceAsStream("/schema.sql")) {
            if (is == null) return null;
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is))) {
                // Filter out lines that are purely comments to avoid issues with multi-line statements
                return reader.lines()
                    .filter(line -> !line.trim().startsWith("--"))
                    .collect(Collectors.joining("\n"));
            }
        } catch (Exception e) {
            logger.error("Error reading schema.sql from resources", e);
            return null;
        }
    }
}
