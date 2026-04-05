package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Production Monitoring Initializer
 * Enables health monitoring and resource auditing on application startup
 */
public class ProductionMonitoringInitializer {
    private static final Logger logger = LoggerFactory.getLogger(ProductionMonitoringInitializer.class);
    
    /**
     * Initialize all production monitoring systems
     * Call this during application startup (in App.start() or Main.main())
     */
    public static void initializeMonitoring() {
        String initMsg = "Initializing Production Monitoring Systems...";
        System.out.println(initMsg);  // Explicit console output
        logger.info(initMsg);
        
        try {
            // 1. Enable Resource Auditing (checks every 60 seconds)
            ResourceAuditor auditor = ResourceAuditor.getInstance();
            auditor.enableAuditing(60);
            String msg1 = "✓ Resource Auditor enabled (60 second interval)";
            System.out.println(msg1);
            logger.info(msg1);
            
            // 2. Initialize Query Cache
            QueryResultCache cache = QueryResultCache.getInstance();
            String msg2 = "✓ Query Result Cache initialized";
            System.out.println(msg2);
            logger.info(msg2);
            
            // 3. Get initial health status
            ApplicationHealthMonitor healthMonitor = ApplicationHealthMonitor.getInstance();
            ApplicationHealthMonitor.ApplicationHealth health = healthMonitor.getOverallHealth();
            
            String healthMsg = "Initial Application Health: " + health.status;
            System.out.println(healthMsg);
            logger.info(healthMsg);
            health.components.forEach(component -> {
                String compMsg = "  - " + component.component + ": " + component.status + 
                                " (" + component.utilizationPercent + "%)";
                System.out.println(compMsg);
                logger.info(compMsg);
            });
            
            // 4. Log configuration
            System.out.println("Production Monitoring Configuration:");
            logger.info("Production Monitoring Configuration:");
            System.out.println("  - Connection Pool Warning Threshold: 80%");
            logger.info("  - Connection Pool Warning Threshold: 80%");
            System.out.println("  - Connection Pool Critical Threshold: 95%");
            logger.info("  - Connection Pool Critical Threshold: 95%");
            System.out.println("  - Memory Warning Threshold: 85%");
            logger.info("  - Memory Warning Threshold: 85%");
            System.out.println("  - Query Slow Threshold: 200ms");
            logger.info("  - Query Slow Threshold: 200ms");
            System.out.println("  - Resource Audit Interval: 60 seconds");
            logger.info("  - Resource Audit Interval: 60 seconds");
            System.out.println("  - Query Cache TTL: 60 seconds");
            logger.info("  - Query Cache TTL: 60 seconds");
            
            String successMsg = "✅ Production Monitoring initialized successfully!";
            System.out.println(successMsg);
            logger.info(successMsg);
            
        } catch (Exception e) {
            String errorMsg = "Failed to initialize production monitoring: " + e.getMessage();
            System.out.println(errorMsg);
            e.printStackTrace();
            logger.error(errorMsg, e);
            throw new RuntimeException("Production monitoring initialization failed", e);
        }
    }
    
    /**
     * Print current health status (useful for diagnostics)
     */
    public static void printHealthStatus() {
        ApplicationHealthMonitor healthMonitor = ApplicationHealthMonitor.getInstance();
        ApplicationHealthMonitor.ApplicationHealth health = healthMonitor.getOverallHealth();
        
        System.out.println("\n" + "=".repeat(60));
        System.out.println("APPLICATION HEALTH REPORT");
        System.out.println("=".repeat(60));
        System.out.println("Overall Status: " + health.status);
        System.out.println("Timestamp: " + health.timestamp);
        System.out.println();
        
        System.out.println("Component Status:");
        health.components.forEach(component -> {
            String icon = component.isHealthy() ? "✓" : component.isWarning() ? "⚠" : "✗";
            System.out.printf("  %s %-18s: %-10s (%d%%)  %s%n",
                icon, component.component, component.status,
                component.utilizationPercent, component.details);
        });
        
        System.out.println();
        System.out.println("Query Performance:");
        ApplicationHealthMonitor.QueryPerformanceStats queryStats = healthMonitor.getQueryPerformanceStats();
        System.out.printf("  Total Queries: %d%n", queryStats.totalQueries);
        System.out.printf("  Slow Queries: %d (%.2f%%)%n", queryStats.slowQueries, queryStats.slowQueryPercent);
        System.out.printf("  Avg Execution Time: %d ms%n", queryStats.avgExecutionTimeMs);
        
        System.out.println();
        System.out.println("Cache Performance:");
        QueryResultCache.CacheStats cacheStats = QueryResultCache.getInstance().getStats();
        System.out.printf("  Entries: %d%n", cacheStats.entryCount);
        System.out.printf("  Hit Rate: %.1f%%%n", cacheStats.hitRatePercent);
        
        System.out.println();
        System.out.println("Resource Audit:");
        ResourceAuditor.AuditReport auditReport = ResourceAuditor.getInstance().getAuditReport();
        System.out.printf("  Open Resources: %d%n", auditReport.currentOpenResources);
        System.out.printf("  Leak Reports: %d%n", auditReport.totalLeakReportCount);
        System.out.printf("  Auditing Enabled: %s%n", auditReport.auditingEnabled);
        
        System.out.println();
        System.out.println("Transactions:");
        System.out.printf("  Failures: %d%n", health.transactionFailures);
        
        System.out.println("=".repeat(60) + "\n");
    }
    
    /**
     * Emergency health check - raises exception if critical issues found
     */
    public static void emergencyHealthCheck() throws RuntimeException {
        ApplicationHealthMonitor healthMonitor = ApplicationHealthMonitor.getInstance();
        ApplicationHealthMonitor.ApplicationHealth health = healthMonitor.getOverallHealth();
        
        boolean hasCritical = health.components.stream()
            .anyMatch(c -> "CRITICAL".equals(c.status));
        
        if (hasCritical) {
            printHealthStatus();
            throw new RuntimeException("CRITICAL: Application health check failed!");
        }
    }
    
    /**
     * Graceful shutdown of monitoring systems
     */
    public static void shutdown() {
        logger.info("Shutting down Production Monitoring Systems...");
        
        try {
            ResourceAuditor.getInstance().disableAuditing();
            QueryResultCache.getInstance().clearAll();
            logger.info("✓ Production Monitoring shut down successfully");
        } catch (Exception e) {
            logger.error("Error during monitoring shutdown", e);
        }
    }
}

