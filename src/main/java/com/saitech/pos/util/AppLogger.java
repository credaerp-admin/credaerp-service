package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Global Error Logger for persistent disaster recovery and offline diagnostics.
 * Writes critical errors to a dedicated file in the application data directory.
 */
public class AppLogger {
    private static final Logger logger = LoggerFactory.getLogger(AppLogger.class);
    private static final String LOG_DIR = System.getProperty("user.home") + File.separator + "ArogyaPOS" + File.separator + "logs";
    private static final String ERROR_LOG_FILE = "critical_errors.log";

    static {
        File dir = new File(LOG_DIR);
        if (!dir.exists()) {
            dir.mkdirs();
        }
    }

    public static void logCritical(String module, String message, Throwable t) {
        String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss"));
        String entry = String.format("[%s] [%s] %s%n", timestamp, module, message);
        
        if (t != null) {
            entry += "Stack Trace: " + t.toString() + "\n";
            for (StackTraceElement element : t.getStackTrace()) {
                entry += "\tat " + element.toString() + "\n";
            }
        }
        entry += "--------------------------------------------------\n";

        // 1. Standard SLF4J log
        logger.error("[CRITICAL] [{}] {}", module, message, t);

        // 2. Persistent file log for disaster diagnostics
        try (BufferedWriter writer = new BufferedWriter(new FileWriter(new File(LOG_DIR, ERROR_LOG_FILE), true))) {
            writer.write(entry);
        } catch (IOException e) {
            logger.error("Failed to write to persistent error log", e);
        }
    }

    public static void setupUncaughtExceptionHandler() {
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            logCritical("UncaughtException", "Uncaught exception in thread: " + t.getName(), e);
        });
    }
}
