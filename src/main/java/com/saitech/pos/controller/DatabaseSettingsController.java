package com.saitech.pos.controller;

import com.saitech.pos.App;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.DatabaseUtil;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TextField;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.URL;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

public class DatabaseSettingsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseSettingsController.class);
    private final AtomicLong dbInfoRequestVersion = new AtomicLong();

    @FXML
    private TextField backupPathField;
    @FXML
    private ComboBox<String> backupScheduleCombo;
    @FXML
    private Spinner<Integer> backupTimeHourSpinner;
    @FXML
    private Spinner<Integer> backupTimeMinuteSpinner;
    @FXML
    private CheckBox autoBackupCheck;
    @FXML
    private CheckBox backupOnExitCheck;
    @FXML
    private Label lastBackupLabel;
    @FXML
    private Label dbSizeLabel;
    @FXML
    private Label nextBackupLabel;
    @FXML
    private ProgressIndicator backupProgress;


    @FXML
    private Button backupNowButton;
    @FXML
    private Button restoreButton;
    @FXML
    private Button saveBtn;
    @FXML
    private Button browseBackupBtn;
    @FXML
    private Button closeBtn;

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.DATABASE_SETTINGS, rootPane)) return;
        setupBackupSchedule();
        loadSettings();
        updateDatabaseInfo();
        backupProgress.setVisible(false);
        autoBackupCheck.selectedProperty().addListener((obs, oldVal, newVal) -> updateScheduleControls());
        backupScheduleCombo.valueProperty().addListener((obs, oldVal, newVal) -> updateScheduleControls());
        backupTimeHourSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updateNextBackupPreview());
        backupTimeMinuteSpinner.valueProperty().addListener((obs, oldVal, newVal) -> updateNextBackupPreview());
    }

    private void setupBackupSchedule() {
        backupScheduleCombo.setItems(javafx.collections.FXCollections.observableArrayList(
                "Daily", "Weekly", "Monthly", "Never"
        ));
        backupScheduleCombo.setValue("Daily");

        SpinnerValueFactory<Integer> hourFactory =
                new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 23, 2);
        backupTimeHourSpinner.setValueFactory(hourFactory);

        SpinnerValueFactory<Integer> minuteFactory =
                new SpinnerValueFactory.IntegerSpinnerValueFactory(0, 59, 0);
        backupTimeMinuteSpinner.setValueFactory(minuteFactory);
    }

    private void loadSettings() {
        backupPathField.setText(BackupSettings.getBackupDirectory());
        autoBackupCheck.setSelected(BackupSettings.isAutoBackupEnabled());
        backupScheduleCombo.setValue(BackupSettings.getBackupSchedule());
        backupTimeHourSpinner.getValueFactory().setValue(BackupSettings.getBackupHour());
        backupTimeMinuteSpinner.getValueFactory().setValue(BackupSettings.getBackupMinute());
        backupOnExitCheck.setSelected(BackupSettings.isBackupOnExitEnabled());
        updateScheduleControls();
    }

    private void updateScheduleControls() {
        boolean scheduleEnabled = autoBackupCheck.isSelected() && !"Never".equals(backupScheduleCombo.getValue());
        backupScheduleCombo.setDisable(!autoBackupCheck.isSelected());
        backupTimeHourSpinner.setDisable(!scheduleEnabled);
        backupTimeMinuteSpinner.setDisable(!scheduleEnabled);
        updateNextBackupPreview();
    }

    private void updateDatabaseInfo() {
        long requestVersion = dbInfoRequestVersion.incrementAndGet();
        dbSizeLabel.setText("Loading...");
        lastBackupLabel.setText("Loading...");

        record DatabaseInfo(long size, String lastBackup) {}

        javafx.concurrent.Task<DatabaseInfo> infoTask = new javafx.concurrent.Task<>() {
            @Override
            protected DatabaseInfo call() {
                return new DatabaseInfo(
                        DatabaseUtil.getDatabaseSize(),
                        formatBackupTimestamp(BackupManager.getLastSuccessfulBackupTime()));
            }

            @Override
            protected void succeeded() {
                if (requestVersion != dbInfoRequestVersion.get()) {
                    return;
                }
                DatabaseInfo info = getValue();
                dbSizeLabel.setText(formatFileSize(info.size()));
                lastBackupLabel.setText(info.lastBackup() != null ? info.lastBackup() : "Never");
            }

            @Override
            protected void failed() {
                if (requestVersion != dbInfoRequestVersion.get()) {
                    return;
                }
                logger.error("Error updating database info in DatabaseSettingsController", getException());
                dbSizeLabel.setText("Unknown");
                lastBackupLabel.setText("Never");
            }
        };
        AppExecutor.runTask(infoTask);
    }

    private void updateNextBackupPreview() {
        if (nextBackupLabel == null) {
            return;
        }
        if (!autoBackupCheck.isSelected() || "Never".equals(backupScheduleCombo.getValue())) {
            nextBackupLabel.setText("Disabled");
            return;
        }

        java.time.LocalDateTime nextRun = computeNextBackupPreviewTime();
        nextBackupLabel.setText(nextRun.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                + " (" + backupScheduleCombo.getValue() + ")");
    }

    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String pre = "KMGTPE".charAt(exp-1) + "";
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), pre);
    }

    private String formatBackupTimestamp(java.time.LocalDateTime timestamp) {
        if (timestamp == null) {
            return "Never";
        }
        return timestamp.format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"));
    }

    private java.time.LocalDateTime computeNextBackupPreviewTime() {
        java.time.LocalDateTime now = java.time.LocalDateTime.now();
        java.time.LocalDateTime nextRun = now.withHour(backupTimeHourSpinner.getValue())
                .withMinute(backupTimeMinuteSpinner.getValue())
                .withSecond(0)
                .withNano(0);

        if (!nextRun.isAfter(now)) {
            nextRun = switch (backupScheduleCombo.getValue()) {
                case "Weekly" -> nextRun.plusWeeks(1);
                case "Monthly" -> nextRun.plusMonths(1);
                default -> nextRun.plusDays(1);
            };
        }

        return nextRun;
    }

    @FXML
    private void handleBrowseBackupPath() {
        DirectoryChooser directoryChooser = new DirectoryChooser();
        directoryChooser.setTitle("Select Backup Directory");
        File selectedDir = directoryChooser.showDialog(backupPathField.getScene().getWindow());
        if (selectedDir != null) {
            backupPathField.setText(selectedDir.getAbsolutePath());
        }
    }

    @FXML
    private void handleBackupNow() {
        String backupPath = backupPathField.getText() != null ? backupPathField.getText().trim() : "";
        if (backupPath.isEmpty()) {
            showAlert("Validation Error", "Please choose a backup directory first.");
            return;
        }

        File backupDir = new File(backupPath);
        if (!backupDir.exists() && !backupDir.mkdirs()) {
            showAlert("Validation Error", "Could not create the selected backup directory.");
            return;
        }

        BackupSettings.setBackupDirectory(backupPath);
        setOperationBusy(true);

        javafx.concurrent.Task<String> backupTask = new javafx.concurrent.Task<>() {
            @Override
            protected String call() {
                return BackupManager.performBackup();
            }

            @Override
            protected void succeeded() {
                setOperationBusy(false);
                String backupFile = getValue();
                if (backupFile != null) {
                    updateDatabaseInfo();
                    updateNextBackupPreview();
                    showAlert("Success", "Backup created successfully.\n" + backupFile);
                } else {
                    showAlert("Error", "Backup failed. Please check PostgreSQL tools and database configuration.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error during manual backup process", getException());
                setOperationBusy(false);
                showAlert("Error", "Backup failed: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(backupTask);
    }

    @FXML
    private void handleRestore() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select Backup File to Restore");
        fileChooser.getExtensionFilters().add(
                new FileChooser.ExtensionFilter("PostgreSQL Backup Files", "*.backup", "*.dump", "*.sql")
        );

        File selectedFile = fileChooser.showOpenDialog(backupPathField.getScene().getWindow());
        if (selectedFile != null) {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Confirm Restore");
            confirm.setHeaderText("Restore Database");
            confirm.setContentText("This will overwrite the current database. All unsaved data will be lost. Continue?");

            if (confirm.showAndWait().orElse(ButtonType.CANCEL) == ButtonType.OK) {
                performRestore(selectedFile);
            }
        }
    }

    private void performRestore(File backupFile) {
        setOperationBusy(true);

        javafx.concurrent.Task<Boolean> restoreTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                return BackupManager.restoreBackup(backupFile.getAbsolutePath());
            }

            @Override
            protected void succeeded() {
                setOperationBusy(false);
                if (Boolean.TRUE.equals(getValue())) {
                    updateDatabaseInfo();
                    showAlert("Success", "Database restored successfully.\n\n⚠ IMPORTANT: Please restart the application now.\n\nThe app must restart to apply any schema migrations from the backup. Using the app without restarting may cause errors in GST returns, reports, and other features.");
                } else {
                    showAlert("Error", "Restore failed. Check application logs for the exact pg_restore error.\n\nCommon causes:\n• Backup file created by a newer PostgreSQL version\n• Backup file is corrupt or incomplete\n• Database is currently in use by other connections");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error during database restore process", getException());
                setOperationBusy(false);
                showAlert("Error", "Restore failed: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(restoreTask);
    }

    @FXML
    private void handleSave() {
        String backupPath = backupPathField.getText() != null ? backupPathField.getText().trim() : "";
        if (backupPath.isEmpty()) {
            showAlert("Validation Error", "Backup directory is required.");
            return;
        }

        File backupDir = new File(backupPath);
        if (!backupDir.exists() && !backupDir.mkdirs()) {
            showAlert("Validation Error", "Could not create the selected backup directory.");
            return;
        }

        BackupSettings.setBackupDirectory(backupPath);
        BackupSettings.setAutoBackupEnabled(autoBackupCheck.isSelected());
        BackupSettings.setBackupSchedule(backupScheduleCombo.getValue());
        BackupSettings.setBackupHour(backupTimeHourSpinner.getValue());
        BackupSettings.setBackupMinute(backupTimeMinuteSpinner.getValue());
        BackupSettings.setBackupOnExitEnabled(backupOnExitCheck.isSelected());

        App.refreshBackupSchedulerConfig();
        updateNextBackupPreview();
        showAlert("Success", "Backup settings saved successfully.");
    }

    @FXML
    private void handleClose() {
        ((Stage) backupPathField.getScene().getWindow()).close();
    }

    @FXML
    private void handleExportInventory() {
        exportData("inventory", "Export Inventory (Item Master & Closing Stock)", file -> {
            com.saitech.pos.util.MigrationExporter.exportInventory(file);
        });
    }

    @FXML
    private void handleExportCustomers() {
        exportData("customers", "Export Customer Balances", file -> {
            com.saitech.pos.util.MigrationExporter.exportCustomers(file);
        });
    }

    @FXML
    private void handleExportVendors() {
        exportData("vendors", "Export Vendor Balances", file -> {
            com.saitech.pos.util.MigrationExporter.exportVendors(file);
        });
    }

    private void exportData(String prefix, String title, ExporterAction action) {
        javafx.stage.FileChooser fileChooser = new javafx.stage.FileChooser();
        fileChooser.setTitle(title);
        fileChooser.setInitialFileName("export_" + prefix + "_" + System.currentTimeMillis() + ".csv");
        fileChooser.getExtensionFilters().add(new javafx.stage.FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File file = fileChooser.showSaveDialog(backupPathField.getScene().getWindow());

        if (file != null) {
            setOperationBusy(true);
            javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() throws Exception {
                    action.export(file);
                    return null;
                }

                @Override
                protected void succeeded() {
                    setOperationBusy(false);
                    showAlert("Export Successful", "Data exported successfully to:\n" + file.getAbsolutePath());
                }

                @Override
                protected void failed() {
                    setOperationBusy(false);
                    logger.error("Error exporting data", getException());
                    showAlert("Export Failed", "Error exporting data: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(exportTask);
        }
    }

    @FunctionalInterface
    private interface ExporterAction {
        void export(File file) throws Exception;
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);
            alert.showAndWait();
        });
    }

    private void setOperationBusy(boolean busy) {
        if (backupProgress != null) backupProgress.setVisible(busy);
        if (backupPathField != null) backupPathField.setDisable(busy);
        if (backupScheduleCombo != null) backupScheduleCombo.setDisable(busy || !autoBackupCheck.isSelected());
        if (backupTimeHourSpinner != null) backupTimeHourSpinner.setDisable(busy || !autoBackupCheck.isSelected() || "Never".equals(backupScheduleCombo.getValue()));
        if (backupTimeMinuteSpinner != null) backupTimeMinuteSpinner.setDisable(busy || !autoBackupCheck.isSelected() || "Never".equals(backupScheduleCombo.getValue()));
        if (autoBackupCheck != null) autoBackupCheck.setDisable(busy);
        if (backupOnExitCheck != null) backupOnExitCheck.setDisable(busy);
        if (backupNowButton != null) backupNowButton.setDisable(busy);
        if (restoreButton != null) restoreButton.setDisable(busy);
        if (saveBtn != null) saveBtn.setDisable(busy);
        if (browseBackupBtn != null) browseBackupBtn.setDisable(busy);
        if (closeBtn != null) closeBtn.setDisable(busy);
    }
}
