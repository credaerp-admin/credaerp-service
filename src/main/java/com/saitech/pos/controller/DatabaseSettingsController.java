package com.saitech.pos.controller;

import com.saitech.pos.App;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.BackupManager;
import com.saitech.pos.util.BackupSettings;
import com.saitech.pos.util.DatabaseUtil;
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
        autoBackupCheck.selectedProperty().addListener((obs, oldVal, newVal) -> updateScheduleControls());
        backupScheduleCombo.valueProperty().addListener((obs, oldVal, newVal) -> updateScheduleControls());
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
        String backupPath = backupPathField.getText() != null ? backupPathField.getText().trim() : "";
        if (backupPath.isEmpty()) {
            showAlert("Validation Error", "Please choose a backup directory first.");
            return;
        }

        BackupSettings.setBackupDirectory(backupPath);
        backupProgress.setVisible(true);
        backupNowButton.setDisable(true);
        restoreButton.setDisable(true);

        javafx.concurrent.Task<String> backupTask = new javafx.concurrent.Task<>() {
            @Override
            protected String call() {
                File backupDir = new File(backupPath);
                if (!backupDir.exists()) {
                    backupDir.mkdirs();
                }
                return BackupManager.performBackup();
            }

            @Override
            protected void succeeded() {
                backupProgress.setVisible(false);
                backupNowButton.setDisable(false);
                restoreButton.setDisable(false);
                String backupFile = getValue();
                if (backupFile != null) {
                    updateDatabaseInfo();
                    showAlert("Success", "Backup created successfully.\n" + backupFile);
                } else {
                    showAlert("Error", "Backup failed. Please check PostgreSQL tools and database configuration.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error during manual backup process", getException());
                backupProgress.setVisible(false);
                backupNowButton.setDisable(false);
                restoreButton.setDisable(false);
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
        backupProgress.setVisible(true);
        restoreButton.setDisable(true);
        backupNowButton.setDisable(true);

        javafx.concurrent.Task<Boolean> restoreTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                return BackupManager.restoreBackup(backupFile.getAbsolutePath());
            }

            @Override
            protected void succeeded() {
                backupProgress.setVisible(false);
                restoreButton.setDisable(false);
                backupNowButton.setDisable(false);
                if (Boolean.TRUE.equals(getValue())) {
                    updateDatabaseInfo();
                    showAlert("Success", "Database restored successfully.");
                } else {
                    showAlert("Error", "Restore failed. Please check the selected backup file and PostgreSQL configuration.");
                }
            }

            @Override
            protected void failed() {
                logger.error("Error during database restore process", getException());
                backupProgress.setVisible(false);
                restoreButton.setDisable(false);
                backupNowButton.setDisable(false);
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
