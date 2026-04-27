package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

/**
 * Local Health Report Export - Saves health reports locally for offline viewing
 * Pharmacy staff can view these reports without internet
 */
public class LocalHealthReportExporter {
    private static final Logger logger = LoggerFactory.getLogger(LocalHealthReportExporter.class);
    
    // Default export directory: {APP_HOME}/health_reports/
    private static String reportDirectory = System.getProperty("user.home") + 
                                           File.separator + "ArogyaPOS_HealthReports";
    
    static {
        // Create directory if doesn't exist
        new File(reportDirectory).mkdirs();
    }
    
    /**
     * Export current health status to local file
     * Saved as: health_reports/health_YYYY-MM-DD_HHmmss.txt
     */
    public static String exportHealthReport() {
        try {
            ApplicationHealthMonitor monitor = ApplicationHealthMonitor.getInstance();
            ApplicationHealthMonitor.ApplicationHealth health = monitor.getOverallHealth();
            
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"));
            String filename = reportDirectory + File.separator + "health_" + timestamp + ".txt";
            
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filename))) {
                writer.write(generateHealthReport(health, monitor));
                writer.flush();
                
                logger.info("Health report exported to: {}", filename);
                return filename;
            }
        } catch (IOException e) {
            logger.error("Error exporting health report", e);
            return null;
        }
    }
    
    /**
     * Export resource audit report to local file
     */
    public static String exportAuditReport() {
        try {
            ResourceAuditor auditor = ResourceAuditor.getInstance();
            ResourceAuditor.AuditReport report = auditor.getAuditReport();
            
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"));
            String filename = reportDirectory + File.separator + "audit_" + timestamp + ".txt";
            
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filename))) {
                writer.write(generateAuditReport(report));
                writer.flush();
                
                logger.info("Audit report exported to: {}", filename);
                return filename;
            }
        } catch (IOException e) {
            logger.error("Error exporting audit report", e);
            return null;
        }
    }
    
    /**
     * Export cache statistics report
     */
    public static String exportCacheReport() {
        try {
            QueryResultCache cache = QueryResultCache.getInstance();
            QueryResultCache.CacheStats stats = cache.getStats();
            
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"));
            String filename = reportDirectory + File.separator + "cache_" + timestamp + ".txt";
            
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filename))) {
                writer.write(generateCacheReport(stats));
                writer.flush();
                
                logger.info("Cache report exported to: {}", filename);
                return filename;
            }
        } catch (IOException e) {
            logger.error("Error exporting cache report", e);
            return null;
        }
    }
    
    /**
     * Export comprehensive daily report (health + audit + cache)
     */
    public static String exportDailyReport() {
        try {
            ApplicationHealthMonitor monitor = ApplicationHealthMonitor.getInstance();
            ResourceAuditor auditor = ResourceAuditor.getInstance();
            QueryResultCache cache = QueryResultCache.getInstance();
            
            ApplicationHealthMonitor.ApplicationHealth health = monitor.getOverallHealth();
            ResourceAuditor.AuditReport audit = auditor.getAuditReport();
            QueryResultCache.CacheStats cacheStats = cache.getStats();
            
            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"));
            String filename = reportDirectory + File.separator + "daily_" + timestamp + ".txt";
            
            try (BufferedWriter writer = new BufferedWriter(new FileWriter(filename))) {
                writer.write("=" .repeat(70) + "\n");
                writer.write("AROGYAPOS DAILY HEALTH REPORT\n");
                writer.write("=" .repeat(70) + "\n\n");
                writer.write("Generated: " + LocalDateTime.now() + "\n\n");
                
                writer.write("SECTION 1: APPLICATION HEALTH\n");
                writer.write("-".repeat(70) + "\n");
                writer.write(generateHealthReport(health, monitor));
                writer.write("\n\n");
                
                writer.write("SECTION 2: RESOURCE AUDIT\n");
                writer.write("-".repeat(70) + "\n");
                writer.write(generateAuditReport(audit));
                writer.write("\n\n");
                
                writer.write("SECTION 3: CACHE PERFORMANCE\n");
                writer.write("-".repeat(70) + "\n");
                writer.write(generateCacheReport(cacheStats));
                writer.write("\n\n");
                
                writer.write("=" .repeat(70) + "\n");
                writer.write("END OF REPORT\n");
                writer.write("=" .repeat(70) + "\n");
                
                writer.flush();
                
                logger.info("Daily report exported to: {}", filename);
                return filename;
            }
        } catch (IOException e) {
            logger.error("Error exporting daily report", e);
            return null;
        }
    }
    
    /**
     * Get the health reports directory
     */
    public static String getReportDirectory() {
        return reportDirectory;
    }
    
    /**
     * Open health reports directory in file explorer
     */
    public static void openReportsDirectory() {
        try {
            String os = System.getProperty("os.name").toLowerCase();
            
            if (os.contains("win")) {
                Runtime.getRuntime().exec("explorer " + reportDirectory);
            } else if (os.contains("mac")) {
                Runtime.getRuntime().exec(new String[]{"open", reportDirectory});
            } else if (os.contains("linux")) {
                Runtime.getRuntime().exec("nautilus " + reportDirectory);
            }
            
            logger.info("Opened reports directory: {}", reportDirectory);
        } catch (IOException e) {
            logger.error("Error opening reports directory", e);
        }
    }
    
    /**
     * List all health reports available
     */
    public static int getReportCount() {
        File dir = new File(reportDirectory);
        File[] files = dir.listFiles();
        return files != null ? files.length : 0;
    }
    
    // ============ Report Generation Methods ============
    
    private static String generateHealthReport(ApplicationHealthMonitor.ApplicationHealth health,
                                              ApplicationHealthMonitor monitor) {
        StringBuilder sb = new StringBuilder();
        
        sb.append("Overall Status: ").append(health.status).append("\n");
        sb.append("Timestamp: ").append(health.timestamp).append("\n\n");
        
        sb.append("COMPONENT STATUS:\n");
        for (ApplicationHealthMonitor.HealthStatus component : health.components) {
            String icon = component.isHealthy() ? "✓" : component.isWarning() ? "⚠" : "✗";
            sb.append(String.format("  %s %-18s: %-10s (%d%%) %s\n",
                icon, component.component, component.status,
                component.utilizationPercent, component.details));
        }
        
        sb.append("\nQUERY PERFORMANCE:\n");
        ApplicationHealthMonitor.QueryPerformanceStats queryStats = monitor.getQueryPerformanceStats();
        sb.append(String.format("  Total Queries: %d\n", queryStats.totalQueries));
        sb.append(String.format("  Slow Queries: %d (%.2f%%)\n", queryStats.slowQueries, queryStats.slowQueryPercent));
        sb.append(String.format("  Avg Execution Time: %d ms\n", queryStats.avgExecutionTimeMs));
        
        sb.append("\nTRANSACTIONS:\n");
        sb.append(String.format("  Total: %d\n", health.totalTransactions));
        sb.append(String.format("  Failures: %d\n", health.transactionFailures));
        
        return sb.toString();
    }
    
    private static String generateAuditReport(ResourceAuditor.AuditReport report) {
        StringBuilder sb = new StringBuilder();
        
        sb.append("Auditing Enabled: ").append(report.auditingEnabled).append("\n");
        sb.append("Open Resources: ").append(report.currentOpenResources).append("\n");
        sb.append("Leak Reports Count: ").append(report.totalLeakReportCount).append("\n");
        sb.append("Status: ").append(report.isHealthy() ? "HEALTHY ✓" : "ISSUES DETECTED ⚠").append("\n");
        
        if (!report.recentReports.isEmpty()) {
            sb.append("\nRECENT LEAK REPORTS:\n");
            for (ResourceAuditor.ResourceLeakReport leak : report.recentReports) {
                sb.append(String.format("  [%s] Found %d leaked resources:\n",
                    leak.detectionTime, leak.leakCount));
                for (ResourceAuditor.ResourceHandle resource : leak.leakedResources) {
                    sb.append(String.format("    - %s (%s) opened from: %s\n",
                        resource.resourceType, resource.implementationClass,
                        resource.getCreationLocationSummary()));
                }
            }
        }
        
        return sb.toString();
    }
    
    private static String generateCacheReport(QueryResultCache.CacheStats stats) {
        StringBuilder sb = new StringBuilder();
        
        sb.append("Total Entries: ").append(stats.entryCount).append("\n");
        sb.append("Total Accesses: ").append(stats.totalAccesses).append("\n");
        sb.append("Cache Hits: ").append(stats.totalHits).append("\n");
        sb.append("Hit Rate: ").append(String.format("%.1f%%", stats.hitRatePercent)).append("\n");
        sb.append("Status: ").append(stats.hitRatePercent > 70 ? "GOOD ✓" : "NEEDS OPTIMIZATION ⚠").append("\n");
        
        return sb.toString();
    }
}
