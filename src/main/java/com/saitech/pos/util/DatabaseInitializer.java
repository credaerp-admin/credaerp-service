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

                // Now that all tables exist, create performance indexes
                DatabaseUtil.initializeIndexes();

                // OPTIMIZATION: Move heavy data initialization to a background thread to prevent UI freezing
                // On first boot (no users yet), skip heavy catalog init — the setup wizard hasn't
                // collected the business vertical yet, so loading 600K pharmacy records is premature.
                boolean isFirstBoot = isFirstBootState(conn);
                if (isFirstBoot) {
                    logger.info("First boot detected (no users). Deferring master data init until after setup wizard.");
                } else {
                    new Thread(() -> {
                        try {
                            // Load business profile and init feature flags early
                            BusinessProfile profile = new BusinessProfileDAO().getProfile();
                            FeatureFlags.init(profile);
                            TenantContext.setBusinessProfile(profile);
                            logger.info("Business profile loaded: vertical={}, name={}",
                                    profile.getVertical(), profile.getBusinessName());

                            // Medicine catalog and HSN init only for pharmacy vertical
                            if (FeatureFlags.isMedicineCatalogEnabled()) {
                                logger.info("Background task: Starting medicine master data initialization...");
                                new MedicineMasterDAO().initializeMasterData();
                                new HsnMasterDAO().initializeMasterData();
                                checkForMedicineUpdates(false);
                                logger.info("Background task: Medicine master data initialization completed.");
                            } else {
                                logger.info("Background task: Skipping medicine catalog (vertical={}).",
                                        profile.getVertical());
                                // HSN master is useful for all GST-registered businesses
                                new HsnMasterDAO().initializeMasterData();
                            }
                            logger.info("Background task: Master data initialization completed.");
                        } catch (Exception e) {
                            logger.error("Error in background data initialization", e);
                        }
                    }, "Database-Data-Init-Thread").start();
                }

                initialized.set(true);
                logger.info("Database initialization and migrations completed successfully.");
            } catch (Exception e) {
                initialized.set(false);
                logger.error("Failed to initialize database", e);
                throw new IllegalStateException("Database initialization failed", e);
            }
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
            // 0. CRITICAL: Ensure filing_period columns exist in sales_invoice and purchase_invoice
            // This is critical for GST compliance and must be present before any queries
            addColumnIfNotExists(stmt, "sales_invoice", "filing_period", "VARCHAR(7)");
            addColumnIfNotExists(stmt, "purchase_invoice", "filing_period", "VARCHAR(7)");
            
            // Fix: Explicitly add new columns since the schema.sql IF NOT EXISTS blocks fail to execute
            addColumnIfNotExists(stmt, "purchase_invoice", "vendor_invoice_no", "VARCHAR(50)");
            addColumnIfNotExists(stmt, "purchase_invoice", "place_of_supply_state_code", "VARCHAR(2)");
            addColumnIfNotExists(stmt, "purchase_invoice", "is_reverse_charge", "BOOLEAN DEFAULT FALSE");
            addColumnIfNotExists(stmt, "customer", "opening_balance", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "customer", "credit_limit", "DECIMAL(10,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "customer", "credit_balance", "DECIMAL(10,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "tax", "tax_type", "VARCHAR(20) DEFAULT 'TAXABLE'");
            
            // Add retail-specific item fields
            addColumnIfNotExists(stmt, "item", "color", "VARCHAR(50)");
            addColumnIfNotExists(stmt, "item", "size", "VARCHAR(50)");
            addColumnIfNotExists(stmt, "item", "style_code", "VARCHAR(100)");
            addColumnIfNotExists(stmt, "item", "material", "VARCHAR(100)");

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
            
            // Task 3: Idempotency Unique Constraint
            try {
                stmt.execute("ALTER TABLE sales_invoice ADD CONSTRAINT uk_invoice_no_tenant UNIQUE (invoice_no, tenant_id)");
            } catch (Exception e) {
                // Constraint might already exist
            }

            // 4. Update sales_return schema for credit note and refund support
            addColumnIfNotExists(stmt, "sales_return", "redeemable_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "sales_return", "refund_mode", "VARCHAR(50)");
            addColumnIfNotExists(stmt, "sales_return", "refund_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "sales_return", "credit_status", "VARCHAR(20) DEFAULT 'Available'");

            // 5. Add IGST and tax breakdown columns for 100% GST compliance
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

            // 6. Post-Certification Hardening (GSTR-2B Reconciliation, Locking, Audit Trail)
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
            
            // Ensure audit_log table is robust for regulatory scrutiny
            addColumnIfNotExists(stmt, "audit_log", "old_values", "JSONB");
            addColumnIfNotExists(stmt, "audit_log", "new_values", "JSONB");
            addColumnIfNotExists(stmt, "audit_log", "ip_address", "VARCHAR(45)");
            
            addColumnIfNotExists(stmt, "purchase_return", "cgst_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "purchase_return", "sgst_amount", "DECIMAL(12,2) DEFAULT 0");
            
            // IRN/E-Invoice columns for sales_invoice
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
            addColumnIfNotExists(stmt, "purchase_return", "igst_amount", "DECIMAL(12,2) DEFAULT 0");
            
            addColumnIfNotExists(stmt, "purchase_return_item", "cgst_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "purchase_return_item", "sgst_amount", "DECIMAL(12,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "purchase_return_item", "igst_amount", "DECIMAL(12,2) DEFAULT 0");

            // 5.1 Unit Quantity Code (UQC) for HSN Summary
            addColumnIfNotExists(stmt, "unit", "uqc_code", "VARCHAR(10)");
            
            // 6. Dual Discount Support (Pharmacy specific)
            addColumnIfNotExists(stmt, "sales_item", "scheme_discount_percent", "DECIMAL(5,2) DEFAULT 0");
            addColumnIfNotExists(stmt, "purchase_item", "scheme_discount_percent", "DECIMAL(5,2) DEFAULT 0");
            
            // 7. Item Variant support for Transactional Tables
            addColumnIfNotExists(stmt, "sales_item", "variant_id", "INTEGER REFERENCES item_variant(id)");
            addColumnIfNotExists(stmt, "purchase_item", "variant_id", "INTEGER REFERENCES item_variant(id)");
            addColumnIfNotExists(stmt, "sales_return_item", "variant_id", "INTEGER REFERENCES item_variant(id)");
            addColumnIfNotExists(stmt, "purchase_return_item", "variant_id", "INTEGER REFERENCES item_variant(id)");
            addColumnIfNotExists(stmt, "held_sale_item", "variant_id", "INTEGER REFERENCES item_variant(id)");
            
            addColumnIfNotExists(stmt, "sales_invoice", "exchange_linked_invoice_id", "INTEGER");
            addColumnIfNotExists(stmt, "item", "gender", "VARCHAR(20)");

            // Phase 2: E-Invoice and Transport Details
            addColumnIfNotExists(stmt, "sales_invoice", "irn", "VARCHAR(100)");
            addColumnIfNotExists(stmt, "sales_invoice", "ack_no", "VARCHAR(50)");
            addColumnIfNotExists(stmt, "sales_invoice", "ack_date", "TIMESTAMP");
            addColumnIfNotExists(stmt, "sales_invoice", "signed_qr_code", "TEXT");
            addColumnIfNotExists(stmt, "sales_invoice", "transporter_id", "VARCHAR(20)");
            addColumnIfNotExists(stmt, "sales_invoice", "transporter_name", "VARCHAR(100)");
            addColumnIfNotExists(stmt, "sales_invoice", "vehicle_no", "VARCHAR(20)");
            addColumnIfNotExists(stmt, "sales_invoice", "distance", "DECIMAL(10,2)");
            
            // Phase 3: E-Invoice Hardening (Audit Log)
            String createAuditLogSql = "CREATE TABLE IF NOT EXISTS einvoice_audit_log (" +
                "id BIGSERIAL PRIMARY KEY, " +
                "tenant_id INT NOT NULL, " +
                "invoice_id INT NOT NULL, " +
                "request_json TEXT, " +
                "response_json TEXT, " +
                "status VARCHAR(20), " +
                "error_message TEXT, " +
                "created_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)";
            stmt.execute(createAuditLogSql);
            
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_einvoice_audit_invoice ON einvoice_audit_log(invoice_id)");
            stmt.execute("CREATE INDEX IF NOT EXISTS idx_einvoice_audit_tenant ON einvoice_audit_log(tenant_id)");
            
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
