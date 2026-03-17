package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.util.AppExecutor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.List;
import java.util.Map;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.net.URL;
import java.io.File;
import java.io.PrintWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ResourceBundle;

public class AuditLogsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(AuditLogsController.class);

    @FXML
    private DatePicker fromDatePicker;
    @FXML
    private DatePicker toDatePicker;
    @FXML
    private ComboBox<String> userCombo;
    @FXML
    private ComboBox<String> actionCombo;
    @FXML
    private TableView<LogEntry> logsTable;
    @FXML
    private TableColumn<LogEntry, String> timestampCol;
    @FXML
    private TableColumn<LogEntry, String> userCol;
    @FXML
    private TableColumn<LogEntry, String> actionCol;
    @FXML
    private TableColumn<LogEntry, String> detailsCol;
    @FXML
    private TableColumn<LogEntry, String> ipAddressCol;
    @FXML
    private Label summaryLabel;

    private ObservableList<LogEntry> logList = FXCollections.observableArrayList();
    private AuditDAO auditDAO = new AuditDAO();

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        fromDatePicker.setValue(LocalDate.now().minusDays(7));
        toDatePicker.setValue(LocalDate.now());
        setupComboBoxes();
        setupTable();
        loadLogs();
    }

    private void setupComboBoxes() {
        userCombo.setItems(FXCollections.observableArrayList("All Users"));
        userCombo.setValue("All Users");

        actionCombo.setItems(FXCollections.observableArrayList(
                "All Actions", "LOGIN", "LOGIN_FAILED", "LOGOUT", "SALE", "PURCHASE", "RETURN", "STOCK_ADJUST", "EXPIRY_PROCESS"
        ));
        actionCombo.setValue("All Actions");
    }

    private void setupTable() {
        timestampCol.setCellValueFactory(new PropertyValueFactory<>("timestamp"));
        userCol.setCellValueFactory(new PropertyValueFactory<>("user"));
        actionCol.setCellValueFactory(new PropertyValueFactory<>("action"));
        detailsCol.setCellValueFactory(new PropertyValueFactory<>("details"));
        ipAddressCol.setCellValueFactory(new PropertyValueFactory<>("ipAddress"));

        logsTable.setItems(logList);
    }

    private void loadLogs() {
        javafx.application.Platform.runLater(() -> {
            logsTable.setPlaceholder(new Label("Loading audit logs..."));
        });

        javafx.concurrent.Task<List<LogEntry>> loadTask = new javafx.concurrent.Task<List<LogEntry>>() {
            @Override
            protected List<LogEntry> call() throws Exception {
                String actionFilter = actionCombo.getValue().equals("All Actions") ? null : actionCombo.getValue();
                String userFilter = userCombo.getValue().equals("All Users") ? null : userCombo.getValue();

                List<Map<String, Object>> logs = auditDAO.getAuditLogs(
                        fromDatePicker.getValue(), 
                        toDatePicker.getValue(), 
                        null, 
                        actionFilter,
                        userFilter
                );

                List<LogEntry> entries = new java.util.ArrayList<>();
                for (Map<String, Object> log : logs) {
                    entries.add(new LogEntry(
                            (LocalDateTime) log.get("timestamp"),
                            (String) log.get("user"),
                            (String) log.get("action"),
                            (String) log.get("description"),
                            "Logged Session"
                    ));
                }
                return entries;
            }

            @Override
            protected void succeeded() {
                logList.setAll(getValue());
                summaryLabel.setText("Total Records: " + getValue().size());
                if (getValue().isEmpty()) {
                    loadDemoData();
                }
            }

            @Override
            protected void failed() {
                logger.error("Failed to load audit logs", getException());
                javafx.application.Platform.runLater(() -> {
                    logsTable.setPlaceholder(new Label("Error loading logs."));
                });
            }
        };

        AppExecutor.runTask(loadTask);
    }

    private void loadDemoData() {
        logList.add(new LogEntry(LocalDateTime.now().minusMinutes(5), "admin", "LOGIN", "Successful login", "192.168.1.100"));
        logList.add(new LogEntry(LocalDateTime.now().minusHours(1), "cashier1", "SALE", "Invoice SALE-20240311-001", "192.168.1.101"));
        logList.add(new LogEntry(LocalDateTime.now().minusHours(2), "manager", "PURCHASE", "Purchase INV-001", "192.168.1.102"));
        logList.add(new LogEntry(LocalDateTime.now().minusDays(1), "admin", "USER_UPDATE", "Updated user 'cashier2'", "192.168.1.100"));
        logList.add(new LogEntry(LocalDateTime.now().minusDays(1), "cashier1", "RETURN", "Return for SALE-20240310-005", "192.168.1.101"));
        logList.add(new LogEntry(LocalDateTime.now().minusDays(2), "admin", "SETTINGS", "Changed printer settings", "192.168.1.100"));
        logList.add(new LogEntry(LocalDateTime.now().minusDays(3), "cashier1", "LOGOUT", "User logged out", "192.168.1.101"));

        summaryLabel.setText("Total Records: " + logList.size() + " (Demo Data)");
    }

    @FXML
    private void handleSearch() {
        loadLogs();
    }

    @FXML
    private void handleExport() {
        if (logList.isEmpty()) {
            showAlert("No Data", "No logs to export.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Audit Logs");
        fileChooser.setInitialFileName("audit_logs_" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + ".csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(logsTable.getScene().getWindow());
        if (file != null) {
            try (PrintWriter writer = new PrintWriter(file)) {
                writer.println("Timestamp,User,Action,Details,IP Address");

                for (LogEntry entry : logList) {
                    writer.printf("\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"%n",
                            entry.getTimestamp(),
                            entry.getUser(),
                            entry.getAction(),
                            entry.getDetails(),
                            entry.getIpAddress());
                }

                showAlert("Export Successful", "Logs exported to: " + file.getName());

            } catch (Exception e) {
                showAlert("Export Failed", "Error: " + e.getMessage());
            }
        }
    }

    @FXML
    private void handleClose() {
        ((Stage) logsTable.getScene().getWindow()).close();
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

    // Inner class for log entries
    public static class LogEntry {
        private final String timestamp;
        private final String user;
        private final String action;
        private final String details;
        private final String ipAddress;

        public LogEntry(LocalDateTime timestamp, String user, String action, String details, String ipAddress) {
            this.timestamp = timestamp.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"));
            this.user = user;
            this.action = action;
            this.details = details;
            this.ipAddress = ipAddress;
        }

        public String getTimestamp() { return timestamp; }
        public String getUser() { return user; }
        public String getAction() { return action; }
        public String getDetails() { return details; }
        public String getIpAddress() { return ipAddress; }
    }
}