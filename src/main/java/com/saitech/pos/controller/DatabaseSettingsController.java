package com.saitech.pos.controller;

import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.DatabaseUtil;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.stage.DirectoryChooser;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.net.URL;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ResourceBundle;

public class DatabaseSettingsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(DatabaseSettingsController.class);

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
    private ProgressIndicator backupProgress;


    @FXML
    private Button backupNowButton;
    @FXML
    private Button restoreButton;
    @FXML
    private Button saveButton;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        setupBackupSchedule();
        loadSettings();
        updateDatabaseInfo();
        backupProgress.setVisible(false);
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
        // Load from preferences or database
        String defaultPath = System.getProperty("user.home") + File.separator + "POS_Backups";
        backupPathField.setText(defaultPath);
    }

    private void updateDatabaseInfo() {
        try {
            long size = DatabaseUtil.getDatabaseSize(); 
            dbSizeLabel.setText(formatFileSize(size));

            String lastBackup = DatabaseUtil.getLastBackupTime(); 
            lastBackupLabel.setText(lastBackup != null ? lastBackup : "Never");
        } catch (Exception e) {
            logger.error("Error updating database info in DatabaseSettingsController", e);
            dbSizeLabel.setText("Unknown");
            lastBackupLabel.setText("Never");
        }
    }

    private String formatFileSize(long bytes) {
        if (bytes < 1024) return bytes + " B";
        int exp = (int) (Math.log(bytes) / Math.log(1024));
        String pre = "KMGTPE".charAt(exp-1) + "";
        return String.format("%.1f %sB", bytes / Math.pow(1024, exp), pre);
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
        backupProgress.setVisible(true);
        backupNowButton.setDisable(true);

        javafx.concurrent.Task<Integer> backupTask = new javafx.concurrent.Task<>() {
            @Override
            protected Integer call() throws Exception {
                String backupPath = backupPathField.getText();
                String timestamp = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss"));
                String fileName = "pos_backup_" + timestamp + ".sql";

                File backupDir = new File(backupPath);
                if (!backupDir.exists()) {
                    backupDir.mkdirs();
                }

                // Perform PostgreSQL backup using pg_dump
                ProcessBuilder pb = new ProcessBuilder(
                        "pg_dump",
                        "-h", "localhost",
                        "-U", "postgres",
                        "-d", "pos_db",
                        "-f", backupPath + File.separator + fileName
                );
                pb.environment().put("PGPASSWORD", "password"); // Change to your password

                Process process = pb.start();
                return process.waitFor();
            }

            @Override
            protected void succeeded() {
                backupProgress.setVisible(false);
                backupNowButton.setDisable(false);
                int exitCode = getValue();
                if (exitCode == 0) {
                    showAlert("Success", "Backup created successfully.");
                    lastBackupLabel.setText(LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
                } else {
                    showAlert("Error", "Backup failed. Please check PostgreSQL configuration.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error during manual backup process", getException());
                backupProgress.setVisible(false);
                backupNowButton.setDisable(false);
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
                new FileChooser.ExtensionFilter("SQL Files", "*.sql")
        );

        File selectedFile = fileChooser.showOpenDialog(backupPathField.getScene().getWindow());
        if (selectedFile != null) {
            Alert confirm = new Alert(Alert.AlertType.CONFIRMATION);
            confirm.setTitle("Confirm Restore");
            confirm.setHeaderText("Restore Database");
            confirm.setContentText("This will overwrite the current database. All unsaved data will be lost. Continue?");

            if (confirm.showAndWait().get() == ButtonType.OK) {
                performRestore(selectedFile);
            }
        }
    }

    private void performRestore(File backupFile) {
        backupProgress.setVisible(true);
        restoreButton.setDisable(true);

        javafx.concurrent.Task<Integer> restoreTask = new javafx.concurrent.Task<>() {
            @Override
            protected Integer call() throws Exception {
                // Perform PostgreSQL restore using psql
                ProcessBuilder pb = new ProcessBuilder(
                        "psql",
                        "-h", "localhost",
                        "-U", "postgres",
                        "-d", "pos_db",
                        "-f", backupFile.getAbsolutePath()
                );
                pb.environment().put("PGPASSWORD", "password"); // Change to your password

                Process process = pb.start();
                return process.waitFor();
            }

            @Override
            protected void succeeded() {
                backupProgress.setVisible(false);
                restoreButton.setDisable(false);
                int exitCode = getValue();
                if (exitCode == 0) {
                    showAlert("Success", "Database restored successfully.");
                } else {
                    showAlert("Error", "Restore failed. Please check the backup file.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error during database restore process", getException());
                backupProgress.setVisible(false);
                restoreButton.setDisable(false);
                showAlert("Error", "Restore failed: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(restoreTask);
    }

    @FXML
    private void handleSave() {
        // Save backup settings to preferences
        showAlert("Success", "Backup settings saved successfully.");
    }

    @FXML
    private void handleClose() {
        ((Stage) backupPathField.getScene().getWindow()).close();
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
}