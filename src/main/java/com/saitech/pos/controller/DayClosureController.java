package com.saitech.pos.controller;

import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.model.DayClosure;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.SessionManager;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ResourceBundle;

public class DayClosureController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(DayClosureController.class);

    @FXML private Label statusLabel;
    @FXML private DatePicker closureDatePicker;
    
    @FXML private Label systemCashLabel;
    @FXML private Label systemUpiLabel;
    @FXML private Label systemCardLabel;
    @FXML private Label systemTotalLabel;
    
    @FXML private TextField openingBalanceField;
    @FXML private Button btnFetchLastCash;
    
    @FXML private TextField actualCashField;
    @FXML private Label cashDiffLabel;
    @FXML private TextArea notesArea;
    
    @FXML private Button btnRefresh;
    @FXML private Button btnSaveClosure;

    private DayClosureDAO dao = new DayClosureDAO();
    private com.saitech.pos.dao.AuditDAO auditDAO = new com.saitech.pos.dao.AuditDAO();
    private com.saitech.pos.dao.AnalyticsDAO analyticsDAO = new com.saitech.pos.dao.AnalyticsDAO();
    private DayClosure currentClosure;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        closureDatePicker.setValue(LocalDate.now());
        
        // Auto-calculate difference on actual cash input
        actualCashField.textProperty().addListener((obs, oldVal, newVal) -> calculateDifference());
        openingBalanceField.textProperty().addListener((obs, oldVal, newVal) -> {
            try {
                if (currentClosure != null) {
                    currentClosure.setOpeningBalance(new BigDecimal(newVal.isEmpty() ? "0" : newVal));
                    calculateTotalExpected();
                    calculateDifference();
                }
            } catch (Exception ex) {
                logger.debug("Ignoring invalid opening balance input while typing: '{}'", newVal);
            }
        });
        
        loadCurrentClosure();
    }

    @FXML
    private void handleFetchLastCash() {
        if (currentClosure != null && currentClosure.getId() > 0) return;
        
        LocalDate targetDate = closureDatePicker != null && closureDatePicker.getValue() != null
                ? closureDatePicker.getValue()
                : LocalDate.now();
        javafx.concurrent.Task<BigDecimal> task = new javafx.concurrent.Task<>() {
            @Override
            protected BigDecimal call() {
                return dao.getLatestClosureActualCashOnOrBefore(targetDate);
            }
        };
        task.setOnSucceeded(e -> {
            BigDecimal lastCash = task.getValue();
            openingBalanceField.setText(lastCash.toPlainString());
        });
        AppExecutor.runTask(task);
    }

    @FXML
    private void handleRefresh() {
        if (currentClosure != null && currentClosure.getId() > 0) {
            return; // Already closed, cannot refresh
        }
        loadCurrentClosure();
    }

    private void loadCurrentClosure() {
        btnRefresh.setDisable(true);
        btnSaveClosure.setDisable(true);
        
        javafx.concurrent.Task<DayClosure> task = new javafx.concurrent.Task<>() {
            @Override
            protected DayClosure call() {
                // First: Check for any unclosed shifts from previous days
                DayClosure stale = dao.findStaleShift();
                if (stale != null) {
                    // Force reconciliation for the stale date
                    return dao.generateClosureSummary(stale.getClosureDate());
                }
                
                // Second: Normal today summary
                return dao.generateClosureSummary(LocalDate.now());
            }
        };
        task.setOnSucceeded(e -> {
            this.currentClosure = task.getValue();
            if (currentClosure != null && currentClosure.getClosureDate().isBefore(LocalDate.now()) && "OPEN".equals(currentClosure.getStatus())) {
                javafx.application.Platform.runLater(() -> {
                    closureDatePicker.setValue(currentClosure.getClosureDate());
                    AlertUtil.showWarning("Stale Shift Detected", 
                        "An unclosed shift from " + currentClosure.getClosureDate() + " was detected. " +
                        "You must close this shift before starting today's operations.");
                });
            }
            updateUI();
        });
        task.setOnFailed(e -> {
            logger.error("Failed to load closure summary", task.getException());
            AlertUtil.showError("Till Management", "Failed to load expected totals.");
            btnRefresh.setDisable(false);
        });
        AppExecutor.runTask(task);
    }

    private void updateUI() {
        if (currentClosure == null) return;
        
        openingBalanceField.setText(currentClosure.getOpeningBalance().toString());
        systemCashLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemCash()));
        systemUpiLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemUpi()));
        systemCardLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemCard()));
        
        calculateTotalExpected();
        systemTotalLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemTotalExpected()));
        
        if (currentClosure.getId() > 0 && "CLOSED".equals(currentClosure.getStatus())) {
            // Already Closed!
            statusLabel.setText("Shift Closed (Finalized at " + 
                (currentClosure.getClosedAt() != null ? currentClosure.getClosedAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) : "N/A") + ")");
            statusLabel.setStyle("-fx-background-color: -t-success-light; -fx-text-fill: -t-success; -fx-padding: 4 8; -fx-background-radius: 4;");
            
            actualCashField.setText(currentClosure.getActualCashCounted().toString());
            notesArea.setText(currentClosure.getNotes());
            
            openingBalanceField.setDisable(true);
            btnFetchLastCash.setDisable(true);
            actualCashField.setDisable(true);
            notesArea.setDisable(true);
            
            btnSaveClosure.setText("➕ Start New Shift");
            btnSaveClosure.setDisable(false);
            btnRefresh.setDisable(true);
            
            calculateDifference();
        } else if (currentClosure.getId() > 0 && "OPEN".equals(currentClosure.getStatus())) {
            // Active Shift
            statusLabel.setText("Shift Open (Started at " + 
                currentClosure.getOpenedAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) + ")");
            statusLabel.setStyle("-fx-background-color: -t-primary-light; -fx-text-fill: -t-primary; -fx-padding: 4 8; -fx-background-radius: 4;");
            
            openingBalanceField.setDisable(true);
            btnFetchLastCash.setDisable(true);
            actualCashField.setDisable(false);
            notesArea.setDisable(false);
            
            btnSaveClosure.setText("🔒 Close Shift");
            btnSaveClosure.setDisable(false);
            btnRefresh.setDisable(false);
            
            calculateDifference();
        } else {
            // Not Started
            statusLabel.setText("Shift Not Started");
            statusLabel.setStyle("-fx-background-color: -t-warning-light; -fx-text-fill: -t-warning; -fx-padding: 4 8; -fx-background-radius: 4;");
            
            openingBalanceField.setDisable(false);
            btnFetchLastCash.setDisable(false);
            actualCashField.setDisable(true);
            notesArea.setDisable(true);
            
            btnSaveClosure.setText("🚀 Start Shift");
            btnSaveClosure.setDisable(false);
            btnRefresh.setDisable(false);
            
            calculateDifference();
        }
    }

    private void calculateTotalExpected() {
        if (currentClosure == null) return;
        BigDecimal expected = currentClosure.getOpeningBalance()
                .add(currentClosure.getSystemCash())
                .add(currentClosure.getSystemUpi())
                .add(currentClosure.getSystemCard());
        currentClosure.setSystemTotalExpected(expected);
        systemTotalLabel.setText(String.format("Rs. %,.2f", expected));
    }

    private void calculateDifference() {
        if (currentClosure == null) return;
        
        BigDecimal actualCash = BigDecimal.ZERO;
        String inputText = actualCashField.getText();
        if (inputText != null && !inputText.trim().isEmpty()) {
            try {
                actualCash = new BigDecimal(inputText.trim());
            } catch (NumberFormatException e) {
                // Ignore invalid input while typing
            }
        }
        
        currentClosure.setActualCashCounted(actualCash);
        
        // Difference = Actual Cash - (Opening + System Cash Expected)
        BigDecimal diff = actualCash.subtract(currentClosure.getOpeningBalance()).subtract(currentClosure.getSystemCash());
        currentClosure.setCashShortExcess(diff);
        
        cashDiffLabel.setText(String.format("Rs. %,.2f", diff));
        
        if (diff.compareTo(BigDecimal.ZERO) < 0) {
            cashDiffLabel.setStyle("-fx-text-fill: -t-danger; -fx-font-weight: 800; -fx-font-size: 16px;"); // Short
        } else if (diff.compareTo(BigDecimal.ZERO) > 0) {
            cashDiffLabel.setStyle("-fx-text-fill: -t-warning; -fx-font-weight: 800; -fx-font-size: 16px;"); // Excess
        } else {
            cashDiffLabel.setStyle("-fx-text-fill: -t-success; -fx-font-weight: 800; -fx-font-size: 16px;"); // Exact Match
        }
    }

    @FXML
    private void handleSaveClosure() {
        if (currentClosure == null) return;
        
        // Handle "Start New Shift" mode
        if (currentClosure.getId() > 0 && "CLOSED".equals(currentClosure.getStatus())) {
            BigDecimal carryForwardCash = currentClosure.getActualCashCounted() != null
                    ? currentClosure.getActualCashCounted()
                    : BigDecimal.ZERO;
            currentClosure = new DayClosure();
            currentClosure.setClosureDate(LocalDate.now());
            currentClosure.setOpeningBalance(carryForwardCash);
            updateUI();
            return;
        }

        boolean isStarting = currentClosure.getId() == 0;
        
        String openingInput = openingBalanceField.getText();
        if (openingInput == null || openingInput.trim().isEmpty()) {
            AlertUtil.showWarning("Validation Error", "Please enter the opening balance (float) in the drawer.");
            return;
        }

        if (isStarting) {
            if (!AlertUtil.showConfirm("Start Shift", "Start a new shift with Rs. " + openingInput + "?", "This will enable transactions for this shift period.")) {
                return;
            }
            currentClosure.setStatus("OPEN");
            currentClosure.setOpenedAt(LocalDateTime.now());
        } else {
            // Closing
            String input = actualCashField.getText();
            if (input == null || input.trim().isEmpty()) {
                AlertUtil.showWarning("Validation Error", "Please enter the actual physical cash counted in the till.");
                return;
            }
            
            BigDecimal actualCash;
            try {
                actualCash = new BigDecimal(input.trim());
                if (actualCash.compareTo(BigDecimal.ZERO) < 0) {
                    AlertUtil.showWarning("Validation Error", "Actual cash cannot be negative.");
                    return;
                }
            } catch (NumberFormatException e) {
                AlertUtil.showWarning("Validation Error", "Please enter a valid number for actual cash.");
                return;
            }
            
            // Check if there is a discrepancy and force a note
            BigDecimal diff = actualCash.subtract(currentClosure.getOpeningBalance()).subtract(currentClosure.getSystemCash());
            if (diff.compareTo(BigDecimal.ZERO) != 0 && (notesArea.getText() == null || notesArea.getText().trim().isEmpty())) {
                AlertUtil.showWarning("Discrepancy Detected", "There is a cash short/excess. Please enter a reason in the notes field before submitting.");
                return;
            }
            
            if (!AlertUtil.showConfirm("Submit Shift Closure", "Are you sure you want to close this shift?", "This action will finalize the current shift totals.")) {
                return;
            }
            
            currentClosure.setActualCashCounted(actualCash);
            currentClosure.setCashShortExcess(diff);
            
            String notes = notesArea.getText() == null ? "" : notesArea.getText().trim();
            if (currentClosure.getClosureDate().isBefore(LocalDate.now())) {
                String auditNote = "[LATE CLOSURE recorded on " + LocalDateTime.now().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME) + "]";
                notes = notes.isEmpty() ? auditNote : notes + " " + auditNote;
            }
            currentClosure.setNotes(notes);
            currentClosure.setStatus("CLOSED");
        }
        
        btnSaveClosure.setDisable(true);
        javafx.concurrent.Task<Boolean> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected Boolean call() {
                return dao.saveClosure(currentClosure, SessionManager.getCurrentUser().getId());
            }
        };
        saveTask.setOnSucceeded(e -> {
            boolean success = saveTask.getValue();
            if (success) {
                if ("CLOSED".equals(currentClosure.getStatus())) {
                    AlertUtil.showInfo("Shift Management", "Shift closed successfully. All totals are recorded securely.");
                    // Audit shift closure
                    String auditDesc = String.format("Shift Closed | Expected: %.2f | Actual: %.2f | Diff: %.2f | Notes: %s",
                        currentClosure.getSystemTotalExpected(),
                        currentClosure.getActualCashCounted(),
                        currentClosure.getCashShortExcess(),
                        currentClosure.getNotes());
                    auditDAO.log("day_closure", currentClosure.getId(), "SHIFT_CLOSE", auditDesc);
                    
                    // Trigger background analytics refresh now that the day's sales are finalized
                    AppExecutor.execute(() -> {
                        logger.info("JOB ANALYTICS_CACHE action=refresh status=started trigger=day_closure");
                        analyticsDAO.refreshAnalyticsCache();
                    });
                } else {
                    AlertUtil.showInfo("Shift Management", "Shift started successfully. You can now track sales for this period.");
                    // Audit shift open
                    auditDAO.log("day_closure", currentClosure.getId(), "SHIFT_OPEN", 
                        "Shift started with opening balance: " + currentClosure.getOpeningBalance());
                }
                loadCurrentClosure();
            } else {
                AlertUtil.showError("Database Error", "Unable to update Shift state in the database.");
                btnSaveClosure.setDisable(false);
            }
        });
        saveTask.setOnFailed(e -> {
            logger.error("Failed to save day closure", saveTask.getException());
            AlertUtil.showError("System Error", "An error occurred while closing the shift.");
            btnSaveClosure.setDisable(false);
        });
        AppExecutor.runTask(saveTask);
    }
}
