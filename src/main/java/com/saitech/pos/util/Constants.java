package com.saitech.pos.util;

import java.io.IOException;
import java.io.InputStream;
import java.util.Properties;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class Constants {
    private static final Logger logger = LoggerFactory.getLogger(Constants.class);
    private static final Properties props = new Properties();

    static {
        // Release builds carry the complete client configuration inside the JAR.
        // Do not read a second, user-writable config file from the client machine.
        try (InputStream is = Constants.class.getResourceAsStream("/config.properties")) {
            if (is != null) {
                props.load(is);
                logger.info("Loaded internal configuration from resources");
            } else {
                logger.warn("config.properties not found in resources; only hardcoded defaults will be used");
            }
        } catch (IOException e) {
            logger.error("Error loading internal config.properties", e);
        }
    }

    private static String getProperty(String key, String defaultValue) {
        String systemValue = System.getProperty(key);
        if (systemValue != null && !systemValue.isBlank()) {
            return systemValue;
        }

        String envValue = System.getenv(key.toUpperCase().replace('.', '_'));
        if (envValue != null && !envValue.isBlank()) {
            return envValue;
        }

        return props.getProperty(key, defaultValue);
    }

    private static int getIntProperty(String key, int defaultValue) {
        String raw = getProperty(key, String.valueOf(defaultValue));
        try {
            return Integer.parseInt(raw);
        } catch (NumberFormatException e) {
            logger.warn("Invalid integer config for '{}': '{}'. Using default: {}", key, raw, defaultValue);
            return defaultValue;
        }
    }

    private static int getRequiredPositiveIntProperty(String key) {
        String raw = getProperty(key, "");
        if (raw == null || raw.isBlank()) {
            throw new IllegalStateException("Required configuration missing: " + key);
        }
        try {
            int value = Integer.parseInt(raw.trim());
            if (value <= 0) {
                throw new IllegalStateException("Configuration " + key + " must be a positive tenant id");
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalStateException("Configuration " + key + " must be a positive tenant id, got: " + raw, e);
        }
    }

    private static long getLongProperty(String key, long defaultValue) {
        String raw = getProperty(key, String.valueOf(defaultValue));
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException e) {
            logger.warn("Invalid long config for '{}': '{}'. Using default: {}", key, raw, defaultValue);
            return defaultValue;
        }
    }

    private static boolean getBooleanProperty(String key, boolean defaultValue) {
        String raw = getProperty(key, String.valueOf(defaultValue));
        return Boolean.parseBoolean(raw);
    }

    private static String inferDriver(String jdbcUrl) {
        if (jdbcUrl != null) {
            if (jdbcUrl.startsWith("jdbc:h2:")) {
                return "org.h2.Driver";
            }
            if (jdbcUrl.startsWith("jdbc:sqlite:")) {
                return "org.sqlite.JDBC";
            }
        }
        return "org.postgresql.Driver";
    }

    // Database Settings (from config.properties)
    public static final String DB_URL = getProperty("db.url", "jdbc:postgresql://localhost:5432/pos_db");
    public static final String DB_TRAINING_URL = getProperty("db.training.url", deriveTrainingUrl(DB_URL));
    public static final String DB_USER = getProperty("db.user", "postgres");
    public static final String DB_PASSWORD = getProperty("db.password", "postgres");
    public static final String DB_DRIVER = getProperty("db.driver", inferDriver(DB_URL));

    private static String deriveTrainingUrl(String jdbcUrl) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            return "jdbc:postgresql://localhost:5432/pos_db_training";
        }
        int queryStart = jdbcUrl.indexOf('?');
        String base = queryStart >= 0 ? jdbcUrl.substring(0, queryStart) : jdbcUrl;
        String query = queryStart >= 0 ? jdbcUrl.substring(queryStart) : "";
        int slash = base.lastIndexOf('/');
        if (slash < 0) return jdbcUrl;
        return base.substring(0, slash + 1) + "pos_db_training" + query;
    }
    public static final String MOBILE_APP_DOWNLOAD_URL = getProperty(
            "mobile.app.download.url",
            "https://github.com/credaerp-admin/credaerp-mobile-releases/releases/latest/download/credaerp-mobile.apk");
    // Separate stable URL for the retail assistant app. This must never reuse
    // the companion POS Scanner URL above.
    public static final String ASSISTANT_APP_DOWNLOAD_URL = getProperty(
            "assistant.app.download.url",
            "https://credaerp-ed384.web.app/assistant/");
    public static final boolean SCANNER_TLS_ENABLED =
            getBooleanProperty("scanner.websocket.tls.enabled", false);
    public static final String SCANNER_TLS_KEYSTORE =
            getProperty("scanner.websocket.tls.keystore", "");
    public static final String SCANNER_TLS_KEYSTORE_PASSWORD =
            getProperty("scanner.websocket.tls.keystore.password", "");
    public static final String SCANNER_TLS_KEYSTORE_TYPE =
            getProperty("scanner.websocket.tls.keystore.type", "PKCS12");
    /** Firebase project settings are public client configuration, not Admin credentials. */
    public static final String RETAIL_ASSISTANT_FIREBASE_PROJECT_ID = getProperty(
            "retail.assistant.firebase.project.id", "credaerp-ed384");
    public static final String RETAIL_ASSISTANT_FUNCTIONS_BASE_URL = getProperty(
            "retail.assistant.functions.base.url", "");
    public static final String RETAIL_ASSISTANT_FIREBASE_WEB_API_KEY = getProperty(
            "retail.assistant.firebase.web.api.key", "");
    // Desktop POS baseline: keep enough connections for foreground billing,
    // reports, and bounded background work without creating a connection storm.
    // Override through db.pool.maxSize when deploying a measured multi-client
    // installation; a larger pool is not automatically faster.
    public static final int DB_POOL_MAX_SIZE = getIntProperty("db.pool.maxSize", 20);
    public static final int DB_POOL_MIN_IDLE = getIntProperty("db.pool.minIdle", 5);
    public static final long DB_POOL_CONNECTION_TIMEOUT = getLongProperty("db.pool.connectionTimeout", 10000L);
    public static final long DB_POOL_IDLE_TIMEOUT = getLongProperty("db.pool.idleTimeout", 600000L);
    public static final long DB_POOL_MAX_LIFETIME = getLongProperty("db.pool.maxLifetime", 1800000L);
    public static final long DB_POOL_VALIDATION_TIMEOUT = getLongProperty("db.pool.validationTimeout", 3000L);
    public static final long DB_POOL_KEEPALIVE_TIME = getLongProperty("db.pool.keepaliveTime", 300000L);
    // Increased to 60s to accommodate long-running startup tasks (ANALYZE, seed, sync)
    public static final long DB_POOL_LEAK_DETECTION_THRESHOLD = getLongProperty("db.pool.leakDetectionThreshold", 60000L);
    public static final int DB_STATEMENT_TIMEOUT_MS =
            getIntProperty("db.statementTimeoutMs", 30000);
    public static final int DB_LOCK_TIMEOUT_MS =
            getIntProperty("db.lockTimeoutMs", 5000);
    public static final int DB_IDLE_TRANSACTION_TIMEOUT_MS =
            getIntProperty("db.idleTransactionTimeoutMs", 60000);
    public static final boolean FLYWAY_BASELINE_ON_MIGRATE =
            getBooleanProperty("db.flyway.baselineOnMigrate", false);
    public static final boolean FLYWAY_OUT_OF_ORDER =
            getBooleanProperty("db.flyway.outOfOrder", false);
    public static final boolean FLYWAY_VALIDATE_ON_MIGRATE =
            getBooleanProperty("db.flyway.validateOnMigrate", true);
    public static final int APP_TENANT_ID =
            getRequiredPositiveIntProperty("app.tenant.id");
    public static final boolean STRICT_ACCOUNTING_MODE =
            getBooleanProperty("app.accounting.strictMode", true);


    // Application Info
    public static final String APP_NAME = getProperty("app.name", "CredaERP");
    public static final String APP_VERSION = getProperty("app.version", "1.0.0");
    public static final int SCANNER_PROTOCOL_VERSION = 2;

    // Session Settings
    public static final int SESSION_TIMEOUT_MINUTES = getIntProperty("app.session.timeout.minutes", 30);
    public static final int MAX_LOGIN_ATTEMPTS = getIntProperty("app.login.max.attempts", 5);
    public static final int LOGIN_LOCKOUT_MINUTES = getIntProperty("app.login.lockout.minutes", 15);

    // Regulatory Thresholds
    public static final int LOW_STOCK_THRESHOLD = getIntProperty("app.low.stock.threshold", 10);
    public static final int EXPIRY_WARNING_DAYS = getIntProperty("app.expiry.warning.days", 30);
    public static final int EXPIRY_CRITICAL_DAYS = getIntProperty("app.expiry.critical.days", 7);

    // Payment Modes
    public static final String[] PAYMENT_MODES = getProperty(
            "app.payment.modes", "Cash,Card,UPI,Credit").split(",");

    // Invoice Prefixes
    public static final String INVOICE_PREFIX = getProperty("app.invoice.prefix", "SALE-");
    public static final String PURCHASE_PREFIX = getProperty("app.purchase.prefix", "PUR-");
    public static final String RETURN_PREFIX = getProperty("app.return.prefix", "RET-");

    // Remote medicine catalog sync (monthly: every 30 days = 720 hours)
    public static final boolean MEDICINE_UPDATE_AUTO_ENABLED =
            getBooleanProperty("app.medicine.update.auto.enabled", true);
    public static final String MEDICINE_UPDATE_URL =
            getProperty("app.medicine.update.url", "https://raw.githubusercontent.com/credaerp-admin/medicines-catalog/main/medicines_latest.csv");
    public static final int MEDICINE_UPDATE_CHECK_INTERVAL_HOURS =
            getIntProperty("app.medicine.update.check.interval.hours", 720); // 30 days
    public static final int MEDICINE_UPDATE_CONNECT_TIMEOUT_MS =
            getIntProperty("app.medicine.update.connect.timeout.ms", 8000);
    public static final int MEDICINE_UPDATE_READ_TIMEOUT_MS =
            getIntProperty("app.medicine.update.read.timeout.ms", 20000);
            
    // Gemini Vision OCR Model Config
    public static final String GEMINI_VISION_MODEL = 
            getProperty("app.gemini.vision.model", "gemini-3.6-flash");

    // Months (static)
    public static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    /**
     * Get the root directory for all CredaERP application data.
     */
    public static String getAppHome() {
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name").toLowerCase();
        if (os.contains("win")) {
            return home + "\\CredaERP";
        } else {
            return home + "/CredaERP";
        }
    }
}
