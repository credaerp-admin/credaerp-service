package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDateTime;
import java.util.*;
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
                // Check if resource has been open for more than 30 seconds (likely leak)
                if (currentTime - handle.createdTime > 30000) {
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
                
                logger.warn("Resource Leak Detected: {} unclosed resources found (open > 30 seconds)",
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
            
            // Find first stack element not in util or java packages
            for (StackTraceElement element : stackTrace) {
                if (!element.getClassName().startsWith("java.") && 
                    !element.getClassName().startsWith("com.zaxxer")) {
                    return element.getClassName() + "." + element.getMethodName() + 
                           ":" + element.getLineNumber();
                }
            }
            
            return stackTrace[stackTrace.length - 1].toString();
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


