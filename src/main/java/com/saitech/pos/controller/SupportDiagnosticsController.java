package com.saitech.pos.controller;

import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.Constants;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.net.URL;
import java.sql.Connection;
import java.sql.DriverManager;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ResourceBundle;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

public class SupportDiagnosticsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(SupportDiagnosticsController.class);

    @FXML private Label appVersionLabel;
    @FXML private Label osVersionLabel;
    @FXML private Label dbStatusLabel;
    @FXML private Label javaVersionLabel;
    @FXML private Button exportLogsBtn;
    @FXML private TextArea diagnosticOutput;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        loadSystemDiagnostics();
    }

    private void loadSystemDiagnostics() {
        appVersionLabel.setText("Version 2.1.0-PRO");
        osVersionLabel.setText(System.getProperty("os.name") + " (" + System.getProperty("os.arch") + ")");
        javaVersionLabel.setText("Java " + System.getProperty("java.version"));
        
        diagnosticOutput.appendText("Starting system diagnostics...\n");
        checkDatabaseConnection();
    }

    private void checkDatabaseConnection() {
        javafx.concurrent.Task<Boolean> dbCheckTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() throws Exception {
                long start = System.currentTimeMillis();
                try (Connection conn = DriverManager.getConnection(Constants.DB_URL, Constants.DB_USER, Constants.DB_PASSWORD)) {
                    boolean isValid = conn.isValid(2);
                    long duration = System.currentTimeMillis() - start;
                    Platform.runLater(() -> diagnosticOutput.appendText("Database connection ping: " + duration + "ms\n"));
                    return isValid;
                } catch (Exception e) {
                    logger.error("DB diagnostic failed", e);
                    Platform.runLater(() -> diagnosticOutput.appendText("DB connection ERROR: " + e.getMessage() + "\n"));
                    return false;
                }
            }
        };

        dbCheckTask.setOnSucceeded(e -> {
            boolean isConnected = dbCheckTask.getValue();
            if (isConnected) {
                dbStatusLabel.setText("Connected successfully");
                dbStatusLabel.setStyle("-fx-text-fill: green;");
            } else {
                dbStatusLabel.setText("Connection Failed");
                dbStatusLabel.setStyle("-fx-text-fill: red;");
            }
        });

        AppExecutor.runTask(dbCheckTask);
    }

    @FXML
    private void handleExportLogs() {
        exportLogsBtn.setDisable(true);
        exportLogsBtn.setText("Exporting...");
        diagnosticOutput.appendText("\nStarting log export...\n");

        javafx.concurrent.Task<File> exportTask = new javafx.concurrent.Task<>() {
            @Override
            protected File call() throws Exception {
                String timestamp = new SimpleDateFormat("yyyyMMdd_HHmmss").format(new Date());
                String desktopPath = System.getProperty("user.home") + File.separator + "Desktop";
                File zipFile = new File(desktopPath, "ArogyaPOS_Logs_" + timestamp + ".zip");
                
                File logDir = new File("logs");
                if (!logDir.exists() || !logDir.isDirectory()) {
                    throw new Exception("Log directory not found at " + logDir.getAbsolutePath());
                }

                try (FileOutputStream fos = new FileOutputStream(zipFile);
                     ZipOutputStream zos = new ZipOutputStream(fos)) {
                    
                    File[] logs = logDir.listFiles((dir, name) -> name.endsWith(".log") || name.contains("app.log"));
                    if (logs != null && logs.length > 0) {
                        for (File file : logs) {
                            ZipEntry zipEntry = new ZipEntry(file.getName());
                            zos.putNextEntry(zipEntry);
                            try (FileInputStream fis = new FileInputStream(file)) {
                                byte[] bytes = new byte[1024];
                                int length;
                                while ((length = fis.read(bytes)) >= 0) {
                                    zos.write(bytes, 0, length);
                                }
                            }
                            zos.closeEntry();
                        }
                    } else {
                        throw new Exception("No log files found in the logs directory.");
                    }
                }
                return zipFile;
            }
        };

        exportTask.setOnSucceeded(e -> {
            exportLogsBtn.setDisable(false);
            exportLogsBtn.setText("Export Logs to Desktop");
            File zip = exportTask.getValue();
            diagnosticOutput.appendText("Logs successfully exported to: \n" + zip.getAbsolutePath() + "\n");
            AlertUtil.showInfo("Logs Exported", "Diagnostic logs have been saved to your Desktop:\n" + zip.getName() + "\nPlease email this to support.");
        });

        exportTask.setOnFailed(e -> {
            exportLogsBtn.setDisable(false);
            exportLogsBtn.setText("Export Logs to Desktop");
            Throwable ex = exportTask.getException();
            diagnosticOutput.appendText("FAILED: " + ex.getMessage() + "\n");
            AlertUtil.showError("Export Failed", "Could not export logs: " + ex.getMessage());
        });

        AppExecutor.runTask(exportTask);
    }
}
