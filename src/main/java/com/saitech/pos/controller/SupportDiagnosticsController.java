package com.saitech.pos.controller;

import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.FileSecurityUtil;
import com.saitech.pos.util.ApplicationHealthMonitor;
import com.saitech.pos.util.CacheStats;
import com.saitech.pos.util.QueryResultCache;
import com.saitech.pos.util.ResourceAuditor;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.geometry.Insets;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.control.TabPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.layout.Region;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.FileWriter;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.ResourceBundle;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import javafx.scene.control.ComboBox;

public class SupportDiagnosticsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(SupportDiagnosticsController.class);
    private static final int ZIP_BUFFER_SIZE = 8192;
    private static final Duration BACKUP_WARNING_THRESHOLD = Duration.ofHours(24);

    @FXML private TabPane tabPane;
    @FXML private Label appVersionLabel;
    @FXML private Label osVersionLabel;
    @FXML private Label dbStatusLabel;
    @FXML private Label backupHealthLabel;
    @FXML private Label javaVersionLabel;
    @FXML private Button exportLogsBtn;
    @FXML private ComboBox<String> logRangeComboBox;
    @FXML private TextArea diagnosticOutput;
    @FXML private Label statusLabel;
    @FXML private VBox healthDetailsContainer;
    @FXML private Button refreshHealthBtn;
    @FXML private Button exportReportBtn;
    @FXML private Button rehashCheckpointsBtn;

    private ApplicationHealthMonitor healthMonitor;
    private DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.SUPPORT_DIAGNOSTICS, null)
                || !com.saitech.pos.util.LicenseManager.hasFeature(
                com.saitech.pos.model.LicenseFeature.SUPPORT_DIAGNOSTICS)) return;
        healthMonitor = ApplicationHealthMonitor.getInstance();

        // Populate log range selector
        if (logRangeComboBox != null) {
            logRangeComboBox.getItems().addAll(
                "Last 15 Minutes",
                "Last 1 Hour",
                "Today",
                "Full Session (All Logs)"
            );
            logRangeComboBox.setValue("Last 1 Hour"); // sensible default
        }

        if (refreshHealthBtn != null) {
            refreshHealthBtn.setOnAction(e -> refreshHealthStatus());
        }
        if (exportReportBtn != null) {
            exportReportBtn.setOnAction(e -> exportHealthReport());
        }
        if (rehashCheckpointsBtn != null) {
            rehashCheckpointsBtn.setOnAction(e -> handleRehashCheckpoints());
        }

        loadSystemDiagnostics();
        refreshHealthStatus();
    }

    private void loadSystemDiagnostics() {
        appVersionLabel.setText(Constants.APP_NAME + " " + Constants.APP_VERSION);
        osVersionLabel.setText(System.getProperty("os.name") + " (" + System.getProperty("os.arch") + ")");
        javaVersionLabel.setText("Java " + System.getProperty("java.version"));

        diagnosticOutput.setText("Starting system diagnostics...\n");
        checkDatabaseConnection();
    }

    private void refreshHealthStatus() {
        try {
            QueryResultCache cache = QueryResultCache.getInstance();
            final String cacheKey = "support_diagnostics_health_snapshot";
            ApplicationHealthMonitor.ApplicationHealth health = cache.get(cacheKey);
            if (health == null) {
                health = healthMonitor.getOverallHealth();
                cache.put(cacheKey, health, 15);
            }
            
            // Update overall status
            String statusText = "Overall Status: " + health.status;
            if (statusLabel != null) {
                statusLabel.setText(statusText);
                statusLabel.setStyle(getStatusStyle(health.status));
            }

            // Clear previous details
            if (healthDetailsContainer != null) {
                healthDetailsContainer.getChildren().clear();
            }

            // Add timestamp
            addDetailRow("Timestamp", health.timestamp != null ? health.timestamp.toString() : "N/A");

            // Add component status sections
            addSectionHeader("Component Status");
            for (ApplicationHealthMonitor.HealthStatus component : health.components) {
                addComponentRow(component);
            }

            // Add query performance stats
            ApplicationHealthMonitor.QueryPerformanceStats queryStats = healthMonitor.getQueryPerformanceStats();
            addSectionHeader("Query Performance");
            addDetailRow("Total Queries", String.valueOf(queryStats.totalQueries));
            addDetailRow("Slow Queries", queryStats.slowQueries + " (" + String.format("%.2f%%", queryStats.slowQueryPercent) + ")");
            addDetailRow("Avg Execution Time", queryStats.avgExecutionTimeMs + " ms");

            // Add cache stats
            CacheStats cacheStats = cache.getStats();
            addSectionHeader("Cache Performance");
            addDetailRow("Cache Entries", String.valueOf(cacheStats.entryCount()));
            addDetailRow("Hit Rate", String.format("%.1f%%", cacheStats.hitRatePercent()));
            addDetailRow("Accesses", String.valueOf(cacheStats.totalAccesses()));

            // Add resource audit
            ResourceAuditor.AuditReport auditReport = ResourceAuditor.getInstance().getAuditReport();
            addSectionHeader("Resource Audit");
            addDetailRow("Open Resources", String.valueOf(auditReport.currentOpenResources));
            addDetailRow("Total Leak Reports", String.valueOf(auditReport.totalLeakReportCount));
            addDetailRow("Auditing Enabled", auditReport.auditingEnabled ? "Yes" : "No");

            // Add transaction stats
            addSectionHeader("Transaction Statistics");
            addDetailRow("Total Transactions", String.valueOf(health.totalTransactions));
            addDetailRow("Transaction Failures", String.valueOf(health.transactionFailures));

            if (refreshHealthBtn != null) {
                refreshHealthBtn.setText("Refreshed ✓");
                refreshHealthBtn.setDisable(true);
                javafx.animation.PauseTransition pause = new javafx.animation.PauseTransition(javafx.util.Duration.seconds(1.5));
                pause.setOnFinished(ev -> {
                    refreshHealthBtn.setText("Refresh Status");
                    refreshHealthBtn.setDisable(false);
                });
                pause.play();
            }

        } catch (Exception e) {
            logger.error("Error refreshing health status", e);
            if (statusLabel != null) {
                statusLabel.setText("Error: " + e.getMessage());
                statusLabel.setStyle("-fx-text-fill: -t-danger;");
            }
        }
    }

    private String getStatusStyle(String status) {
        return switch (status) {
            case "HEALTHY" -> "-fx-text-fill: -t-success; -fx-font-weight: 700; -fx-font-size: 16px;";
            case "DEGRADED" -> "-fx-text-fill: -t-warning; -fx-font-weight: 700; -fx-font-size: 16px;";
            case "UNHEALTHY" -> "-fx-text-fill: -t-danger; -fx-font-weight: 700; -fx-font-size: 16px;";
            default -> "-fx-font-weight: 700; -fx-font-size: 16px;";
        };
    }

    private void addSectionHeader(String title) {
        if (healthDetailsContainer == null) return;

        Label header = new Label(title);
        header.setStyle("-fx-font-weight: 700; -fx-font-size: 13px; -fx-text-fill: -t-text-primary; -fx-padding: 12 0 6 0;");
        healthDetailsContainer.getChildren().add(header);
    }

    private void addDetailRow(String label, String value) {
        if (healthDetailsContainer == null) return;

        HBox row = new HBox(15);
        row.setPadding(new Insets(6, 0, 6, 0));
        row.setStyle("-fx-border-color: -t-border-light; -fx-border-width: 0 0 1 0;");

        Label labelControl = new Label(label + ":");
        labelControl.setStyle("-fx-font-weight: 600; -fx-text-fill: -t-text-secondary; -fx-min-width: 200;");

        Label valueControl = new Label(value);
        valueControl.setStyle("-fx-text-fill: -t-text-primary;");

        Region spacer = new Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

        row.getChildren().addAll(labelControl, spacer, valueControl);
        healthDetailsContainer.getChildren().add(row);
    }

    private void addComponentRow(ApplicationHealthMonitor.HealthStatus component) {
        if (healthDetailsContainer == null) return;

        HBox row = new HBox(12);
        row.setPadding(new Insets(8, 0, 8, 0));
        row.setStyle("-fx-border-color: -t-border-light; -fx-border-width: 0 0 1 0;");

        String icon = component.isHealthy() ? "✓" : component.isWarning() ? "⚠" : "✗";
        Label iconLabel = new Label(icon);
        iconLabel.setStyle("-fx-font-size: 14px; -fx-font-weight: 700; -fx-min-width: 20;");
        
        if (component.isHealthy()) {
            iconLabel.setStyle(iconLabel.getStyle() + " -fx-text-fill: -t-success;");
        } else if (component.isWarning()) {
            iconLabel.setStyle(iconLabel.getStyle() + " -fx-text-fill: -t-warning;");
        } else {
            iconLabel.setStyle(iconLabel.getStyle() + " -fx-text-fill: -t-danger;");
        }

        Label nameLabel = new Label(component.component);
        nameLabel.setStyle("-fx-font-weight: 600; -fx-text-fill: -t-text-primary; -fx-min-width: 120;");

        Label statusLbl = new Label(component.status);
        statusLbl.setStyle("-fx-font-weight: 600; -fx-text-fill: -t-text-secondary; -fx-min-width: 80;");

        Label utilLabel = new Label(component.utilizationPercent + "%");
        utilLabel.setStyle("-fx-font-weight: 500; -fx-text-fill: -t-text-muted; -fx-min-width: 60;");

        Label detailsLabel = new Label(component.details);
        detailsLabel.setStyle("-fx-text-fill: -t-text-muted; -fx-font-size: 11px;");
        detailsLabel.setWrapText(true);

        VBox detailsBox = new VBox(0);
        detailsBox.setStyle("-fx-spacing: 4;");
        detailsBox.getChildren().addAll(
            new HBox(12, nameLabel, statusLbl, utilLabel),
            detailsLabel
        );

        Region spacer = new Region();
        HBox.setHgrow(spacer, javafx.scene.layout.Priority.ALWAYS);

        row.getChildren().addAll(iconLabel, detailsBox, spacer);
        healthDetailsContainer.getChildren().add(row);
    }

    private void handleRehashCheckpoints() {
        if (!com.saitech.pos.util.SessionManager.isAdmin()) {
            AlertUtil.showError("Access Denied", "Administrator privileges are required to rehash DR checkpoints.");
            return;
        }
        if (rehashCheckpointsBtn != null) {
            rehashCheckpointsBtn.setDisable(true);
            rehashCheckpointsBtn.setText("Rehashing...");
        }
        AppExecutor.execute(() -> {
            int count = com.saitech.pos.util.DrCheckpointService.rehashAllCheckpoints(
                    com.saitech.pos.util.SessionManager.getCurrentUser() != null
                    ? com.saitech.pos.util.SessionManager.getCurrentUser().getUsername()
                    : "ADMIN");
            int remaining = com.saitech.pos.util.DrCheckpointService.verifyRecentCheckpoints(30);
            Platform.runLater(() -> {
                if (rehashCheckpointsBtn != null) {
                    rehashCheckpointsBtn.setDisable(false);
                    rehashCheckpointsBtn.setText("🔐 Rehash DR Checkpoints");
                }
                if (remaining == 0) {
                    AlertUtil.showInfo("Rehash Complete",
                            count + " checkpoint(s) re-signed successfully.\nAll DR checkpoint hashes are now clean.");
                } else {
                    AlertUtil.showError("Rehash Warning",
                            count + " checkpoint(s) rehashed, but " + remaining
                            + " mismatch(es) remain.\nThis may indicate actual financial data tampering — investigate immediately.");
                }
                refreshHealthStatus(); // Refresh health panel to show updated state
            });
        });
    }

    private void exportHealthReport() {
        try {
            // Create the report content
            StringBuilder report = new StringBuilder();
            report.append("============================================================\n");
            report.append("APPLICATION HEALTH REPORT\n");
            report.append("============================================================\n");
            report.append("Export Date: ").append(LocalDateTime.now().format(formatter)).append("\n\n");

            ApplicationHealthMonitor.ApplicationHealth health = healthMonitor.getOverallHealth();
            report.append("Overall Status: ").append(health.status).append("\n");
            report.append("Timestamp: ").append(health.timestamp).append("\n\n");

            report.append("Component Status:\n");
            for (ApplicationHealthMonitor.HealthStatus component : health.components) {
                String icon = component.isHealthy() ? "✓" : component.isWarning() ? "⚠" : "✗";
                report.append(String.format("  %s %-18s: %-10s (%d%%)  %s\n",
                    icon, component.component, component.status,
                    component.utilizationPercent, component.details));
            }

            report.append("\nQuery Performance:\n");
            ApplicationHealthMonitor.QueryPerformanceStats queryStats = healthMonitor.getQueryPerformanceStats();
            report.append(String.format("  Total Queries: %d\n", queryStats.totalQueries));
            report.append(String.format("  Slow Queries: %d (%.2f%%)\n", queryStats.slowQueries, queryStats.slowQueryPercent));
            report.append(String.format("  Avg Execution Time: %d ms\n", queryStats.avgExecutionTimeMs));

            report.append("\nCache Performance:\n");
            CacheStats cacheStats = QueryResultCache.getInstance().getStats();
            report.append(String.format("  Entries: %d\n", cacheStats.entryCount()));
            report.append(String.format("  Hit Rate: %.1f%%\n", cacheStats.hitRatePercent()));

            report.append("\nResource Audit:\n");
            ResourceAuditor.AuditReport auditReport = ResourceAuditor.getInstance().getAuditReport();
            report.append(String.format("  Open Resources: %d\n", auditReport.currentOpenResources));
            report.append(String.format("  Leak Reports: %d\n", auditReport.totalLeakReportCount));

            report.append("\nTransactions:\n");
            report.append(String.format("  Total: %d\n", health.totalTransactions));
            report.append(String.format("  Failures: %d\n", health.transactionFailures));

            report.append("============================================================\n");

            // Save to file
            // Save to file
            String reportsDir = Constants.getAppHome() + "/health_reports";
            Files.createDirectories(java.nio.file.Paths.get(reportsDir));

            String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"));
            String filename = String.format("%s/health_%s.txt", reportsDir, timestamp);

            try (FileWriter writer = new FileWriter(filename)) {
                writer.write(report.toString());
            }

            logger.info("Health report exported to: {}", filename);

            // Show success message
            AlertUtil.showInfo("Report Exported", 
                "Health report has been saved to:\n" + filename);

        } catch (IOException e) {
            logger.error("Error exporting health report", e);
            AlertUtil.showError("Export Error", 
                "Failed to export health report: " + e.getMessage());
        }
    }

    private void checkDatabaseConnection() {
        javafx.concurrent.Task<DatabaseDiagnostics> dbCheckTask = new javafx.concurrent.Task<DatabaseDiagnostics>() {
            @Override
            protected DatabaseDiagnostics call() throws Exception {
                long start = System.currentTimeMillis();
                try (java.sql.Connection conn = DatabaseUtil.getConnection()) {
                    boolean isValid = conn.isValid(2);
                    long duration = System.currentTimeMillis() - start;
                    return new DatabaseDiagnostics(
                            isValid,
                            duration,
                            DatabaseUtil.getDatabaseSize(),
                            BackupManager.getLastSuccessfulBackupTime(),
                            BackupSettings.isAutoBackupEnabled(),
                            BackupSettings.computeNextRunTime(),
                            DatabaseUtil.getActiveConnections(),
                            null);
                } catch (Exception e) {
                    logger.error("DB diagnostic failed", e);
                    return new DatabaseDiagnostics(false, -1L, 0L, null, false, null, 0, e.getMessage());
                }
            }
        };

        dbCheckTask.setOnSucceeded(e -> {
            DatabaseDiagnostics diagnostics = dbCheckTask.getValue();
            if (diagnostics.connected) {
                dbStatusLabel.setText("Connected successfully");
                dbStatusLabel.setStyle("-fx-text-fill: green;");
                diagnosticOutput.appendText("Database connection ping: " + diagnostics.pingMs + "ms\n");
                diagnosticOutput.appendText("Database size: " + formatBytes(diagnostics.databaseSizeBytes) + "\n");
                diagnosticOutput.appendText("Pool active connections: " + diagnostics.activeConnections + "\n");
                diagnosticOutput.appendText("Last successful backup: "
                        + formatBackupTimestamp(diagnostics.lastSuccessfulBackup) + "\n");
                diagnosticOutput.appendText("Next scheduled backup: "
                        + (diagnostics.nextScheduledBackup != null
                        ? diagnostics.nextScheduledBackup.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                        : "Disabled") + "\n");
                applyBackupHealth(diagnostics);
            } else {
                dbStatusLabel.setText("Connection Failed");
                dbStatusLabel.setStyle("-fx-text-fill: red;");
                backupHealthLabel.setText("Unknown");
                backupHealthLabel.setStyle("-fx-font-weight: bold; -fx-text-fill: #b91c1c;");
                diagnosticOutput.appendText("DB connection ERROR: " + diagnostics.errorMessage + "\n");
            }
        });

        AppExecutor.runTask(dbCheckTask);
    }

    @FXML
    private void handleExportLogs() {
        exportLogsBtn.setDisable(true);
        exportLogsBtn.setText("Exporting...");
        diagnosticOutput.appendText("\nStarting support bundle export...\n");

        // Capture the range selection on the FX thread BEFORE going async
        final String selectedRange = (logRangeComboBox != null && logRangeComboBox.getValue() != null)
                ? logRangeComboBox.getValue()
                : "Full Session (All Logs)";

        javafx.concurrent.Task<File> exportTask = new javafx.concurrent.Task<>() {
            @Override
            protected File call() throws Exception {
                String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
                File exportDir = resolveExportDirectory();
                if (!exportDir.exists() && !exportDir.mkdirs()) {
                    throw new IOException("Could not create export directory: " + exportDir.getAbsolutePath());
                }

                File zipFile = new File(exportDir, Constants.APP_NAME + "_Support_" + timestamp + ".zip");

                List<File> logFiles = collectAllLogFiles();

                // Build diagnostics snapshot with time-filtered logs
                String diagnosticsSnapshot = buildDiagnosticsSnapshot(logFiles, selectedRange);

                try (FileOutputStream fos = new FileOutputStream(zipFile);
                     ZipOutputStream zos = new ZipOutputStream(fos)) {
                    writeTextEntry(zos, "diagnostics.txt", diagnosticsSnapshot);
                    writeLogEntries(zos, logFiles, selectedRange);
                    writeConfigEntry(zos);
                }
                if (!FileSecurityUtil.ensureOwnerOnlyFile(zipFile)) {
                    logger.warn("Could not apply owner-only permissions to support bundle {}", zipFile.getAbsolutePath());
                }
                return zipFile;
            }
        };

        exportTask.setOnSucceeded(e -> {
            exportLogsBtn.setDisable(false);
            exportLogsBtn.setText("Export Support Bundle");
            File zip = exportTask.getValue();
            diagnosticOutput.appendText("Support bundle exported to:\n" + zip.getAbsolutePath() + "\n");
            AlertUtil.showInfo("Support Bundle Exported",
                    "Diagnostic bundle saved to:\n" + zip.getAbsolutePath()
                            + "\nPlease share this ZIP with support.");
        });

        exportTask.setOnFailed(e -> {
            exportLogsBtn.setDisable(false);
            exportLogsBtn.setText("Export Support Bundle");
            Throwable ex = exportTask.getException();
            diagnosticOutput.appendText("FAILED: " + ex.getMessage() + "\n");
            AlertUtil.showError("Export Failed", "Could not export support bundle: " + ex.getMessage());
        });

        AppExecutor.runTask(exportTask);
    }

    /** Builds a comprehensive diagnostics text from live system state (runs in background thread). */
    private String buildDiagnosticsSnapshot(List<File> logFiles, String logRange) {
        StringBuilder sb = new StringBuilder();
        DateTimeFormatter fmt = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

        sb.append("============================================================\n");
        sb.append("  CredaERP — SUPPORT DIAGNOSTICS BUNDLE\n");
        sb.append("============================================================\n");
        sb.append("Export Date   : ").append(LocalDateTime.now().format(fmt)).append("\n");
        sb.append("Log Range     : ").append(logRange).append("\n");
        sb.append("App Version   : ").append(Constants.APP_NAME).append(" ").append(Constants.APP_VERSION).append("\n");
        sb.append("OS            : ").append(System.getProperty("os.name"))
                .append(" (").append(System.getProperty("os.arch")).append(")\n");
        sb.append("Java Version  : ").append(System.getProperty("java.version")).append("\n");
        sb.append("User Home     : ").append(System.getProperty("user.home")).append("\n");
        sb.append("App Home      : ").append(Constants.getAppHome()).append("\n");
        sb.append("Working Dir   : ").append(System.getProperty("user.dir")).append("\n");

        // Memory
        Runtime rt = Runtime.getRuntime();
        long usedMb  = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024);
        long totalMb = rt.totalMemory() / (1024 * 1024);
        long maxMb   = rt.maxMemory() / (1024 * 1024);
        sb.append("\n--- Memory ---\n");
        sb.append(String.format("  Used: %d MB / Total: %d MB / Max: %d MB%n", usedMb, totalMb, maxMb));

        // Database
        sb.append("\n--- Database ---\n");
        try (java.sql.Connection conn = DatabaseUtil.getConnection()) {
            long start = System.currentTimeMillis();
            boolean valid = conn.isValid(3);
            long ping = System.currentTimeMillis() - start;
            sb.append("  Status        : ").append(valid ? "Connected" : "FAILED").append("\n");
            sb.append("  Ping          : ").append(ping).append(" ms\n");
            sb.append("  DB Size       : ").append(formatBytes(DatabaseUtil.getDatabaseSize())).append("\n");
            sb.append("  Active Conns  : ").append(DatabaseUtil.getActiveConnections()).append("\n");
        } catch (Exception ex) {
            sb.append("  Status        : ERROR — ").append(ex.getMessage()).append("\n");
        }

        // Backup
        sb.append("\n--- Backup ---\n");
        LocalDateTime lastBackup = BackupManager.getLastSuccessfulBackupTime();
        boolean autoBackup = BackupSettings.isAutoBackupEnabled();
        LocalDateTime nextBackup = BackupSettings.computeNextRunTime();
        sb.append("  Auto Backup   : ").append(autoBackup ? "Enabled" : "DISABLED").append("\n");
        sb.append("  Last Backup   : ").append(lastBackup != null ? lastBackup.format(fmt) : "Never").append("\n");
        sb.append("  Next Backup   : ").append(nextBackup != null ? nextBackup.format(fmt) : "N/A").append("\n");
        if (lastBackup != null) {
            Duration age = Duration.between(lastBackup, LocalDateTime.now());
            sb.append("  Backup Age    : ").append(formatDuration(age)).append("\n");
            if (age.compareTo(BACKUP_WARNING_THRESHOLD) > 0) {
                sb.append("  WARNING       : Last backup is older than 24 hours!\n");
            }
        }

        // Application Health
        try {
            sb.append("\n--- Application Health ---\n");
            ApplicationHealthMonitor.ApplicationHealth health = healthMonitor.getOverallHealth();
            sb.append("  Overall       : ").append(health.status).append("\n");
            sb.append("  Transactions  : ").append(health.totalTransactions)
                    .append(" total, ").append(health.transactionFailures).append(" failures\n");
            sb.append("  Components:\n");
            for (ApplicationHealthMonitor.HealthStatus c : health.components) {
                String icon = c.isHealthy() ? "OK" : c.isWarning() ? "WARN" : "FAIL";
                sb.append(String.format("    [%-4s] %-20s %-10s (%d%%) %s%n",
                        icon, c.component, c.status, c.utilizationPercent, c.details));
            }

            ApplicationHealthMonitor.QueryPerformanceStats qs = healthMonitor.getQueryPerformanceStats();
            sb.append("\n--- Query Performance ---\n");
            sb.append("  Total Queries : ").append(qs.totalQueries).append("\n");
            sb.append(String.format("  Slow Queries  : %d (%.2f%%)%n", qs.slowQueries, qs.slowQueryPercent));
            sb.append("  Avg Exec Time : ").append(qs.avgExecutionTimeMs).append(" ms\n");

            CacheStats cs = QueryResultCache.getInstance().getStats();
            sb.append("\n--- Cache ---\n");
            sb.append("  Entries       : ").append(cs.entryCount()).append("\n");
            sb.append(String.format("  Hit Rate      : %.1f%%%n", cs.hitRatePercent()));
            sb.append("  Total Accesses: ").append(cs.totalAccesses()).append("\n");
        } catch (Exception ex) {
            sb.append("  Health check error: ").append(ex.getMessage()).append("\n");
        }

        // Log file index
        sb.append("\n--- Log Files Found (").append(logFiles.size()).append(") ---\n");
        if (logFiles.isEmpty()) {
            sb.append("  No log files found in standard locations.\n");
        } else {
            for (File f : logFiles) {
                sb.append("  ").append(f.getAbsolutePath())
                        .append(" (").append(formatBytes(f.length())).append(")\n");
            }
        }

        // Filtered tail of each log file
        for (File logFile : logFiles) {
            sb.append("\n============================================================\n");
            sb.append("  LOG: ").append(logFile.getName())
              .append(" [").append(logRange).append("]\n");
            sb.append("============================================================\n");
            try {
                List<String> allLines = Files.readAllLines(logFile.toPath(), StandardCharsets.UTF_8);
                List<String> filtered = filterLogLines(allLines, logRange);
                if (filtered.size() < allLines.size()) {
                    sb.append("  [Showing ").append(filtered.size())
                      .append(" of ").append(allLines.size()).append(" lines for range: ").append(logRange).append("]\n\n");
                }
                for (String line : filtered) {
                    sb.append(line).append("\n");
                }
            } catch (Exception ex) {
                sb.append("  Could not read log file: ").append(ex.getMessage()).append("\n");
            }
        }

        sb.append("\n============================================================\n");
        sb.append("  END OF DIAGNOSTICS BUNDLE\n");
        sb.append("============================================================\n");

        return sb.toString();
    }

    /**
     * Filters log lines to only those within the chosen time window.
     * Lines that cannot be timestamp-parsed (continuation lines, stack traces)
     * are always included so diagnostic context is preserved.
     */
    private List<String> filterLogLines(List<String> lines, String range) {
        if ("Full Session (All Logs)".equals(range)) {
            return lines;
        }
        LocalDateTime cutoff = switch (range) {
            case "Last 15 Minutes" -> LocalDateTime.now().minusMinutes(15);
            case "Last 1 Hour"     -> LocalDateTime.now().minusHours(1);
            case "Today"           -> LocalDate.now().atStartOfDay();
            default                -> null;
        };
        if (cutoff == null) return lines;

        List<String> result = new ArrayList<>();
        boolean lastLineIncluded = false;
        for (String line : lines) {
            LocalDateTime ts = parseLogTimestamp(line);
            if (ts == null) {
                // Continuation line (stack trace etc.) — include if previous line was included
                if (lastLineIncluded) result.add(line);
            } else if (!ts.isBefore(cutoff)) {
                result.add(line);
                lastLineIncluded = true;
            } else {
                lastLineIncluded = false;
            }
        }
        return result;
    }

    /**
     * Tries to parse the leading timestamp from a log line.
     * Supports common Logback/Log4j patterns: "yyyy-MM-dd HH:mm:ss" and "yyyy-MM-dd HH:mm:ss.SSS".
     * Returns null if the line does not start with a recognisable timestamp.
     */
    private static final DateTimeFormatter LOG_TS_LONG  = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss.SSS");
    private static final DateTimeFormatter LOG_TS_SHORT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private LocalDateTime parseLogTimestamp(String line) {
        if (line == null || line.length() < 19) return null;
        String prefix23 = line.length() >= 23 ? line.substring(0, 23) : null;
        String prefix19 = line.substring(0, 19);
        if (prefix23 != null) {
            try { return LocalDateTime.parse(prefix23, LOG_TS_LONG);  } catch (DateTimeParseException ignored) {}
        }
        try { return LocalDateTime.parse(prefix19, LOG_TS_SHORT); } catch (DateTimeParseException ignored) {}
        return null;
    }


    private List<File> collectAllLogFiles() {
        List<File> allLogs = new ArrayList<>();
        
        // 1. Check for 'logs' directory in working dir and app home
        List<File> logDirs = List.of(
            new File("logs"),
            new File(Constants.getAppHome(), "logs")
        );

        for (File dir : logDirs) {
            if (dir.exists() && dir.isDirectory()) {
                File[] files = dir.listFiles((d, name) -> 
                    name.endsWith(".log") || name.matches(".*\\.log\\.\\d+") || name.endsWith(".txt")
                );
                if (files != null) {
                    allLogs.addAll(Arrays.asList(files));
                }
            }
        }

        // 2. Check for individual log files in working dir and app home
        List<File> possibleRoots = List.of(
            new File("."),
            new File(Constants.getAppHome())
        );

        for (File root : possibleRoots) {
            if (root.exists() && root.isDirectory()) {
                File[] files = root.listFiles((d, name) -> 
                    name.equals("pos-application.log") || name.equals("app.log") || name.equals("out.log")
                );
                if (files != null) {
                    allLogs.addAll(Arrays.asList(files));
                }
            }
        }

        // De-duplicate by absolute path
        return allLogs.stream()
            .filter(f -> f.exists() && f.isFile())
            .collect(java.util.stream.Collectors.toMap(
                File::getAbsolutePath,
                f -> f,
                (f1, f2) -> f1
            ))
            .values().stream()
            .sorted(Comparator.comparing(File::getName))
            .toList();
    }

    private void writeLogEntries(ZipOutputStream zos, List<File> logFiles, String logRange) throws IOException {
        if (logFiles.isEmpty()) {
            writeTextEntry(zos, "logs/README.txt", "No log files were found in the standard locations.");
            return;
        }

        Set<String> usedEntryNames = new HashSet<>();
        for (File file : logFiles) {
            // Ensure unique zip entry name
            String entryName = "logs/" + file.getName();
            if (!usedEntryNames.add(entryName)) {
                // Name collision — prefix with parent folder name to differentiate
                entryName = "logs/" + file.getParentFile().getName() + "_" + file.getName();
            }
            usedEntryNames.add(entryName);

            // Filter lines according to the selected range before zipping
            try {
                List<String> allLines = Files.readAllLines(file.toPath(), StandardCharsets.UTF_8);
                List<String> filtered = filterLogLines(allLines, logRange);
                String content = String.join(System.lineSeparator(), filtered);
                writeTextEntry(zos, entryName, content);
            } catch (Exception e) {
                // Fall back to raw copy if filtering fails
                ZipEntry zipEntry = new ZipEntry(entryName);
                zos.putNextEntry(zipEntry);
                byte[] buf = new byte[ZIP_BUFFER_SIZE];
                try (FileInputStream fis = new FileInputStream(file)) {
                    int length;
                    while ((length = fis.read(buf)) != -1) zos.write(buf, 0, length);
                }
                zos.closeEntry();
            }
        }
    }

    private void writeConfigEntry(ZipOutputStream zos) throws IOException {
        File externalConfig = new File(System.getProperty("user.home") + File.separator
                + Constants.APP_NAME + File.separator + "config.properties");
        if (!externalConfig.exists() || !externalConfig.isFile()) {
            writeTextEntry(zos, "config/README.txt", "No external config.properties file was found.");
            return;
        }

        List<String> sanitizedLines = new ArrayList<>();
        for (String line : Files.readAllLines(externalConfig.toPath(), StandardCharsets.UTF_8)) {
            sanitizedLines.add(maskSensitiveConfigLine(line));
        }
        writeTextEntry(zos, "config/config.properties", String.join(System.lineSeparator(), sanitizedLines));
    }

    private File resolveExportDirectory() {
        File homeDir = new File(System.getProperty("user.home"));
        File desktopDir = new File(homeDir, "Desktop");
        if (desktopDir.exists() && desktopDir.isDirectory() && desktopDir.canWrite()) {
            return desktopDir;
        }

        File documentsDir = new File(homeDir, "Documents");
        if (documentsDir.exists() && documentsDir.isDirectory() && documentsDir.canWrite()) {
            return documentsDir;
        }

        return homeDir;
    }

    private void writeTextEntry(ZipOutputStream zos, String entryName, String contents) throws IOException {
        ZipEntry zipEntry = new ZipEntry(entryName);
        zos.putNextEntry(zipEntry);
        byte[] bytes = (contents != null ? contents : "").getBytes(StandardCharsets.UTF_8);
        zos.write(bytes);
        zos.closeEntry();
    }

    private String formatBytes(long bytes) {
        if (bytes <= 0) {
            return "0 B";
        }
        String[] units = {"B", "KB", "MB", "GB", "TB"};
        double value = bytes;
        int unitIndex = 0;
        while (value >= 1024 && unitIndex < units.length - 1) {
            value /= 1024.0;
            unitIndex++;
        }
        return String.format("%.2f %s", value, units[unitIndex]);
    }

    private void applyBackupHealth(DatabaseDiagnostics diagnostics) {
        String backupMessage;
        String style;

        if (!diagnostics.autoBackupEnabled) {
            backupMessage = "Auto backup disabled";
            style = "-fx-font-weight: bold; -fx-text-fill: #b91c1c;";
            diagnosticOutput.appendText("WARNING: Automatic backup is disabled.\n");
        } else if (diagnostics.lastSuccessfulBackup == null) {
            backupMessage = "No successful backup yet";
            style = "-fx-font-weight: bold; -fx-text-fill: #b45309;";
            diagnosticOutput.appendText("WARNING: No successful backup has been recorded yet.\n");
        } else {
            Duration sinceLastBackup = Duration.between(diagnostics.lastSuccessfulBackup, LocalDateTime.now());
            if (sinceLastBackup.compareTo(BACKUP_WARNING_THRESHOLD) > 0) {
                backupMessage = "Warning • last success " + formatBackupTimestamp(diagnostics.lastSuccessfulBackup);
                style = "-fx-font-weight: bold; -fx-text-fill: #b91c1c;";
                diagnosticOutput.appendText("WARNING: Last successful backup is older than 24 hours ("
                        + formatDuration(sinceLastBackup) + " ago).\n");
            } else {
                backupMessage = "Healthy • last success " + formatBackupTimestamp(diagnostics.lastSuccessfulBackup);
                style = "-fx-font-weight: bold; -fx-text-fill: green;";
            }
        }

        backupHealthLabel.setText(backupMessage);
        backupHealthLabel.setStyle(style);
    }

    private String formatBackupTimestamp(LocalDateTime timestamp) {
        if (timestamp == null) {
            return "Not available";
        }
        return timestamp.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
    }

    private String formatDuration(Duration duration) {
        long totalHours = Math.max(0L, duration.toHours());
        long days = totalHours / 24;
        long hours = totalHours % 24;
        if (days > 0) {
            return days + "d " + hours + "h";
        }
        return totalHours + "h";
    }

    private String maskSensitiveConfigLine(String line) {
        if (line == null) {
            return "";
        }
        int separatorIndex = line.indexOf('=');
        if (separatorIndex < 0) {
            return line;
        }
        String key = line.substring(0, separatorIndex).trim().toLowerCase();
        if (key.contains("password")
                || key.contains("secret")
                || key.contains("token")
                || key.contains("apikey")
                || key.contains("api_key")
                || key.contains("privatekey")
                || key.contains("private_key")
                || key.contains("licensekey")
                || key.contains("license_key")
                || key.contains("merchant")
                || key.contains("terminal")
                || key.contains("salt")
                || "db.user".equals(key)
                || "ped_config".equals(key)) {
            return line.substring(0, separatorIndex + 1) + "****";
        }
        return line;
    }

    private static final class DatabaseDiagnostics {
        private final boolean connected;
        private final long pingMs;
        private final long databaseSizeBytes;
        private final LocalDateTime lastSuccessfulBackup;
        private final boolean autoBackupEnabled;
        private final LocalDateTime nextScheduledBackup;
        private final int activeConnections;
        private final String errorMessage;

        private DatabaseDiagnostics(boolean connected, long pingMs, long databaseSizeBytes,
                                    LocalDateTime lastSuccessfulBackup, boolean autoBackupEnabled,
                                    LocalDateTime nextScheduledBackup, int activeConnections, String errorMessage) {
            this.connected = connected;
            this.pingMs = pingMs;
            this.databaseSizeBytes = databaseSizeBytes;
            this.lastSuccessfulBackup = lastSuccessfulBackup;
            this.autoBackupEnabled = autoBackupEnabled;
            this.nextScheduledBackup = nextScheduledBackup;
            this.activeConnections = activeConnections;
            this.errorMessage = errorMessage;
        }
    }
}
