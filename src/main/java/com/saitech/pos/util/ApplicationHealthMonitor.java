package com.saitech.pos.util;

import com.zaxxer.hikari.HikariDataSource;
import com.zaxxer.hikari.HikariPoolMXBean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.lang.management.ManagementFactory;
import java.lang.management.MemoryMXBean;
import java.lang.management.MemoryUsage;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Application Health Monitor - Tracks connection pool, memory, and resource usage
 * for production monitoring and alerting.
 */
public class ApplicationHealthMonitor {
    private static final Logger logger = LoggerFactory.getLogger(ApplicationHealthMonitor.class);
    
    private static final ApplicationHealthMonitor INSTANCE = new ApplicationHealthMonitor();
    
    // Monitoring thresholds
    private static final int CONNECTION_POOL_WARNING_THRESHOLD = 80;  // 80%
    private static final int CONNECTION_POOL_CRITICAL_THRESHOLD = 95; // 95%
    private static final long MEMORY_WARNING_THRESHOLD = 85;           // 85% of max
    private static final long QUERY_SLOW_THRESHOLD_MS = 1000;          // 1000ms
    
    // Metrics storage
    private final Map<String, Long> queryExecutionTimes = Collections.synchronizedMap(new LinkedHashMap<String, Long>() {
        protected boolean removeEldestEntry(Map.Entry eldest) {
            return size() > 100; // Keep last 100 queries
        }
    });
    
    private final AtomicLong totalQueries = new AtomicLong(0);
    private final AtomicLong slowQueries = new AtomicLong(0);
    private final AtomicLong totalTransactions = new AtomicLong(0);
    private final AtomicLong transactionFailures = new AtomicLong(0);
    private final AtomicLong lastMemoryCheckTime = new AtomicLong(System.currentTimeMillis());
    
    private MemoryMXBean memoryBean;
    private LocalDateTime lastHealthCheck = LocalDateTime.now();
    
    private ApplicationHealthMonitor() {
        this.memoryBean = ManagementFactory.getMemoryMXBean();
    }
    
    public static ApplicationHealthMonitor getInstance() {
        return INSTANCE;
    }
    
    /**
     * Record query execution time for monitoring
     */
    public void recordQueryExecution(String query, long executionTimeMs) {
        totalQueries.incrementAndGet();
        
        if (executionTimeMs > QUERY_SLOW_THRESHOLD_MS) {
            slowQueries.incrementAndGet();
            logger.warn("DB SLOW_QUERY time={}ms operation=EXECUTE query=\"{}\"", executionTimeMs, 
                query.length() > 100 ? query.substring(0, 100) + "..." : query);
        }
        
        String key = System.currentTimeMillis() + "_" + (totalQueries.get());
        queryExecutionTimes.put(key, executionTimeMs);
    }
    
    /**
     * Record successful transaction.
     */
    public void recordTransactionSuccess() {
        totalTransactions.incrementAndGet();
    }

    /**
     * Record transaction failure for monitoring
     */
    public void recordTransactionFailure(String type, String details) {
        totalTransactions.incrementAndGet();
        transactionFailures.incrementAndGet();
        logger.error("DB TRANSACTION_FAILURE type={} details=\"{}\"", type, details);
    }
    
    /**
     * Get connection pool health status
     */
    public HealthStatus getConnectionPoolHealth() {
        try {
            HikariDataSource dataSource = DatabaseUtil.getDataSource();
            if (dataSource == null) {
                return new HealthStatus("CONNECTION_POOL", "UNKNOWN", 0, "DataSource not initialized");
            }
            
            HikariPoolMXBean poolMXBean = dataSource.getHikariPoolMXBean();
            int activeConnections = poolMXBean.getActiveConnections();
            int idleConnections = poolMXBean.getIdleConnections();
            int totalConnections = activeConnections + idleConnections;
            int maxConnections = dataSource.getMaximumPoolSize();
            
            int utilizationPercent = (totalConnections * 100) / maxConnections;
            String status = "HEALTHY";
            String severity = "INFO";
            
            if (utilizationPercent > CONNECTION_POOL_CRITICAL_THRESHOLD) {
                status = "CRITICAL";
                severity = "ERROR";
                logger.error("CRITICAL: Connection pool utilization at {}% ({}{})", 
                    utilizationPercent, totalConnections, "/" + maxConnections);
            } else if (utilizationPercent > CONNECTION_POOL_WARNING_THRESHOLD) {
                status = "WARNING";
                severity = "WARN";
                logger.warn("WARNING: Connection pool utilization at {}% ({}/{})", 
                    utilizationPercent, totalConnections, maxConnections);
            }
            
            return new HealthStatus("CONNECTION_POOL", status, utilizationPercent,
                String.format("Active: %d, Idle: %d, Max: %d", activeConnections, idleConnections, maxConnections));
        } catch (Exception e) {
            logger.error("Error monitoring connection pool health", e);
            return new HealthStatus("CONNECTION_POOL", "ERROR", 0, "Exception: " + e.getMessage());
        }
    }
    
    /**
     * Get memory usage health status
     */
    public HealthStatus getMemoryHealth() {
        try {
            MemoryUsage heapUsage = memoryBean.getHeapMemoryUsage();
            long used = heapUsage.getUsed();
            long max = heapUsage.getMax();
            long utilized = (used * 100) / max;
            
            String status = "HEALTHY";
            if (utilized > 90) {
                status = "CRITICAL";
                logger.error("CRITICAL: Heap memory utilization at {}%", utilized);
            } else if (utilized > MEMORY_WARNING_THRESHOLD) {
                status = "WARNING";
                logger.warn("WARNING: Heap memory utilization at {}%", utilized);
            }
            
            lastMemoryCheckTime.set(System.currentTimeMillis());
            
            return new HealthStatus("MEMORY", status, (int) utilized,
                String.format("Used: %d MB / %d MB", used / 1024 / 1024, max / 1024 / 1024));
        } catch (Exception e) {
            logger.error("Error monitoring memory health", e);
            return new HealthStatus("MEMORY", "ERROR", 0, "Exception: " + e.getMessage());
        }
    }
    
    /**
     * Get overall application health
     */
    public ApplicationHealth getOverallHealth() {
        List<HealthStatus> statuses = new ArrayList<>();
        statuses.add(getConnectionPoolHealth());
        statuses.add(getMemoryHealth());
        
        boolean hasErrors = statuses.stream().anyMatch(s -> "ERROR".equals(s.status) || "CRITICAL".equals(s.status));
        boolean hasWarnings = statuses.stream().anyMatch(s -> "WARNING".equals(s.status));
        
        String overallStatus = hasErrors ? "UNHEALTHY" : (hasWarnings ? "DEGRADED" : "HEALTHY");
        
        lastHealthCheck = LocalDateTime.now();
        
        return new ApplicationHealth(
            overallStatus,
            lastHealthCheck,
            statuses,
            totalQueries.get(),
            slowQueries.get(),
            totalTransactions.get(),
            transactionFailures.get()
        );
    }
    
    /**
     * Get query performance statistics
     */
    public QueryPerformanceStats getQueryPerformanceStats() {
        long total = totalQueries.get();
        long slow = slowQueries.get();
        
        double slowQueryPercent = total > 0 ? (slow * 100.0) / total : 0;
        long avgExecutionTime = 0;
        
        if (!queryExecutionTimes.isEmpty()) {
            synchronized (queryExecutionTimes) {
                // average() returns OptionalDouble, so we need to get the double and cast to long
                avgExecutionTime = (long) queryExecutionTimes.values().stream()
                    .mapToLong(Long::longValue)
                    .average()
                    .orElse(0.0);
            }
        }
        
        return new QueryPerformanceStats(total, slow, slowQueryPercent, avgExecutionTime);
    }
    
    /**
     * Reset daily metrics (call at midnight)
     */
    public void resetDailyMetrics() {
        totalQueries.set(0);
        slowQueries.set(0);
        totalTransactions.set(0);
        transactionFailures.set(0);
        queryExecutionTimes.clear();
        logger.info("APP METRICS_RESET context=daily_reset - Daily monitoring metrics reset");
    }
    
    // ============ Inner Classes ============
    
    public static class HealthStatus {
        public String component;
        public String status;
        public int utilizationPercent;
        public String details;
        
        public HealthStatus(String component, String status, int utilizationPercent, String details) {
            this.component = component;
            this.status = status;
            this.utilizationPercent = utilizationPercent;
            this.details = details;
        }
        
        public boolean isHealthy() {
            return "HEALTHY".equals(status);
        }
        
        public boolean isWarning() {
            return "WARNING".equals(status);
        }
        
        public boolean isError() {
            return "ERROR".equals(status) || "CRITICAL".equals(status);
        }
    }
    
    public static class ApplicationHealth {
        public String status;
        public LocalDateTime timestamp;
        public List<HealthStatus> components;
        public long totalQueries;
        public long slowQueries;
        public long totalTransactions;
        public long transactionFailures;
        
        public ApplicationHealth(String status, LocalDateTime timestamp, List<HealthStatus> components,
                               long totalQueries, long slowQueries, long totalTransactions, long transactionFailures) {
            this.status = status;
            this.timestamp = timestamp;
            this.components = components;
            this.totalQueries = totalQueries;
            this.slowQueries = slowQueries;
            this.totalTransactions = totalTransactions;
            this.transactionFailures = transactionFailures;
        }
    }
    
    public static class QueryPerformanceStats {
        public long totalQueries;
        public long slowQueries;
        public double slowQueryPercent;
        public long avgExecutionTimeMs;
        
        public QueryPerformanceStats(long totalQueries, long slowQueries, double slowQueryPercent, long avgExecutionTimeMs) {
            this.totalQueries = totalQueries;
            this.slowQueries = slowQueries;
            this.slowQueryPercent = slowQueryPercent;
            this.avgExecutionTimeMs = avgExecutionTimeMs;
        }
    }
}
