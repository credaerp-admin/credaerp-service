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
        boolean ignoreExternalConfig = Boolean.parseBoolean(System.getProperty("pos.config.ignoreExternal", "false"));

        // Always load internal defaults first.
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

        // Then overlay external values (if present) to keep backward compatibility.
        // Check Tillio path first, then fallback to legacy ArogyaPOS path
        java.io.File externalConfig = new java.io.File(System.getProperty("user.home") + "/Tillio/config.properties");
        if (!externalConfig.exists()) {
            externalConfig = new java.io.File(System.getProperty("user.home") + "/ArogyaPOS/config.properties");
        }
        if (ignoreExternalConfig) {
            logger.info("Ignoring external config.properties because pos.config.ignoreExternal=true");
        } else if (externalConfig.exists()) {
            try (java.io.FileInputStream fis = new java.io.FileInputStream(externalConfig)) {
                props.load(fis);
                logger.info("Loaded configuration from external file: {}", externalConfig.getAbsolutePath());
            } catch (IOException e) {
                logger.error("Error loading external config.properties", e);
            }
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
    public static final String DB_USER = getProperty("db.user", "postgres");
    public static final String DB_PASSWORD = getProperty("db.password", "");
    public static final String DB_DRIVER = getProperty("db.driver", inferDriver(DB_URL));
    public static final int DB_POOL_MAX_SIZE = getIntProperty("db.pool.maxSize", 10);
    public static final int DB_POOL_MIN_IDLE = getIntProperty("db.pool.minIdle", 2);
    public static final long DB_POOL_CONNECTION_TIMEOUT = getLongProperty("db.pool.connectionTimeout", 30000L);
    public static final long DB_POOL_IDLE_TIMEOUT = getLongProperty("db.pool.idleTimeout", 600000L);
    public static final long DB_POOL_MAX_LIFETIME = getLongProperty("db.pool.maxLifetime", 1800000L);
    public static final long DB_POOL_VALIDATION_TIMEOUT = getLongProperty("db.pool.validationTimeout", 5000L);
    public static final long DB_POOL_KEEPALIVE_TIME = getLongProperty("db.pool.keepaliveTime", 300000L);
    // H3 Fix: Default 60s leak detection — log stack trace if a connection is held > 60s.
    // Previously defaulted to 0 (disabled), making all connection leaks invisible.
    public static final long DB_POOL_LEAK_DETECTION_THRESHOLD = getLongProperty("db.pool.leakDetectionThreshold", 60000L);


    // Application Info
    public static final String APP_NAME = getProperty("app.name", "Tillio");
    public static final String APP_VERSION = getProperty("app.version", "1.0.0");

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

    // Remote medicine catalog sync
    public static final boolean MEDICINE_UPDATE_AUTO_ENABLED =
            getBooleanProperty("app.medicine.update.auto.enabled", true);
    public static final String MEDICINE_UPDATE_URL =
            getProperty("app.medicine.update.url", "https://raw.githubusercontent.com/saitech-systems/medicines-catalog/main/medicines_latest.csv");
    public static final int MEDICINE_UPDATE_CHECK_INTERVAL_HOURS =
            getIntProperty("app.medicine.update.check.interval.hours", 168);
    public static final int MEDICINE_UPDATE_CONNECT_TIMEOUT_MS =
            getIntProperty("app.medicine.update.connect.timeout.ms", 8000);
    public static final int MEDICINE_UPDATE_READ_TIMEOUT_MS =
            getIntProperty("app.medicine.update.read.timeout.ms", 20000);

    // Months (static)
    public static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };

    /**
     * Get the root directory for all Tillio application data.
     */
    public static String getAppHome() {
        String home = System.getProperty("user.home");
        String os = System.getProperty("os.name").toLowerCase();
        if (os.contains("win")) {
            return home + "\\Tillio";
        } else {
            return home + "/Tillio";
        }
    }
}
