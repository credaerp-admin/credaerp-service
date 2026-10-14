package com.saitech.pos.test;

import org.testcontainers.containers.PostgreSQLContainer;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.DatabaseInitializer;
import com.saitech.pos.util.AppExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class TestContainerManager {
    private static final Logger logger = LoggerFactory.getLogger(TestContainerManager.class);
    
    private static final PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:15-alpine")
            .withDatabaseName("pos_test_db")
            .withUsername("test")
            .withPassword("test");

    private static boolean initialized = false;

    public static synchronized void startContainer() {
        if (!initialized) {
            // DatabaseInitializer uses this flag to run migrations without
            // starting production background workers during tests.
            System.setProperty("pos.test.mode", "true");
            try {
                logger.info("Attempting to start PostgreSQL Testcontainer...");
                postgres.start();
                System.setProperty("db.url", postgres.getJdbcUrl());
                System.setProperty("db.user", postgres.getUsername());
                System.setProperty("db.password", postgres.getPassword());
            } catch (Exception e) {
                logger.warn("Testcontainers/Docker is not available. Falling back to local 'pos_test_db' database. Error: {}", e.getMessage());
                // Fallback to local pos_test_db database
                System.setProperty("db.url", "jdbc:postgresql://localhost:5432/pos_test_db");
                System.setProperty("db.user", "postgres");
                System.setProperty("db.password", "");
            }
            
            System.setProperty("pos.config.ignoreExternal", "true");
            
            // Force pool to reinitialize with new properties
            DatabaseUtil.closePool();
            
            // Run Flyway migrations
            DatabaseInitializer.initialize();
            
            initialized = true;
        }
    }

    public static synchronized void shutdown() {
        AppExecutor.shutdown();
        DatabaseUtil.closePool();
    }
}
