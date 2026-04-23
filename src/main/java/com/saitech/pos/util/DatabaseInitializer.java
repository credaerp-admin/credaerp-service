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
import com.saitech.pos.util.MedicineCatalogSyncService;

public class DatabaseInitializer {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseInitializer.class);
    private static final AtomicBoolean initialized = new AtomicBoolean(false);
    private static final String APP_HOME_DIR = "ArogyaPOS";
    private static final String UPDATE_FILE_NAME = "medicines_update.csv";
    private static final MedicineCatalogSyncService medicineCatalogSyncService = new MedicineCatalogSyncService();

    public static void initialize() {
        if (initialized.get() && DatabaseUtil.isConnectionHealthy()) {
            logger.debug("Database initialization skipped because the current JVM already prepared a healthy database session.");
            return;
        }

        synchronized (DatabaseInitializer.class) {
            if (initialized.get() && DatabaseUtil.isConnectionHealthy()) {
                logger.debug("Database initialization skipped because the current JVM already prepared a healthy database session.");
                return;
            }

            logger.info("Starting database initialization...");
            try (Connection conn = DatabaseUtil.getConnection()) {
                String schema = readSchema();
                if (schema == null || schema.isEmpty()) {
                    throw new IllegalStateException("Could not read schema.sql from resources");
                }

                // Execute schema with proper statement splitting
                executeSchema(conn, schema);

                // Ensure schema is up to date with migrations - this is critical!
                applyMigrations(conn);

                // OPTIMIZATION: Move heavy data initialization to a background thread to prevent UI freezing
                new Thread(() -> {
                    try {
                        logger.info("Background task: Starting master data initialization...");
                        new MedicineMasterDAO().initializeMasterData();
                        new HsnMasterDAO().initializeMasterData();

                        // Check for external updates (Single-click sync support)
                        checkForMedicineUpdates(false);
                        logger.info("Background task: Master data initialization completed.");
                    } catch (Exception e) {
                        logger.error("Error in background data initialization", e);
                    }
                }, "Database-Data-Init-Thread").start();

                initialized.set(true);
                logger.info("Database initialization and migrations completed successfully.");
            } catch (Exception e) {
                initialized.set(false);
                logger.error("Failed to initialize database", e);
                throw new IllegalStateException("Database initialization failed", e);
            }
        }
    }

    private static void applyMigrations(Connection conn) {
        logger.info("Ensuring database schema is up to date (running migrations)...");
        try (Statement stmt = conn.createStatement()) {
            // 0. CRITICAL: Ensure filing_period columns exist in sales_invoice and purchase_invoice
            // This is critical for GST compliance and must be present before any queries
            addColumnIfNotExists(stmt, "sales_invoice", "filing_period", "VARCHAR(7)");
            addColumnIfNotExists(stmt, "purchase_invoice", "filing_period", "VARCHAR(7)");

            // 1. Add loyalty columns to sales_invoice if they don't exist
            addColumnIfNotExists(stmt, "sales_invoice", "loyalty_points_redeemed", "INTEGER DEFAULT 0");
            addColumnIfNotExists(stmt, "sales_invoice", "loyalty_amount_redeemed", "DECIMAL(12,2) DEFAULT 0");
            
            // 2. Add other potential missing columns for transactional integrity if needed
            addColumnIfNotExists(stmt, "sales_invoice", "applied_credit_note_no", "VARCHAR(100)");
            addColumnIfNotExists(stmt, "sales_invoice", "applied_credit_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "sales_invoice", "reissued_credit_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "held_sale_item", "loose_quantity", "INTEGER DEFAULT 0");
            addColumnIfNotExists(stmt, "held_sale_item", "unit_ratio", "DECIMAL(10,2) DEFAULT 1");
            addColumnIfNotExists(stmt, "held_sale_item", "is_loose", "BOOLEAN DEFAULT FALSE");
            addColumnIfNotExists(stmt, "held_sale_item", "free_quantity", "INTEGER DEFAULT 0");
            
            // 3. Add performance indexes for searching and reporting (vital for long-term production scaling)
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_item_tenant_name ON item (tenant_id, name)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date ON sales_invoice (tenant_id, invoice_date DESC)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date ON purchase_invoice (tenant_id, invoice_date DESC)");

            // 4. Update sales_return schema for credit note and refund support
            addColumnIfNotExists(stmt, "sales_return", "redeemable_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "sales_return", "refund_mode", "VARCHAR(50)");
            addColumnIfNotExists(stmt, "sales_return", "refund_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "sales_return", "credit_status", "VARCHAR(20) DEFAULT 'Available'");

            logger.info("Schema migration checks and performance indexing completed.");
        } catch (Exception e) {
            logger.error("Error during schema migrations", e);
            // We don't throw here to avoid blocking app startup for minor migration issues, 
            // unless they are critical.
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

    private static void executeSchema(Connection conn, String schema) {
        logger.info("Executing database schema initialization...");
        try (Statement stmt = conn.createStatement()) {
            // Split schema into individual statements by semicolon
            // Handle DO blocks and other complex statements
            String[] statements = schema.split(";");
            
            for (String statement : statements) {
                String trimmed = statement.trim();
                if (trimmed.isEmpty()) {
                    continue;
                }
                
                try {
                    // Re-add semicolon for DO blocks and ensure proper termination
                    if (trimmed.startsWith("DO") || trimmed.contains("BEGIN")) {
                        trimmed = trimmed + ";";
                    }
                    
                    stmt.execute(trimmed);
                    logger.debug("Executed schema statement successfully");
                } catch (Exception e) {
                    // Log but don't fail on individual statement errors
                    // Some statements might fail if already exists
                    logger.debug("Schema statement execution result: {}", e.getMessage());
                }
            }
            logger.info("Schema initialization completed.");
        } catch (Exception e) {
            logger.error("Error executing database schema", e);
            throw new RuntimeException("Failed to execute database schema", e);
        }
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
