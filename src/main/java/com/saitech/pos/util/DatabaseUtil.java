package com.saitech.pos.util;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Properties;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DatabaseUtil {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseUtil.class);
    private static volatile HikariDataSource dataSource;
    private static volatile String activeDatabaseUrl = Constants.DB_URL;
    private static final DataSourceFactory DEFAULT_DATA_SOURCE_FACTORY = HikariDataSource::new;
    private static final RetrySleeper DEFAULT_RETRY_SLEEPER = Thread::sleep;
    private static volatile DataSourceFactory dataSourceFactory = DEFAULT_DATA_SOURCE_FACTORY;
    private static volatile RetrySleeper retrySleeper = DEFAULT_RETRY_SLEEPER;

    private static final int MAX_RETRY_ATTEMPTS = 3;
    private static final long RETRY_BASE_DELAY_MS = 500;
    private static final ReentrantLock poolLock = new ReentrantLock();
    private static final AtomicBoolean schemaMigrationTableEnsured = new AtomicBoolean(false);
    /** Prevent LISTEN, scheduled fallback, and post-write hooks from refreshing the same MV concurrently. */
    private static final AtomicBoolean dashboardRefreshInProgress = new AtomicBoolean(false);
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
                    config.setJdbcUrl(activeDatabaseUrl);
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

                    if (isPostgresUrl(activeDatabaseUrl)) {
                        config.addDataSourceProperty("ApplicationName", Constants.APP_NAME);
                        config.addDataSourceProperty("reWriteBatchedInserts", "true");
                        config.addDataSourceProperty("tcpKeepAlive", "true");
                        // Apply server-side bounds before the first session
                        // statement. Setting these only from
                        // applyTenantSessionSettings is too late if that
                        // statement itself is blocked by a distressed DB.
                        config.addDataSourceProperty("options", postgresSessionOptions());
                        config.addDataSourceProperty("connectTimeout",
                                Integer.toString(Math.max(1, (int) Math.ceil(Constants.DB_POOL_CONNECTION_TIMEOUT / 1000.0))));
                        config.addDataSourceProperty("socketTimeout",
                                Integer.toString(Math.max(1, (int) Math.ceil((Constants.DB_STATEMENT_TIMEOUT_MS + 5000) / 1000.0))));
                        config.addDataSourceProperty("cancelSignalTimeout", "5");
                    }

                    logger.info("Initializing HikariCP connection pool for database: {} (driver: {})",
                            activeDatabaseUrl, Constants.DB_DRIVER);
                    try {
                        dataSource = createDataSource(config);
                    } catch (SQLException ex) {
                        if (isPostgresUrl(activeDatabaseUrl) && isDatabaseDoesNotExist(ex)) {
                            logger.info("Target database missing; attempting auto-creation for {}", activeDatabaseUrl);
                            ensureDatabaseExists(activeDatabaseUrl);
                            dataSource = createDataSource(config);
                        } else {
                            throw ex;
                        }
                    }

                    // Schema and index creation is governed exclusively by Flyway.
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
            Connection wrapped = null;
            boolean connectionAcquired = false;
            try {
                Connection rawConnection = getOrCreateDataSource().getConnection();
                wrapped = MonitoringJdbc.wrapConnection(rawConnection);
                connectionAcquired = true;
                applyTenantSessionSettings(wrapped);
                logger.debug("Database connection acquired: {}", wrapped);
                return wrapped;
            } catch (SQLException e) {
                // Session setup happens after pool acquisition. If it fails,
                // the connection is still borrowed and must be returned before
                // retrying; otherwise repeated set_config timeouts exhaust
                // Hikari and make every subsequent dashboard call wait.
                if (wrapped != null) {
                    try {
                        wrapped.close();
                    } catch (SQLException closeException) {
                        e.addSuppressed(closeException);
                    }
                }
                // Retrying a failed session-setup statement only repeats the
                // same database-side problem and increases contention. Pool
                // acquisition failures remain retryable below.
                if (connectionAcquired) {
                    throw e;
                }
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

    private static void applyTenantSessionSettings(Connection conn) throws SQLException {
        if (!isPostgresUrl(activeDatabaseUrl)) {
            return;
        }
        Integer tenantId = TenantContext.getOptionalTenantId();
        Integer userId = null;
        if (SessionManager.getCurrentUser() != null && SessionManager.getCurrentUser().getId() > 0) {
            userId = SessionManager.getCurrentUser().getId();
        } else if (SessionManager.getLiveUser() != null && SessionManager.getLiveUser().getId() > 0) {
            userId = SessionManager.getLiveUser().getId();
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT set_config('app.tenant_id', ?, false), " +
                "       set_config('app.user_id', ?, false), " +
                "       set_config('statement_timeout', ?, false), " +
                "       set_config('lock_timeout', ?, false), " +
                "       set_config('idle_in_transaction_session_timeout', ?, false)")) {
            ps.setString(1, tenantId != null && tenantId > 0 ? Integer.toString(tenantId) : "");
            ps.setString(2, userId == null ? "" : Integer.toString(userId));
            ps.setString(3, Constants.DB_STATEMENT_TIMEOUT_MS + "ms");
            ps.setString(4, Constants.DB_LOCK_TIMEOUT_MS + "ms");
            ps.setString(5, Constants.DB_IDLE_TRANSACTION_TIMEOUT_MS + "ms");
            // This statement runs before the session-level timeout is set, so
            // apply an independent client-side bound as well.
            ps.setQueryTimeout(Math.max(1, Constants.DB_LOCK_TIMEOUT_MS / 1000));
            ps.execute();
        }
    }

    /**
     * Get a standalone connection NOT from the pool.
     * Useful for long-running tasks like LISTEN/NOTIFY.
     */
    public static Connection getStandaloneConnection() throws SQLException {
        Connection conn = null;
        try {
            Class.forName(Constants.DB_DRIVER);
            Properties properties = new Properties();
            properties.setProperty("user", Constants.DB_USER);
            properties.setProperty("password", Constants.DB_PASSWORD);
            if (isPostgresUrl(activeDatabaseUrl)) {
                properties.setProperty("options", postgresSessionOptions());
                properties.setProperty("connectTimeout",
                        Integer.toString(Math.max(1, (int) Math.ceil(Constants.DB_POOL_CONNECTION_TIMEOUT / 1000.0))));
                properties.setProperty("socketTimeout",
                        Integer.toString(Math.max(1, (int) Math.ceil((Constants.DB_STATEMENT_TIMEOUT_MS + 5000) / 1000.0))));
                properties.setProperty("cancelSignalTimeout", "5");
            }
            conn = java.sql.DriverManager.getConnection(activeDatabaseUrl, properties);
            applyTenantSessionSettings(conn);
            return conn;
        } catch (ClassNotFoundException e) {
            throw new SQLException("Database driver not found", e);
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.close();
                } catch (SQLException closeException) {
                    e.addSuppressed(closeException);
                }
            }
            throw e;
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

    public static String getActiveDatabaseUrl() {
        return activeDatabaseUrl;
    }

    /** Switches all pooled application connections to another configured database. */
    public static synchronized void switchDatabase(String jdbcUrl) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalArgumentException("Database URL is required");
        }
        if (jdbcUrl.equals(activeDatabaseUrl)) return;
        closePool();
        activeDatabaseUrl = jdbcUrl;
        logger.info("Active application database switched to {}", jdbcUrl);
    }

    public static Connection openDirectConnection(String jdbcUrl) throws SQLException {
        try {
            Class.forName(Constants.DB_DRIVER);
            return java.sql.DriverManager.getConnection(jdbcUrl, Constants.DB_USER, Constants.DB_PASSWORD);
        } catch (ClassNotFoundException e) {
            throw new SQLException("Database driver not found", e);
        }
    }

    private static boolean isDatabaseDoesNotExist(Throwable error) {
        Throwable cursor = error;
        while (cursor != null) {
            if (cursor instanceof SQLException sqlEx && "3D000".equals(sqlEx.getSQLState())) {
                return true;
            }
            cursor = cursor.getCause();
        }
        return false;
    }

    /** Creates a PostgreSQL database when it is missing, using the configured DB user. */
    public static void ensureDatabaseExists(String jdbcUrl) throws SQLException {
        if (!isPostgresUrl(jdbcUrl)) return;
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("^(jdbc:postgresql://[^/]+/)([^?]+)(\\?.*)?$")
                .matcher(jdbcUrl);
        if (!matcher.matches()) throw new SQLException("Unsupported PostgreSQL JDBC URL: " + jdbcUrl);
        String databaseName = matcher.group(2);
        if (!databaseName.matches("[A-Za-z_][A-Za-z0-9_]*")) {
            throw new SQLException("Unsafe database name: " + databaseName);
        }
        String maintenanceUrl = matcher.group(1) + "postgres" + (matcher.group(3) == null ? "" : matcher.group(3));
        try (Connection conn = openDirectConnection(maintenanceUrl);
             PreparedStatement exists = conn.prepareStatement("SELECT 1 FROM pg_database WHERE datname = ?")) {
            exists.setString(1, databaseName);
            try (ResultSet rs = exists.executeQuery()) {
                if (rs.next()) return;
            }
            try (Statement statement = conn.createStatement()) {
                statement.execute("CREATE DATABASE \"" + databaseName + "\"");
            }
            logger.info("Created training database {}", databaseName);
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
        if (!isPostgresUrl(activeDatabaseUrl)) {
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
        if (!dashboardRefreshInProgress.compareAndSet(false, true)) {
            logger.debug("Dashboard materialized-view refresh already running; skipping duplicate request.");
            return;
        }

        try {
            refreshDashboardMaterializedViewOnce(concurrently);
        } finally {
            dashboardRefreshInProgress.set(false);
        }
    }

    private static void refreshDashboardMaterializedViewOnce(boolean concurrently) {
        String sql = concurrently 
            ? "REFRESH MATERIALIZED VIEW CONCURRENTLY mvw_dashboard_stats"
            : "REFRESH MATERIALIZED VIEW mvw_dashboard_stats";
        
        try (Connection conn = getConnection();
             Statement stmt = conn.createStatement()) {
            if (isPostgresUrl(activeDatabaseUrl)) {
                try (PreparedStatement ps = conn.prepareStatement("SELECT set_config('app.rls_maintenance', 'true', true)")) {
                    ps.setQueryTimeout(Math.max(1, Constants.DB_STATEMENT_TIMEOUT_MS / 1000));
                    ps.execute();
                }
            }
            stmt.setQueryTimeout(Math.max(1, Constants.DB_STATEMENT_TIMEOUT_MS / 1000));
            stmt.execute(sql);
            // Keep the previous snapshot available while the next dashboard
            // read refreshes it asynchronously; clearing it causes a
            // synchronous cold-load immediately after every MV refresh.
            DashboardCache.markAllStale();
            logger.info("Dashboard materialized view refreshed (concurrently={}).", concurrently);
        } catch (SQLException e) {
            // PostgreSQL Error 55000: 'mvw_dashboard_stats' has not yet been populated
            // If concurrent refresh fails because it's not populated, retry non-concurrently.
            if (concurrently && "55000".equals(e.getSQLState())) {
                logger.warn("Concurrent refresh failed (not populated). Retrying non-concurrently...");
                refreshDashboardMaterializedViewOnce(false);
            } else {
                logger.error("Failed to refresh dashboard materialized view: {}", e.getMessage());
            }
        }
    }

    public static void initializeIndexes() {
        logger.info("Runtime index initialization skipped; Flyway owns all schema/index DDL.");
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

    public static boolean isPostgresUrl(String jdbcUrl) {
        return jdbcUrl != null && jdbcUrl.startsWith("jdbc:postgresql:");
    }

    private static String postgresSessionOptions() {
        return "-c statement_timeout=" + Constants.DB_STATEMENT_TIMEOUT_MS
                + " -c lock_timeout=" + Constants.DB_LOCK_TIMEOUT_MS
                + " -c idle_in_transaction_session_timeout=" + Constants.DB_IDLE_TRANSACTION_TIMEOUT_MS;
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
        schemaMigrationTableEnsured.set(true);
    }

    public static void ensureMigrationTable(Connection conn) {
        schemaMigrationTableEnsured.set(true);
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
        
        String sql = "SELECT 1 FROM flyway_schema_history WHERE script LIKE ?";
        try (java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + versionId + "%");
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
        logger.info("Ignoring legacy migration marker {}; Flyway schema history is authoritative.", versionId);
    }
}
