package com.saitech.pos.controller;

import com.saitech.pos.dao.YearEndDAO;
import com.saitech.pos.dao.YearEndDAO.PreFlightResult;
import com.saitech.pos.dao.YearEndDAO.YearEndResult;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.Permission;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;

public class YearEndController {
    private static final Logger logger = LoggerFactory.getLogger(YearEndController.class);
    private final YearEndDAO yearEndDAO = new YearEndDAO();

    @FXML private ComboBox<String> financialYearComboBox;
    @FXML private DatePicker fyStartDatePicker;
    @FXML private DatePicker fyEndDatePicker;
    @FXML private ProgressIndicator progressIndicator;
    
    @FXML private VBox preflightCard;
    @FXML private Label auditResultLabel;
    
    @FXML private Label unclosedShiftsIcon, unclosedShiftsCount, unclosedShiftsStatus;
    @FXML private Label heldSalesIcon, heldSalesCount, heldSalesStatus;
    @FXML private Label negStockIcon, negStockCount, negStockStatus;
    @FXML private Label unfiledGstIcon, unfiledGstCount, unfiledGstStatus;
    @FXML private Label alreadyClosedIcon, alreadyClosedValue, alreadyClosedStatus;
    
    @FXML private VBox blockingWarningBox;
    @FXML private Button btnCloseYear;
    
    @FXML private TableView<YearEndResult> closureTable;
    @FXML private TableColumn<YearEndResult, String> colFyLabel;
    @FXML private TableColumn<YearEndResult, String> colEndDate;
    @FXML private TableColumn<YearEndResult, String> colItemCount;
    @FXML private TableColumn<YearEndResult, String> colCostValue;
    @FXML private TableColumn<YearEndResult, String> colStatus;
    
    @FXML private Button btnReopenYear;

    @FXML private javafx.scene.layout.VBox rootPane;

    @FXML
    public void initialize() {
        if (!AuthorizationService.requirePermission(Permission.YEAR_END, rootPane)) return;
        setupTable();
        loadHistory();

        // Dynamically populate ComboBox center around current system date
        LocalDate today = LocalDate.now();
        int currentFyStartYear = today.getMonthValue() >= 4 ? today.getYear() : today.getYear() - 1;

        List<String> options = new ArrayList<>();
        String defaultOption = null;
        int targetStartYear = today.getMonthValue() >= 4 ? today.getYear() - 1 : today.getYear() - 2;

        for (int y = currentFyStartYear - 3; y <= currentFyStartYear + 1; y++) {
            String option = String.format("FY %d-%d (Apr 1, %d - Mar 31, %d)", y, y + 1, y, y + 1);
            options.add(option);
            if (y == targetStartYear) {
                defaultOption = option;
            }
        }

        financialYearComboBox.setItems(FXCollections.observableArrayList(options));

        // Listener to parse selection and set DatePickers
        financialYearComboBox.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                try {
                    String clean = newVal.replace("FY ", "");
                    int dashIdx = clean.indexOf("-");
                    if (dashIdx > 0) {
                        String startYearStr = clean.substring(0, dashIdx).trim();
                        int startYear = Integer.parseInt(startYearStr);
                        fyStartDatePicker.setValue(LocalDate.of(startYear, 4, 1));
                        fyEndDatePicker.setValue(LocalDate.of(startYear + 1, 3, 31));
                    }
                } catch (Exception e) {
                    logger.error("Error parsing selected financial year: {}", newVal, e);
                }
            }
        });

        if (defaultOption != null) {
            financialYearComboBox.setValue(defaultOption);
            fyStartDatePicker.setValue(LocalDate.of(targetStartYear, 4, 1));
            fyEndDatePicker.setValue(LocalDate.of(targetStartYear + 1, 3, 31));
        }

        preflightCard.setVisible(false);
        preflightCard.setManaged(false);
    }

    private void setupTable() {
        colFyLabel.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().financialYearLabel()));
        colEndDate.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().fyEndDate().toString()));
        colItemCount.setCellValueFactory(d -> new SimpleStringProperty(String.valueOf(d.getValue().itemCount())));
        colCostValue.setCellValueFactory(d -> new SimpleStringProperty("Rs. " + d.getValue().totalCostValue().toPlainString()));
        colStatus.setCellValueFactory(d -> new SimpleStringProperty(d.getValue().status()));
        
        colStatus.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(String item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) {
                    setText(null);
                    setGraphic(null);
                } else {
                    setText(item);
                    if ("CLOSED".equalsIgnoreCase(item)) {
                        setStyle("-fx-text-fill: -t-success; -fx-font-weight: bold;");
                    } else if ("REOPENED".equalsIgnoreCase(item)) {
                        setStyle("-fx-text-fill: -t-warning; -fx-font-weight: bold;");
                    } else {
                        setStyle("-fx-text-fill: -t-text-muted;");
                    }
                }
            }
        });

        closureTable.getSelectionModel().selectedItemProperty().addListener((obs, oldVal, newVal) -> {
            btnReopenYear.setDisable(newVal == null || !"CLOSED".equalsIgnoreCase(newVal.status()));
        });
    }

    private void loadHistory() {
        CompletableFuture.supplyAsync(yearEndDAO::getClosureHistory)
                .thenAccept(history -> Platform.runLater(() -> closureTable.setItems(FXCollections.observableArrayList(history))));
    }

    @FXML
    private void handleRunPreflight() {
        LocalDate start = fyStartDatePicker.getValue();
        LocalDate end = fyEndDatePicker.getValue();
        
        if (start == null || end == null || end.isBefore(start)) {
            AlertUtil.showError("Invalid Period", "Please select a valid financial year range.");
            return;
        }

        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.preFlightCheck(start, end))
                .thenAccept(result -> Platform.runLater(() -> updatePreflightUi(result)))
                .exceptionally(ex -> {
                    Platform.runLater(() -> {
                        progressIndicator.setVisible(false);
                        AlertUtil.showError("Audit Error", "Failed to run pre-flight check: " + ex.getMessage());
                    });
                    return null;
                });
    }

    private void updatePreflightUi(PreFlightResult result) {
        progressIndicator.setVisible(false);
        preflightCard.setVisible(true);
        preflightCard.setManaged(true);
        
        updateItem(unclosedShiftsIcon, unclosedShiftsCount, unclosedShiftsStatus, result.unclosedShifts(), true);
        updateItem(heldSalesIcon, heldSalesCount, heldSalesStatus, result.heldSales(), true);
        updateItem(negStockIcon, negStockCount, negStockStatus, result.negativeStockItems(), true);
        updateItem(unfiledGstIcon, unfiledGstCount, unfiledGstStatus, result.unfiledGstMonths(), false);
        
        alreadyClosedValue.setText(result.alreadyClosed() ? "Yes" : "No");
        setStatus(alreadyClosedIcon, alreadyClosedStatus, result.alreadyClosed() ? "FAIL" : "PASS", true);
        
        boolean hasBlocking = result.hasBlockingIssues();
        blockingWarningBox.setVisible(hasBlocking);
        blockingWarningBox.setManaged(hasBlocking);
        btnCloseYear.setDisable(hasBlocking);
        
        auditResultLabel.setText(hasBlocking ? "FAILED" : (result.hasWarnings() ? "WARNINGS" : "PASSED"));
        auditResultLabel.setStyle("-fx-text-fill: " + (hasBlocking ? "-t-danger" : (result.hasWarnings() ? "-t-warning" : "-t-success")));
    }

    private void updateItem(Label icon, Label count, Label status, int value, boolean blocking) {
        count.setText(String.valueOf(value));
        setStatus(icon, status, value > 0 ? (blocking ? "FAIL" : "WARN") : "PASS", blocking);
    }

    private void setStatus(Label icon, Label status, String level, boolean blocking) {
        status.setText(level);
        String color = level.equals("PASS") ? "-t-success" : (level.equals("FAIL") ? "-t-danger" : "-t-warning");
        icon.setStyle("-fx-text-fill: " + color);
        status.setStyle("-fx-font-weight: 700; -fx-text-fill: " + color);
    }

    @FXML
    private void handleCloseYear() {
        LocalDate start = fyStartDatePicker.getValue();
        LocalDate end = fyEndDatePicker.getValue();
        String fyLabel = start.getYear() + "-" + end.getYear();
        
        if (!AlertUtil.showConfirm("Lock Financial Year", "Are you sure?", 
                "This will finalize all accounts and prevent further changes to " + fyLabel + ". This action is irreversible without administrator override.")) {
            return;
        }

        progressIndicator.setVisible(true);
        btnCloseYear.setDisable(true);
        
        CompletableFuture.supplyAsync(() -> yearEndDAO.closeFinancialYear(start, end))
                .thenAccept(result -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    AlertUtil.showInfo("Success", "Financial Year " + result.financialYearLabel() + " closed successfully.");
                    loadHistory();
                    preflightCard.setVisible(false);
                }))
                .exceptionally(ex -> {
                    Platform.runLater(() -> {
                        progressIndicator.setVisible(false);
                        btnCloseYear.setDisable(false);
                        AlertUtil.showError("Closure Failed", ex.getCause().getMessage());
                    });
                    return null;
                });
    }

    @FXML
    private void handleReopenYear() {
        YearEndResult selected = closureTable.getSelectionModel().getSelectedItem();
        if (selected == null) return;

        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Reopen Financial Year");
        dialog.setHeaderText("Critical Audit Event: Reopening FY " + selected.financialYearLabel());
        dialog.setContentText("Please provide a valid reason for reopening:");
        
        Optional<String> result = dialog.showAndWait();
        if (result.isPresent() && !result.get().trim().isEmpty()) {
            progressIndicator.setVisible(true);
            CompletableFuture.supplyAsync(() -> yearEndDAO.reopenFinancialYear(selected.closureId(), result.get()))
                    .thenAccept(success -> Platform.runLater(() -> {
                        progressIndicator.setVisible(false);
                        if (success) {
                            AlertUtil.showInfo("Reopened", "The financial year has been reopened. Records are now unlocked.");
                            loadHistory();
                        } else {
                            AlertUtil.showError("Error", "Failed to reopen the financial year. Check logs.");
                        }
                    }));
        }
    }
}
