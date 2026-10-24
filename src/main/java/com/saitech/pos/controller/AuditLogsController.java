package com.saitech.pos.controller;

import com.saitech.pos.dao.AuditDAO;
import com.saitech.pos.util.AppExecutor;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.util.List;
import java.util.Map;
import java.util.Locale;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.cell.PropertyValueFactory;
import javafx.stage.FileChooser;
import javafx.stage.Stage;

import java.net.URL;
import java.io.File;
import java.io.PrintWriter;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.ResourceBundle;
import java.util.concurrent.atomic.AtomicLong;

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
    private TableColumn<LogEntry, String> sourceCol;
    @FXML
    private Label summaryLabel;
    @FXML
    private Button exportBtn;

    private ObservableList<LogEntry> logList = FXCollections.observableArrayList();
    private final AuditDAO auditDAO = new AuditDAO();
    private final AtomicLong loadRequestVersion = new AtomicLong();

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.AUDIT_LOGS, rootPane)) return;
        fromDatePicker.setValue(LocalDate.now().minusDays(7));
        toDatePicker.setValue(LocalDate.now());
        setupComboBoxes();
        setupTable();
        loadUsersAsync();
        loadActionsAsync();
        loadLogs();
    }

    private void setupComboBoxes() {
        userCombo.setItems(FXCollections.observableArrayList("All Users"));
        userCombo.setValue("All Users");
        userCombo.setDisable(true);

        actionCombo.setItems(FXCollections.observableArrayList(
                "All Actions", "LOGIN", "LOGIN_FAILED", "LOGOUT", "SALE", "PURCHASE", "RETURN",
                "STOCK_ADJUST", "EXPIRY_PROCESS", "CASH_WITHDRAWAL", "CASH_DEPOSIT", "SHIFT_CLOSE", "SHIFT_OPEN"
        ));
        actionCombo.setValue("All Actions");
    }

    private void setupTable() {
        timestampCol.setCellValueFactory(new PropertyValueFactory<>("timestamp"));
        userCol.setCellValueFactory(new PropertyValueFactory<>("user"));
        actionCol.setCellValueFactory(new PropertyValueFactory<>("action"));
        detailsCol.setCellValueFactory(new PropertyValueFactory<>("details"));
        sourceCol.setCellValueFactory(new PropertyValueFactory<>("source"));

        logsTable.setItems(logList);
    }

    private void loadUsersAsync() {
        javafx.concurrent.Task<List<String>> usersTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<String> call() {
                return auditDAO.getAuditUsers();
            }

            @Override
            protected void succeeded() {
                List<String> users = new ArrayList<>();
                users.add("All Users");
                users.addAll(getValue());
                userCombo.setItems(FXCollections.observableArrayList(users));
                userCombo.setValue("All Users");
                userCombo.setDisable(false);
            }

            @Override
            protected void failed() {
                logger.error("Failed to load audit users", getException());
                userCombo.setItems(FXCollections.observableArrayList("All Users"));
                userCombo.setValue("All Users");
                userCombo.setDisable(false);
            }
        };
        AppExecutor.runTask(usersTask);
    }

    private void loadActionsAsync() {
        javafx.concurrent.Task<List<String>> actionsTask = new javafx.concurrent.Task<>() {
            @Override
            protected List<String> call() {
                return auditDAO.getAuditActions();
            }

            @Override
            protected void succeeded() {
                List<String> actions = new ArrayList<>();
                actions.add("All Actions");
                List<String> dbActions = getValue();
                if (dbActions != null && !dbActions.isEmpty()) {
                    for (String a : dbActions) {
                        if (a != null && !a.isBlank() && !actions.contains(a)) {
                            actions.add(a);
                        }
                    }
                } else {
                    actions.addAll(List.of(
                            "LOGIN", "LOGIN_FAILED", "LOGOUT", "SALE", "PURCHASE", "RETURN",
                            "STOCK_ADJUST", "EXPIRY_PROCESS", "CASH_WITHDRAWAL", "CASH_DEPOSIT", "SHIFT_CLOSE", "SHIFT_OPEN"
                    ));
                }
                actionCombo.setItems(FXCollections.observableArrayList(actions));
                actionCombo.setValue("All Actions");
            }

            @Override
            protected void failed() {
                logger.error("Failed to load audit actions", getException());
            }
        };
        AppExecutor.runTask(actionsTask);
    }

    private void loadLogs() {
        LocalDate fromDate = fromDatePicker != null ? fromDatePicker.getValue() : null;
        LocalDate toDate = toDatePicker != null ? toDatePicker.getValue() : null;
        String selectedAction = actionCombo != null ? actionCombo.getValue() : null;
        String selectedUser = userCombo != null ? userCombo.getValue() : null;
        String actionFilter = "All Actions".equals(selectedAction) ? null : selectedAction;
        String userFilter = "All Users".equals(selectedUser) ? null : selectedUser;
        long requestVersion = loadRequestVersion.incrementAndGet();

        javafx.application.Platform.runLater(() -> {
            logsTable.setPlaceholder(new Label("Loading audit logs..."));
            logsTable.setDisable(true);
        });

        javafx.concurrent.Task<List<LogEntry>> loadTask = new javafx.concurrent.Task<List<LogEntry>>() {
            @Override
            protected List<LogEntry> call() throws Exception {
                // Ensure all recorded cash movements are backfilled/synced to audit_log
                new com.saitech.pos.dao.CashMovementDAO().syncUnloggedMovementsToAudit();

                List<Map<String, Object>> logs = auditDAO.getAuditLogs(
                        fromDate,
                        toDate,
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
                            formatSource(log.get("table"))
                    ));
                }
                return entries;
            }

            @Override
            protected void succeeded() {
                if (requestVersion != loadRequestVersion.get()) {
                    return;
                }
                logList.setAll(getValue());
                summaryLabel.setText("Total Records: " + getValue().size());
                logsTable.setPlaceholder(new Label("No audit logs found."));
                logsTable.setDisable(false);
            }

            @Override
            protected void failed() {
                if (requestVersion != loadRequestVersion.get()) {
                    return;
                }
                logger.error("Failed to load audit logs", getException());
                javafx.application.Platform.runLater(() -> {
                    logsTable.setPlaceholder(new Label("Error loading logs."));
                    logsTable.setDisable(false);
                });
            }
        };

        AppExecutor.runTask(loadTask);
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
            final List<LogEntry> rows = new ArrayList<>(logList);
            exportBtn.setDisable(true);
            javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
                @Override
                protected Void call() throws Exception {
                    try (PrintWriter writer = new PrintWriter(file)) {
                        writer.println("Timestamp,User,Action,Details,Module");

                        for (LogEntry entry : rows) {
                            writer.printf("\"%s\",\"%s\",\"%s\",\"%s\",\"%s\"%n",
                                    entry.getTimestamp(),
                                    entry.getUser(),
                                    entry.getAction(),
                                    entry.getDetails(),
                                    entry.getSource());
                        }
                    }
                    return null;
                }

                @Override
                protected void succeeded() {
                    exportBtn.setDisable(false);
                    showAlert("Export Successful", "Logs exported to: " + file.getName());
                }

                @Override
                protected void failed() {
                    exportBtn.setDisable(false);
                    logger.error("Audit log export failed", getException());
                    showAlert("Export Failed", "Error: " + getException().getMessage());
                }
            };
            AppExecutor.runTask(exportTask);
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

    private String formatSource(Object tableValue) {
        if (tableValue == null) {
            return "System";
        }
        String tableName = tableValue.toString().trim();
        if (tableName.isEmpty()) {
            return "System";
        }
        String[] tokens = tableName.replace('-', '_').split("_");
        StringBuilder label = new StringBuilder();
        for (String token : tokens) {
            if (token.isBlank()) {
                continue;
            }
            if (label.length() > 0) {
                label.append(' ');
            }
            label.append(token.substring(0, 1).toUpperCase(Locale.ROOT))
                    .append(token.substring(1).toLowerCase(Locale.ROOT));
        }
        return label.length() == 0 ? "System" : label.toString();
    }

    // Inner class for log entries
    public static class LogEntry {
        private final String timestamp;
        private final String user;
        private final String action;
        private final String details;
        private final String source;

        public LogEntry(LocalDateTime timestamp, String user, String action, String details, String source) {
            this.timestamp = timestamp != null
                    ? timestamp.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss"))
                    : "-";
            this.user = user != null && !user.isBlank() ? user : "SYSTEM";
            this.action = action != null && !action.isBlank() ? action : "-";
            this.details = details != null && !details.isBlank() ? details : "-";
            this.source = source != null && !source.isBlank() ? source : "System";
        }

        public String getTimestamp() { return timestamp; }
        public String getUser() { return user; }
        public String getAction() { return action; }
        public String getDetails() { return details; }
        public String getSource() { return source; }
    }
}
