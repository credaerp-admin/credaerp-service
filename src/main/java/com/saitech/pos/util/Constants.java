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
        // First try to load from external file in user home directory
        java.io.File externalConfig = new java.io.File(System.getProperty("user.home") + "/ArogyaPOS/config.properties");
        if (externalConfig.exists()) {
            try (java.io.FileInputStream fis = new java.io.FileInputStream(externalConfig)) {
                props.load(fis);
                logger.info("Loaded configuration from external file: {}", externalConfig.getAbsolutePath());
            } catch (IOException e) {
                logger.error("Error loading external config.properties", e);
            }
        } else {
            // Fallback to internal config in resources
            try (InputStream is = Constants.class.getResourceAsStream("/config.properties")) {
                if (is != null) {
                    props.load(is);
                    logger.info("Loaded internal configuration from resources");
                } else {
                    logger.warn("config.properties not found in resources either, using default settings");
                }
            } catch (IOException e) {
                logger.error("Error loading internal config.properties", e);
            }
        }
    }

    // Database Settings (from config.properties)
    public static final String DB_URL = props.getProperty("db.url", "jdbc:postgresql://localhost:5432/pos_db");
    public static final String DB_USER = props.getProperty("db.user", "postgres");
    public static final String DB_PASSWORD = props.getProperty("db.password", "postgres");
    public static final int DB_POOL_MAX_SIZE = Integer.parseInt(props.getProperty("db.pool.maxSize", "10"));
    public static final int DB_POOL_MIN_IDLE = Integer.parseInt(props.getProperty("db.pool.minIdle", "2"));

    // Application Info
    public static final String APP_NAME = props.getProperty("app.name", "ArogyaPOS");
    public static final String APP_VERSION = props.getProperty("app.version", "2.1.0-PRO");

    // Session Settings
    public static final int SESSION_TIMEOUT_MINUTES = Integer.parseInt(
            props.getProperty("app.session.timeout.minutes", "30"));
    public static final int MAX_LOGIN_ATTEMPTS = Integer.parseInt(
            props.getProperty("app.login.max.attempts", "5"));
    public static final int LOGIN_LOCKOUT_MINUTES = Integer.parseInt(
            props.getProperty("app.login.lockout.minutes", "15"));

    // Regulatory Thresholds
    public static final int LOW_STOCK_THRESHOLD = Integer.parseInt(
            props.getProperty("app.low.stock.threshold", "10"));
    public static final int EXPIRY_WARNING_DAYS = Integer.parseInt(
            props.getProperty("app.expiry.warning.days", "30"));
    public static final int EXPIRY_CRITICAL_DAYS = Integer.parseInt(
            props.getProperty("app.expiry.critical.days", "7"));

    // Payment Modes
    public static final String[] PAYMENT_MODES = props.getProperty(
            "app.payment.modes", "Cash,Card,UPI,Credit").split(",");

    // Invoice Prefixes
    public static final String INVOICE_PREFIX = props.getProperty("app.invoice.prefix", "SALE-");
    public static final String PURCHASE_PREFIX = props.getProperty("app.purchase.prefix", "PUR-");
    public static final String RETURN_PREFIX = props.getProperty("app.return.prefix", "RET-");

    // Months (static)
    public static final String[] MONTHS = {
            "Jan", "Feb", "Mar", "Apr", "May", "Jun",
            "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"
    };
}