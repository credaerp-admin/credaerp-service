package com.saitech.pos.controller;

import com.saitech.pos.util.ApplicationHealthMonitor;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.LocalHealthReportExporter;
import com.saitech.pos.util.ProductionMonitoringInitializer;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.URL;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.TimeUnit;
import java.util.ResourceBundle;

/**
 * Health & Diagnostics Panel - For pharmacy staff to monitor app health locally
 * Accessible from Settings menu
 */
public class HealthDiagnosticsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(HealthDiagnosticsController.class);
    private static final long AUTO_REFRESH_SECONDS = 30L;
    
    @FXML
    private Label overallStatusLabel;
    
    @FXML
    private TextArea healthDetailsTextArea;
    
    @FXML
    private Button refreshHealthButton;
    
    @FXML
    private Button exportHealthButton;
    
    @FXML
    private Button exportDailyReportButton;
    
    @FXML
    private Button openReportsDirectoryButton;
    
    @FXML
    private Label reportCountLabel;
    
    private Stage stage;
    private volatile ScheduledExecutorService autoRefreshScheduler;
    private volatile ScheduledFuture<?> autoRefreshFuture;
    
    @Override
    public void initialize(URL location, ResourceBundle resources) {
        logger.info("HealthDiagnosticsController initialized");
        
        // Refresh health info when shown
        refreshHealthInfo();
        
        // Setup button handlers
        refreshHealthButton.setOnAction(e -> refreshHealthInfo());
        exportHealthButton.setOnAction(e -> exportCurrentHealth());
        exportDailyReportButton.setOnAction(e -> exportDailyReport());
        openReportsDirectoryButton.setOnAction(e -> openReportsDirectory());
        
        // Auto-refresh every 30 seconds
        startAutoRefresh();
    }
    
    /**
     * Refresh health information and display
     */
    private void refreshHealthInfo() {
        AppExecutor.execute(() -> {
            try {
                ApplicationHealthMonitor monitor = ApplicationHealthMonitor.getInstance();
                ApplicationHealthMonitor.ApplicationHealth health = monitor.getOverallHealth();
                
                Platform.runLater(() -> {
                    // Update overall status label with color
                    updateStatusLabel(health.status);
                    
                    // Build detailed health text
                    StringBuilder details = new StringBuilder();
                    details.append("╔════════════════════════════════════════════════════════╗\n");
                    details.append("║         TILLIO POS HEALTH & DIAGNOSTICS REPORT        ║\n");
                    details.append("╚════════════════════════════════════════════════════════╝\n\n");
                    
                    details.append("Overall Status: ").append(health.status).append("\n");
                    details.append("Last Update: ").append(health.timestamp).append("\n\n");
                    
                    details.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
                    details.append("COMPONENT STATUS\n");
                    details.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n\n");
                    
                    for (ApplicationHealthMonitor.HealthStatus component : health.components) {
                        String icon = component.isHealthy() ? "✓" : component.isWarning() ? "⚠" : "✗";
                        details.append(String.format("%s %-20s : %10s (%3d%%) %s\n",
                            icon, component.component, component.status,
                            component.utilizationPercent, component.details));
                    }
                    
                    details.append("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
                    details.append("QUERY PERFORMANCE\n");
                    details.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n\n");
                    
                    ApplicationHealthMonitor.QueryPerformanceStats queryStats = monitor.getQueryPerformanceStats();
                    details.append(String.format("  Total Queries Executed: %d\n", queryStats.totalQueries));
                    details.append(String.format("  Slow Queries (>200ms):  %d (%.2f%%)\n", 
                        queryStats.slowQueries, queryStats.slowQueryPercent));
                    details.append(String.format("  Avg Execution Time:     %d ms\n", 
                        queryStats.avgExecutionTimeMs));
                    
                    details.append("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
                    details.append("RECOMMENDATIONS\n");
                    details.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n\n");
                    
                    // Add recommendations based on status
                    for (ApplicationHealthMonitor.HealthStatus component : health.components) {
                        if (component.isWarning()) {
                            details.append("⚠  WARNING - ").append(component.component).append("\n");
                            details.append("    Action: Monitor this component\n\n");
                        } else if (component.isError()) {
                            details.append("🔴 CRITICAL - ").append(component.component).append("\n");
                            details.append("    Action: Please contact support if issue persists\n\n");
                        }
                    }
                    
                    details.append("\n━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
                    details.append("LOCAL REPORTS SAVED: ").append(LocalHealthReportExporter.getReportCount()).append("\n");
                    details.append("━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━━\n");
                    
                    healthDetailsTextArea.setText(details.toString());
                    reportCountLabel.setText("Local Reports: " + LocalHealthReportExporter.getReportCount());
                });
            } catch (Exception e) {
                logger.error("Error refreshing health info", e);
            }
        });
    }
    
    /**
     * Export current health snapshot
     */
    private void exportCurrentHealth() {
        AppExecutor.execute(() -> {
            try {
                String filename = LocalHealthReportExporter.exportHealthReport();
                Platform.runLater(() -> {
                    if (filename != null) {
                        showAlert(Alert.AlertType.INFORMATION, "Export Successful",
                            "Health report saved to:\n" + filename);
                        reportCountLabel.setText("Local Reports: " + LocalHealthReportExporter.getReportCount());
                    } else {
                        showAlert(Alert.AlertType.ERROR, "Export Failed",
                            "Failed to export health report");
                    }
                });
            } catch (Exception e) {
                logger.error("Error exporting health", e);
            }
        });
    }
    
    /**
     * Export comprehensive daily report
     */
    private void exportDailyReport() {
        AppExecutor.execute(() -> {
            try {
                String filename = LocalHealthReportExporter.exportDailyReport();
                Platform.runLater(() -> {
                    if (filename != null) {
                        showAlert(Alert.AlertType.INFORMATION, "Daily Report Generated",
                            "Comprehensive daily report saved to:\n" + filename);
                        reportCountLabel.setText("Local Reports: " + LocalHealthReportExporter.getReportCount());
                    } else {
                        showAlert(Alert.AlertType.ERROR, "Report Generation Failed",
                            "Failed to generate daily report");
                    }
                });
            } catch (Exception e) {
                logger.error("Error exporting daily report", e);
            }
        });
    }
    
    /**
     * Open reports directory in file explorer
     */
    private void openReportsDirectory() {
        AppExecutor.execute(() -> {
            try {
                LocalHealthReportExporter.openReportsDirectory();
                showAlert(Alert.AlertType.INFORMATION, "Directory Opened",
                    "Reports directory opened in file explorer\n\nLocation: " +
                    LocalHealthReportExporter.getReportDirectory());
            } catch (Exception e) {
                logger.error("Error opening reports directory", e);
                showAlert(Alert.AlertType.ERROR, "Error",
                    "Could not open reports directory:\n" + e.getMessage());
            }
        });
    }
    
    /**
     * Update status label with appropriate styling
     */
    private void updateStatusLabel(String status) {
        String style = switch (status) {
            case "HEALTHY" -> "-fx-text-fill: green; -fx-font-size: 16; -fx-font-weight: bold;";
            case "DEGRADED" -> "-fx-text-fill: orange; -fx-font-size: 16; -fx-font-weight: bold;";
            case "UNHEALTHY" -> "-fx-text-fill: red; -fx-font-size: 16; -fx-font-weight: bold;";
            default -> "-fx-text-fill: gray; -fx-font-size: 16; -fx-font-weight: bold;";
        };
        
        overallStatusLabel.setStyle(style);
        overallStatusLabel.setText("Status: " + status);
    }
    
    /**
     * Show alert dialog
     */
    private void showAlert(Alert.AlertType type, String title, String content) {
        Platform.runLater(() -> {
            Alert alert = new Alert(type);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }
    
    /**
     * Start auto-refresh every 30 seconds
     */
    private void startAutoRefresh() {
        if (autoRefreshScheduler == null) {
            synchronized (this) {
                if (autoRefreshScheduler == null) {
                    ThreadFactory tf = r -> {
                        Thread t = new Thread(r, "HealthAutoRefresh");
                        t.setDaemon(true);
                        return t;
                    };
                    autoRefreshScheduler = Executors.newSingleThreadScheduledExecutor(tf);
                }
            }
        }
        if (autoRefreshFuture == null || autoRefreshFuture.isCancelled() || autoRefreshFuture.isDone()) {
            autoRefreshFuture = autoRefreshScheduler.scheduleAtFixedRate(() -> {
                try {
                    refreshHealthInfo();
                } catch (Exception e) {
                    logger.warn("Auto-refresh failed", e);
                }
            }, AUTO_REFRESH_SECONDS, AUTO_REFRESH_SECONDS, TimeUnit.SECONDS);
        }
    }

    private void stopAutoRefresh() {
        ScheduledFuture<?> future = autoRefreshFuture;
        autoRefreshFuture = null;
        if (future != null) {
            future.cancel(true);
        }
        ScheduledExecutorService scheduler = autoRefreshScheduler;
        autoRefreshScheduler = null;
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
    }
    
    public void setStage(Stage stage) {
        this.stage = stage;
        if (this.stage != null) {
            this.stage.setOnHidden(e -> stopAutoRefresh());
        }
    }
}

