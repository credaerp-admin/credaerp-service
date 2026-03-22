package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.sql.Connection;
import java.sql.Statement;
import java.util.stream.Collectors;
import com.saitech.pos.dao.MedicineMasterDAO;
import com.saitech.pos.dao.HsnMasterDAO;

public class DatabaseInitializer {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseInitializer.class);

    public static void initialize() {
        logger.info("Starting database initialization...");
        try (Connection conn = DatabaseUtil.getConnection()) {
            String schema = readSchema();
            if (schema == null || schema.isEmpty()) {
                throw new IllegalStateException("Could not read schema.sql from resources");
            }

            try (Statement stmt = conn.createStatement()) {
                // PostgreSQL driver can execute multiple statements at once
                stmt.execute(schema);
            }

            // Initialize Master Data schemas and offline datasets
            new MedicineMasterDAO().initializeMasterData();
            new HsnMasterDAO().initializeMasterData();

            logger.info("Database initialization completed successfully.");
        } catch (Exception e) {
            logger.error("Failed to initialize database", e);
            throw new IllegalStateException("Database initialization failed", e);
        }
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
