package com.saitech.pos.controller;

import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.FileSecurityUtil;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.ResourceBundle;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class SupportDiagnosticsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(SupportDiagnosticsController.class);
    private static final int ZIP_BUFFER_SIZE = 8192;
    private static final Duration BACKUP_WARNING_THRESHOLD = Duration.ofHours(24);

    @FXML private Label appVersionLabel;
    @FXML private Label osVersionLabel;
    @FXML private Label dbStatusLabel;
    @FXML private Label backupHealthLabel;
    @FXML private Label javaVersionLabel;
    @FXML private Button exportLogsBtn;
    @FXML private TextArea diagnosticOutput;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadSystemDiagnostics();
    }

    private void loadSystemDiagnostics() {
        appVersionLabel.setText(Constants.APP_NAME + " " + Constants.APP_VERSION);
        osVersionLabel.setText(System.getProperty("os.name") + " (" + System.getProperty("os.arch") + ")");
        javaVersionLabel.setText("Java " + System.getProperty("java.version"));

        diagnosticOutput.setText("Starting system diagnostics...\n");
        checkDatabaseConnection();
    }

    private void checkDatabaseConnection() {
        javafx.concurrent.Task<DatabaseDiagnostics> dbCheckTask = new javafx.concurrent.Task<>() {
            @Override
            protected DatabaseDiagnostics call() {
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

        final String diagnosticsSnapshot = diagnosticOutput.getText();

        javafx.concurrent.Task<File> exportTask = new javafx.concurrent.Task<>() {
            @Override
            protected File call() throws Exception {
                String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
                File exportDir = resolveExportDirectory();
                if (!exportDir.exists() && !exportDir.mkdirs()) {
                    throw new IOException("Could not create export directory: " + exportDir.getAbsolutePath());
                }

                File zipFile = new File(exportDir, Constants.APP_NAME + "_Support_" + timestamp + ".zip");
                File logDir = new File("logs");

                try (FileOutputStream fos = new FileOutputStream(zipFile);
                     ZipOutputStream zos = new ZipOutputStream(fos)) {
                    writeTextEntry(zos, "diagnostics.txt", diagnosticsSnapshot);
                    writeLogEntries(zos, logDir);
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

    private void writeLogEntries(ZipOutputStream zos, File logDir) throws IOException {
        if (!logDir.exists() || !logDir.isDirectory()) {
            writeTextEntry(zos, "logs/README.txt",
                    "Application log directory was not found at " + logDir.getAbsolutePath());
            return;
        }

        File[] logs = logDir.listFiles((dir, name) ->
                name.endsWith(".log") || name.matches(".*\\.log\\.\\d+") || name.endsWith(".txt"));
        if (logs == null || logs.length == 0) {
            writeTextEntry(zos, "logs/README.txt",
                    "No log files were found in " + logDir.getAbsolutePath());
            return;
        }

        Arrays.sort(logs, Comparator.comparing(File::getName));
        byte[] bytes = new byte[ZIP_BUFFER_SIZE];
        for (File file : logs) {
            ZipEntry zipEntry = new ZipEntry("logs/" + file.getName());
            zos.putNextEntry(zipEntry);
            try (FileInputStream fis = new FileInputStream(file)) {
                int length;
                while ((length = fis.read(bytes)) != -1) {
                    zos.write(bytes, 0, length);
                }
            }
            zos.closeEntry();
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
