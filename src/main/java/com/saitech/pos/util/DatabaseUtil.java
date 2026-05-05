package com.saitech.pos.util;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DatabaseUtil {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseUtil.class);
    private static volatile HikariDataSource dataSource;
    private static final DataSourceFactory DEFAULT_DATA_SOURCE_FACTORY = HikariDataSource::new;
    private static final RetrySleeper DEFAULT_RETRY_SLEEPER = Thread::sleep;
    private static volatile DataSourceFactory dataSourceFactory = DEFAULT_DATA_SOURCE_FACTORY;
    private static volatile RetrySleeper retrySleeper = DEFAULT_RETRY_SLEEPER;

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final long RETRY_BASE_DELAY_MS = 500;
    private static final ReentrantLock poolLock = new ReentrantLock();
    private static final AtomicBoolean indexesInitialized = new AtomicBoolean(false);
    private static final AtomicBoolean schemaMigrationTableEnsured = new AtomicBoolean(false);
    private static final java.util.Set<String> appliedMigrations = java.util.concurrent.ConcurrentHashMap.newKeySet();

    @FunctionalInterface
    interface DataSourceFactory {
        HikariDataSource create(HikariConfig config);
    }

    @FunctionalInterface
    interface RetrySleeper {
        void sleep(long delayMs) throws InterruptedException;
    }

    private static HikariDataSource getOrCreateDataSource() throws SQLException {
        if (dataSource == null || dataSource.isClosed()) {
            poolLock.lock();
            try {
                if (dataSource == null || dataSource.isClosed()) {
                    HikariConfig config = new HikariConfig();
                    int maxPoolSize = Math.max(2, Constants.DB_POOL_MAX_SIZE);
                    int minIdle = Math.max(0, Math.min(Constants.DB_POOL_MIN_IDLE, maxPoolSize));
                    config.setJdbcUrl(Constants.DB_URL);
                    config.setUsername(Constants.DB_USER);
                    config.setPassword(Constants.DB_PASSWORD);
                    config.setDriverClassName(Constants.DB_DRIVER);
                    config.setMaximumPoolSize(maxPoolSize);
                    config.setMinimumIdle(minIdle);
                    config.setConnectionTimeout(Constants.DB_POOL_CONNECTION_TIMEOUT);
                    config.setIdleTimeout(Constants.DB_POOL_IDLE_TIMEOUT);
                    config.setMaxLifetime(Constants.DB_POOL_MAX_LIFETIME);
                    config.setValidationTimeout(Constants.DB_POOL_VALIDATION_TIMEOUT);
                    config.setPoolName(Constants.APP_NAME + "-Pool");
                    if (Constants.DB_POOL_KEEPALIVE_TIME > 0) {
                        config.setKeepaliveTime(Constants.DB_POOL_KEEPALIVE_TIME);
                    }
                    if (Constants.DB_POOL_LEAK_DETECTION_THRESHOLD > 0) {
                        config.setLeakDetectionThreshold(Constants.DB_POOL_LEAK_DETECTION_THRESHOLD);
                    }

                    if (isPostgresUrl(Constants.DB_URL)) {
                        config.addDataSourceProperty("ApplicationName", Constants.APP_NAME);
                        config.addDataSourceProperty("reWriteBatchedInserts", "true");
                        config.addDataSourceProperty("tcpKeepAlive", "true");
                    }

                    logger.info("Initializing HikariCP connection pool for database: {} (driver: {})",
                            Constants.DB_URL, Constants.DB_DRIVER);
                    dataSource = createDataSource(config);

                    // NOTE: Do NOT call initializeIndexes() here.
                    // The pool is created before schema init runs, so tables may not exist yet.
                    // DatabaseInitializer calls initializeIndexes() after schema execution.
                }
            } finally {
                poolLock.unlock();
            }
        }
        return dataSource;
    }

    public static Connection getConnection() throws SQLException {
        SQLException lastException = null;
        for (int attempt = 1; attempt <= MAX_RETRY_ATTEMPTS; attempt++) {
            try {
                Connection rawConnection = getOrCreateDataSource().getConnection();
                Connection wrapped = MonitoringJdbc.wrapConnection(rawConnection);
                logger.debug("Database connection acquired: {}", wrapped);
                return wrapped;
            } catch (SQLException e) {
                lastException = e;
                if (attempt < MAX_RETRY_ATTEMPTS) {
                    long delay = RETRY_BASE_DELAY_MS * (long) Math.pow(2, attempt - 1);
                    logger.warn("Database connection attempt {} failed, retrying in {}ms: {}", 
                        attempt, delay, e.getMessage());
                    try {
                        retrySleeper.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        throw e;
                    }
                }
            }
        }
        logger.error("Database connection failed after {} attempts", MAX_RETRY_ATTEMPTS);
        throw lastException;
    }

    /**
     * Get a standalone connection NOT from the pool.
     * Useful for long-running tasks like LISTEN/NOTIFY.
     */
    public static Connection getStandaloneConnection() throws SQLException {
        try {
            Class.forName(Constants.DB_DRIVER);
            return java.sql.DriverManager.getConnection(Constants.DB_URL, Constants.DB_USER, Constants.DB_PASSWORD);
        } catch (ClassNotFoundException e) {
            throw new SQLException("Database driver not found", e);
        }
    }

    public static void closePool() {
        HikariDataSource currentDataSource;
        poolLock.lock();
        try {
            currentDataSource = dataSource;
            dataSource = null;
        } finally {
            poolLock.unlock();
        }
        if (currentDataSource != null && !currentDataSource.isClosed()) {
            logger.info("Closing HikariCP connection pool");
            currentDataSource.close();
        }
    }

    /**
     * Check if database connection is healthy
     */
    public static boolean isConnectionHealthy() {
        try (Connection conn = getConnection()) {
            return conn.isValid(3);
        } catch (SQLException e) {
            return false;
        }
    }

    public static long getDatabaseSize() {
        if (!isPostgresUrl(Constants.DB_URL)) {
            return 0;
        }
        String sql = "SELECT pg_database_size(current_database()) as size";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                return rs.getLong("size");
            }
        } catch (SQLException e) {
            logger.error("Error getting database size", e);
        }
        return 0;
    }

    public static void refreshDashboardMaterializedView(boolean concurrently) {
        String sql = concurrently 
            ? "REFRESH MATERIALIZED VIEW CONCURRENTLY mvw_dashboard_stats"
            : "REFRESH MATERIALIZED VIEW mvw_dashboard_stats";
        
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
            logger.info("Dashboard materialized view refreshed (concurrently={}).", concurrently);
        } catch (SQLException e) {
            // PostgreSQL Error 55000: 'mvw_dashboard_stats' has not yet been populated
            // If concurrent refresh fails because it's not populated, retry non-concurrently.
            if (concurrently && "55000".equals(e.getSQLState())) {
                logger.warn("Concurrent refresh failed (not populated). Retrying non-concurrently...");
                refreshDashboardMaterializedView(false);
            } else {
                logger.error("Failed to refresh dashboard materialized view: {}", e.getMessage());
            }
        }
    }

    public static void initializeIndexes() {
        if (!indexesInitialized.compareAndSet(false, true)) {
            return;
        }

        // OPTIMIZATION: Check if indexes are already created via schema_version
        if (isMigrationApplied("performance_indexes_v5")) {
            logger.info("Performance indexes (v5) already exist. Skipping index initialization.");
            return;
        }

        logger.info("Ensuring critical database performance indexes (v5) exist...");
        String[] indexStatements = {
            // Extension for fast fuzzy search
            "CREATE EXTENSION IF NOT EXISTS pg_trgm",
            
            // Dashboard & Report Speed
            "CREATE INDEX IF NOT EXISTS idx_mvw_dashboard_tenant ON mvw_dashboard_stats (tenant_id)",
            "CREATE INDEX IF NOT EXISTS idx_category_tenant_name ON category (tenant_id, name)",
            
            // Inventory & Medicine Master (GIN for fast search)
            "CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_trgm ON medicine_master USING gin (brand_name gin_trgm_ops)",
            "CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_trgm ON medicine_master USING gin (generic_name gin_trgm_ops)",
            
            // Join Optimizations
            "CREATE INDEX IF NOT EXISTS idx_sales_item_sales_id ON sales_item (sales_id)",
            "CREATE INDEX IF NOT EXISTS idx_sales_item_item_id ON sales_item (item_id)",
            "CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_id ON purchase_item (purchase_id)",
            "CREATE INDEX IF NOT EXISTS idx_purchase_item_item_id ON purchase_item (item_id)",
            
            // Existing Performance Indexes (Consolidated)
            "CREATE INDEX IF NOT EXISTS idx_held_sale_held_at ON held_sale (held_at)",
            "CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_date_status ON sales_invoice (tenant_id, invoice_date DESC, status)",
            "CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_date ON sales_return (tenant_id, return_date DESC)",
            "CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_date ON purchase_invoice (tenant_id, invoice_date DESC)",
            "CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_date ON purchase_return (tenant_id, return_date DESC)",
            "CREATE INDEX IF NOT EXISTS idx_item_tenant_active ON item (tenant_id, is_active, current_stock, reorder_level)",
            "CREATE INDEX IF NOT EXISTS idx_medicine_master_brand_btree ON medicine_master (brand_name)",
            "CREATE INDEX IF NOT EXISTS idx_medicine_master_generic_btree ON medicine_master (generic_name)",
            "CREATE INDEX IF NOT EXISTS idx_customer_tenant_name ON customer (tenant_id, name)",
            "CREATE INDEX IF NOT EXISTS idx_sales_return_sales_id ON sales_return (sales_id)",
            "CREATE INDEX IF NOT EXISTS idx_sales_invoice_customer_id ON sales_invoice (customer_id)",
            "CREATE INDEX IF NOT EXISTS idx_sales_return_date_id ON sales_return (return_date DESC, id DESC)",
            "CREATE INDEX IF NOT EXISTS idx_sales_item_sales_id_tenant ON sales_item (sales_id, tenant_id)",
            "CREATE INDEX IF NOT EXISTS idx_purchase_item_purchase_id_tenant ON purchase_item (purchase_id, tenant_id)",
            "CREATE INDEX IF NOT EXISTS idx_item_batch_item_qty_expiry ON item_batch (item_id, tenant_id, quantity, expiry_date)",
            "CREATE INDEX IF NOT EXISTS idx_gst_upload_log_period_tenant ON gst_upload_log (tenant_id, period)",
            "CREATE INDEX IF NOT EXISTS idx_item_name_lower ON item (tenant_id, lower(name))",
            "CREATE INDEX IF NOT EXISTS idx_medicine_master_lower_brand ON medicine_master (lower(brand_name))",

            // v5: Partial/composite indexes for optimized real-time dashboard queries
            // Covers fetchRealTimeStats() salesSql — sargable with 'status IS DISTINCT FROM Cancelled'
            "CREATE INDEX IF NOT EXISTS idx_sales_invoice_tenant_month_active " +
                "ON sales_invoice (tenant_id, invoice_date, net_amount) " +
                "WHERE status IS DISTINCT FROM 'Cancelled'",
            // Covers fetchRealTimeStats() purchaseSql
            "CREATE INDEX IF NOT EXISTS idx_purchase_invoice_tenant_month " +
                "ON purchase_invoice (tenant_id, invoice_date, net_amount)",
            // Covers analytics calculateLiveAnalytics() — heavy join on sales_item
            "CREATE INDEX IF NOT EXISTS idx_sales_item_tenant_item_id " +
                "ON sales_item (tenant_id, item_id, sales_id)"
        };

        try (Connection conn = getStandaloneConnection();
             Statement stmt = conn.createStatement()) {
            int created = 0;
            for (String sql : indexStatements) {
                try {
                    stmt.execute(sql);
                    created++;
                } catch (SQLException e) {
                    // Table or extension may not exist yet or user lacks permissions
                    logger.debug("Index/Extension skipped: {}", e.getMessage());
                }
            }
            logger.info("Database performance indexes (v5): {}/{} created.", created, indexStatements.length);
            markMigrationApplied("performance_indexes_v5");
        } catch (SQLException e) {
            logger.error("Error initializing database indexes", e);
            indexesInitialized.set(false);
        }
    }

    public static String getLastBackupTime() {
        // OPTIMIZATION: Use LIMIT 1 with ORDER BY instead of MAX() for better index usage
        String sql = "SELECT created_at as last_backup FROM backup_history WHERE status = 'SUCCESS' ORDER BY created_at DESC LIMIT 1";
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement();
             ResultSet rs = stmt.executeQuery(sql)) {
            if (rs.next()) {
                LocalDateTime lastBackup = JdbcUtil.safeGetLocalDateTime(rs, "last_backup");
                return lastBackup != null ? lastBackup.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : null;
            }
        } catch (SQLException e) {
            // Table might not exist yet, return null
        }
        return null;
    }

    /**
     * Get active connection count from pool
     */
    public static int getActiveConnections() {
        HikariDataSource currentDataSource = dataSource;
        if (currentDataSource != null && !currentDataSource.isClosed()) {
            return currentDataSource.getHikariPoolMXBean().getActiveConnections();
        }
        return 0;
    }

    static void setDataSourceFactoryForTest(DataSourceFactory factory) {
        poolLock.lock();
        try {
            closePool();
            dataSourceFactory = factory != null ? factory : DEFAULT_DATA_SOURCE_FACTORY;
        } finally {
            poolLock.unlock();
        }
    }

    static void setRetrySleeperForTest(RetrySleeper sleeper) {
        retrySleeper = sleeper != null ? sleeper : DEFAULT_RETRY_SLEEPER;
    }

    static void resetTestHooks() {
        setDataSourceFactoryForTest(DEFAULT_DATA_SOURCE_FACTORY);
        setRetrySleeperForTest(DEFAULT_RETRY_SLEEPER);
    }

    private static HikariDataSource createDataSource(HikariConfig config) throws SQLException {
        HikariDataSource newDataSource = null;
        try {
            newDataSource = dataSourceFactory.create(config);
            return newDataSource;
        } catch (RuntimeException e) {
            if (newDataSource != null && !newDataSource.isClosed()) {
                newDataSource.close();
            }
            logger.warn("Database pool initialization failed: {}", e.getMessage());
            throw new SQLException("Failed to initialize database connection pool", e);
        }
    }

    private static boolean isPostgresUrl(String jdbcUrl) {
        return jdbcUrl != null && jdbcUrl.startsWith("jdbc:postgresql:");
    }

    /**
     * Get the HikariDataSource for monitoring and health checks.
     * Triggers pool initialization if it hasn't been created yet.
     */
    public static HikariDataSource getDataSource() {
        try {
            return getOrCreateDataSource();
        } catch (SQLException e) {
            logger.error("Failed to initialize DataSource in getDataSource()", e);
            return null;
        }
    }

    public static void ensureMigrationTable() {
        if (schemaMigrationTableEnsured.get()) return;
        try (Connection conn = getConnection()) {
            ensureMigrationTable(conn);
        } catch (SQLException e) {
            logger.error("Error getting connection for migration table check", e);
        }
    }

    public static void ensureMigrationTable(Connection conn) {
        if (schemaMigrationTableEnsured.get()) return;
        
        String sql = "CREATE TABLE IF NOT EXISTS schema_version (" +
                     "version_id VARCHAR(100) PRIMARY KEY, " +
                     "applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)";
        try (Statement stmt = conn.createStatement()) {
            stmt.execute(sql);
            schemaMigrationTableEnsured.set(true);
        } catch (SQLException e) {
            logger.error("Error creating schema_version table", e);
        }
    }

    public static boolean isMigrationApplied(String versionId) {
        try (Connection conn = getConnection()) {
            return isMigrationApplied(conn, versionId);
        } catch (SQLException e) {
            logger.error("Error getting connection for migration check", e);
            return false;
        }
    }

    public static boolean isMigrationApplied(Connection conn, String versionId) {
        if (appliedMigrations.contains(versionId)) return true;
        
        ensureMigrationTable(conn);
        String sql = "SELECT 1 FROM schema_version WHERE version_id = ?";
        try (java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, versionId);
            try (ResultSet rs = ps.executeQuery()) {
                boolean applied = rs.next();
                if (applied) appliedMigrations.add(versionId);
                return applied;
            }
        } catch (SQLException e) {
            logger.error("Error checking migration status for {}", versionId, e);
            return false;
        }
    }

    public static void markMigrationApplied(String versionId) {
        try (Connection conn = getConnection()) {
            markMigrationApplied(conn, versionId);
        } catch (SQLException e) {
            logger.error("Error getting connection to mark migration", e);
        }
    }

    public static void markMigrationApplied(Connection conn, String versionId) {
        ensureMigrationTable(conn);
        String sql = "INSERT INTO schema_version (version_id) VALUES (?) ON CONFLICT (version_id) DO NOTHING";
        try (java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, versionId);
            ps.executeUpdate();
            appliedMigrations.add(versionId);
        } catch (SQLException e) {
            logger.error("Error marking migration as applied: {}", versionId, e);
        }
    }
}
