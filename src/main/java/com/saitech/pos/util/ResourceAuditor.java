package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Automated Resource Auditor - Detects and reports unclosed database resources
 * Runs periodic checks to identify potential resource leaks
 */
public class ResourceAuditor {
    private static final Logger logger = LoggerFactory.getLogger(ResourceAuditor.class);
    
    private static final ResourceAuditor INSTANCE = new ResourceAuditor();
    
    // Resource tracking
    private final Map<Integer, ResourceHandle> openResources = new ConcurrentHashMap<>();
    private final List<ResourceLeakReport> leakReports = Collections.synchronizedList(new ArrayList<>());
    
    private final ScheduledExecutorService auditScheduler = new ScheduledThreadPoolExecutor(1, r -> {
        Thread t = new Thread(r, "ResourceAuditor");
        t.setDaemon(true);
        return t;
    });
    
    private boolean auditingEnabled = false;
    private int auditIntervalSeconds = 60; // Run audit every 60 seconds
    
    private ResourceAuditor() {}
    
    public static ResourceAuditor getInstance() {
        return INSTANCE;
    }
    
    /**
     * Enable automated resource auditing
     */
    public void enableAuditing(int intervalSeconds) {
        if (auditingEnabled) {
            return;
        }
        
        this.auditIntervalSeconds = intervalSeconds;
        this.auditingEnabled = true;
        
        auditScheduler.scheduleAtFixedRate(
            this::performAudit,
            intervalSeconds,
            intervalSeconds,
            TimeUnit.SECONDS
        );
        
        logger.info("Resource auditing enabled (interval: {} seconds)", intervalSeconds);
    }
    
    /**
     * Disable automated resource auditing
     */
    public void disableAuditing() {
        this.auditingEnabled = false;
        auditScheduler.shutdown();
        logger.info("Resource auditing disabled");
    }
    
    /**
     * Track opened connection
     */
    public void trackConnection(Connection conn) {
        if (!auditingEnabled || conn == null) {
            return;
        }
        
        int id = System.identityHashCode(conn);
        ResourceHandle handle = new ResourceHandle(
            id, "Connection", conn.getClass().getSimpleName(),
            Thread.currentThread().getStackTrace()
        );
        openResources.put(id, handle);
    }
    
    /**
     * Track opened prepared statement
     */
    public void trackPreparedStatement(PreparedStatement stmt) {
        if (!auditingEnabled || stmt == null) {
            return;
        }
        
        int id = System.identityHashCode(stmt);
        ResourceHandle handle = new ResourceHandle(
            id, "PreparedStatement", stmt.getClass().getSimpleName(),
            Thread.currentThread().getStackTrace()
        );
        openResources.put(id, handle);
    }
    
    /**
     * Track opened result set
     */
    public void trackResultSet(ResultSet rs) {
        if (!auditingEnabled || rs == null) {
            return;
        }
        
        int id = System.identityHashCode(rs);
        ResourceHandle handle = new ResourceHandle(
            id, "ResultSet", rs.getClass().getSimpleName(),
            Thread.currentThread().getStackTrace()
        );
        openResources.put(id, handle);
    }
    
    /**
     * Mark resource as closed
     */
    public void markClosed(Object resource) {
        if (resource == null) {
            return;
        }
        openResources.remove(System.identityHashCode(resource));
    }
    
    /**
     * Perform audit check for unclosed resources
     */
    public void performAudit() {
        try {
            if (openResources.isEmpty()) {
                return;
            }
            
            List<ResourceHandle> leakedResources = new ArrayList<>();
            long currentTime = System.currentTimeMillis();
            
            openResources.forEach((id, handle) -> {
                // Use the global leak detection threshold from Constants
                long leakThreshold = Constants.DB_POOL_LEAK_DETECTION_THRESHOLD;
                
                // ResultSets might legitimately stay open slightly longer, give them a buffer
                if ("ResultSet".equals(handle.resourceType)) {
                    leakThreshold *= 2;
                }
                
                // Check if resource has been open for more than threshold (likely leak)
                if (currentTime - handle.createdTime > leakThreshold) {
                    leakedResources.add(handle);
                }
            });
            
            if (!leakedResources.isEmpty()) {
                ResourceLeakReport report = new ResourceLeakReport(
                    LocalDateTime.now(),
                    leakedResources.size(),
                    leakedResources
                );
                leakReports.add(report);
                
                logger.warn("Resource Leak Detected: {} unclosed resources found (open > threshold)",
                    leakedResources.size());
                
                leakedResources.forEach(resource -> {
                    logger.warn("  - {} ({}) opened by: {}",
                        resource.resourceType, resource.implementationClass,
                        resource.getCreationLocationSummary());
                });
            }
        } catch (Exception e) {
            logger.error("Error during resource audit", e);
        }
    }
    
    /**
     * Get audit report
     */
    public AuditReport getAuditReport() {
        return new AuditReport(
            auditingEnabled,
            openResources.size(),
            leakReports.size(),
            Collections.unmodifiableList(new ArrayList<>(leakReports))
        );
    }
    
    /**
     * Clear audit reports
     */
    public void clearReports() {
        leakReports.clear();
        logger.info("Audit reports cleared");
    }
    
    // ============ Inner Classes ============
    
    public static class ResourceHandle {
        public int id;
        public String resourceType;
        public String implementationClass;
        public StackTraceElement[] stackTrace;
        public long createdTime;
        
        public ResourceHandle(int id, String resourceType, String implementationClass, StackTraceElement[] stackTrace) {
            this.id = id;
            this.resourceType = resourceType;
            this.implementationClass = implementationClass;
            this.stackTrace = stackTrace;
            this.createdTime = System.currentTimeMillis();
        }
        
        public String getCreationLocationSummary() {
            if (stackTrace == null || stackTrace.length == 0) {
                return "Unknown";
            }
            
            // Find first stack element not in framework, util, or proxy packages
            for (StackTraceElement element : stackTrace) {
                String className = element.getClassName();
                if (!className.startsWith("java.") && 
                    !className.startsWith("javax.") &&
                    !className.startsWith("com.zaxxer") &&
                    !className.startsWith("org.postgresql") &&
                    !className.startsWith("com.sun.proxy") &&
                    !className.startsWith("jdk.proxy") &&
                    !className.equals("com.saitech.pos.util.ResourceAuditor") &&
                    !className.equals("com.saitech.pos.util.MonitoringJdbc") &&
                    !className.equals("com.saitech.pos.util.DatabaseUtil") &&
                    !className.equals("com.saitech.pos.util.MonitoringJdbc$ConnectionHandler") &&
                    !className.equals("com.saitech.pos.util.MonitoringJdbc$StatementHandler") &&
                    !className.equals("com.saitech.pos.util.MonitoringJdbc$ResultSetHandler") &&
                    !className.equals("com.saitech.pos.util.JdbcUtil")) {
                    return className + "." + element.getMethodName() + ":" + element.getLineNumber();
                }
            }
            
            // If all matched our exclusion list, just return the first element
            return stackTrace[0].toString();
        }
    }
    
    public static class ResourceLeakReport {
        public LocalDateTime detectionTime;
        public int leakCount;
        public List<ResourceHandle> leakedResources;
        
        public ResourceLeakReport(LocalDateTime detectionTime, int leakCount, List<ResourceHandle> leakedResources) {
            this.detectionTime = detectionTime;
            this.leakCount = leakCount;
            this.leakedResources = leakedResources;
        }
    }
    
    public static class AuditReport {
        public boolean auditingEnabled;
        public int currentOpenResources;
        public int totalLeakReportCount;
        public List<ResourceLeakReport> recentReports;
        
        public AuditReport(boolean auditingEnabled, int currentOpenResources, 
                          int totalLeakReportCount, List<ResourceLeakReport> recentReports) {
            this.auditingEnabled = auditingEnabled;
            this.currentOpenResources = currentOpenResources;
            this.totalLeakReportCount = totalLeakReportCount;
            this.recentReports = recentReports;
        }
        
        public boolean isHealthy() {
            return currentOpenResources == 0 && recentReports.isEmpty();
        }
    }
}


