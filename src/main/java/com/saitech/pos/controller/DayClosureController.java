package com.saitech.pos.controller;

import com.saitech.pos.dao.CashMovementDAO;
import com.saitech.pos.dao.DayClosureDAO;
import com.saitech.pos.model.CashMovement;
import com.saitech.pos.model.DayClosure;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.Permission;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.UiUtil;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.TableView;
import javafx.scene.control.TableColumn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ResourceBundle;
import javafx.scene.control.Dialog;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ButtonBar;
import javafx.scene.layout.GridPane;
import javafx.geometry.Insets;
import javafx.scene.Node;

public class DayClosureController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(DayClosureController.class);

    @FXML private Label statusLabel;
    @FXML private ProgressIndicator progressIndicator;
    @FXML private DatePicker closureDatePicker;
    
    @FXML private Label systemCashLabel;
    @FXML private Label creditCollectionsLabel;
    @FXML private Label cashWithdrawnLabel;
    @FXML private Label expectedDrawerCashLabel;
    @FXML private Label systemUpiLabel;
    @FXML private Label systemCardLabel;
    @FXML private Label systemTotalLabel;
    @FXML private Label totalShiftSalesLabel;
    
    @FXML private TextField openingBalanceField;
    @FXML private Button btnFetchLastCash;
    
    @FXML private TextField actualCashField;
    @FXML private TextField actualCardField;
    @FXML private TextField actualUpiField;
    @FXML private Label cashDiffLabel;
    @FXML private TextArea notesArea;
    
    @FXML private Button btnRefresh;
    @FXML private Button btnSaveClosure;

    // Financial Summary Fields (Phase 2)
    @FXML private Label salesCountLabel;
    @FXML private Label salesValueLabel;
    @FXML private Label returnsCountLabel;
    @FXML private Label returnsValueLabel;
    @FXML private Label netTaxLabel;
    @FXML private Label cgstLabel;
    @FXML private Label sgstLabel;
    @FXML private Label igstLabel;
    @FXML private Label grossProfitLabel;
    @FXML private Label outstandingRecLabel;
    @FXML private Label outstandingPayLabel;

    @FXML private TableView<DayClosure> historyTable;
    @FXML private TableColumn<DayClosure, String> colHistDate;
    @FXML private TableColumn<DayClosure, String> colHistOpenedAt;
    @FXML private TableColumn<DayClosure, String> colHistClosedAt;
    @FXML private TableColumn<DayClosure, String> colHistExpected;
    @FXML private TableColumn<DayClosure, String> colHistCard;
    @FXML private TableColumn<DayClosure, String> colHistUpi;
    @FXML private TableColumn<DayClosure, String> colHistActual;
    @FXML private TableColumn<DayClosure, String> colHistDiff;
    @FXML private TableColumn<DayClosure, String> colHistStatus;

    @FXML private TableView<CashMovement> cashMovementTable;
    @FXML private TableColumn<CashMovement, String> colMovTime;
    @FXML private TableColumn<CashMovement, String> colMovNo;
    @FXML private TableColumn<CashMovement, String> colMovType;
    @FXML private TableColumn<CashMovement, String> colMovCategory;
    @FXML private TableColumn<CashMovement, String> colMovRecipient;
    @FXML private TableColumn<CashMovement, String> colMovReason;
    @FXML private TableColumn<CashMovement, String> colMovUser;
    @FXML private TableColumn<CashMovement, String> colMovAmount;

    private DayClosureDAO dao = new DayClosureDAO();
    private CashMovementDAO cashMovementDAO = new CashMovementDAO();
    private com.saitech.pos.dao.AuditDAO auditDAO = new com.saitech.pos.dao.AuditDAO();
    private com.saitech.pos.dao.AnalyticsDAO analyticsDAO = new com.saitech.pos.dao.AnalyticsDAO();
    private com.saitech.pos.service.BackupService backupService = new com.saitech.pos.service.BackupService();
    private DayClosure currentClosure;
    private String denominationJson = "{}";

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        if (!AuthorizationService.requirePermission(Permission.DAY_CLOSURE, rootPane)) return;
        
        // Setup History Table Columns
        colHistDate.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getClosureDate().toString()));
        colHistOpenedAt.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getOpenedAt() != null ? cellData.getValue().getOpenedAt().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : ""));
        colHistClosedAt.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(
                "CLOSED".equalsIgnoreCase(cellData.getValue().getStatus()) && cellData.getValue().getClosedAt() != null
                        ? cellData.getValue().getClosedAt().format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm"))
                        : "-"));
        colHistExpected.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty("₹" + cellData.getValue().getSystemTotalExpected().setScale(2, java.math.RoundingMode.HALF_UP).toString()));
        colHistCard.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty("₹" + cellData.getValue().getSystemCard().setScale(2, java.math.RoundingMode.HALF_UP).toString()));
        colHistUpi.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty("₹" + cellData.getValue().getSystemUpi().setScale(2, java.math.RoundingMode.HALF_UP).toString()));
        colHistActual.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty("₹" + cellData.getValue().getActualCashCounted().setScale(2, java.math.RoundingMode.HALF_UP).toString()));
        colHistDiff.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty("₹" + cellData.getValue().getCashShortExcess().setScale(2, java.math.RoundingMode.HALF_UP).toString()));
        colHistStatus.setCellValueFactory(cellData -> new javafx.beans.property.SimpleStringProperty(cellData.getValue().getStatus()));
        
        // Setup Cash Movement Table Columns
        if (cashMovementTable != null) {
            colMovTime.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                    c.getValue().getCreatedAt() != null ? c.getValue().getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")) : ""));
            colMovNo.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getMovementNo() != null ? c.getValue().getMovementNo() : ""));
            colMovType.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().isCashOut() ? "Cash Out" : "Cash In"));
            colMovCategory.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getCategoryDisplayName()));
            colMovRecipient.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getRecipientName() != null ? c.getValue().getRecipientName() : "-"));
            colMovReason.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getReason() != null ? c.getValue().getReason() : "-"));
            colMovUser.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(c.getValue().getPerformedByName() != null ? c.getValue().getPerformedByName() : "User " + c.getValue().getPerformedBy()));
            colMovAmount.setCellValueFactory(c -> new javafx.beans.property.SimpleStringProperty(
                    (c.getValue().isCashOut() ? "-₹" : "+₹") + c.getValue().getAmount().setScale(2, java.math.RoundingMode.HALF_UP).toString()));
        }

        handleLoadHistory();
        closureDatePicker.setValue(DayClosureDAO.getBusinessDate());
        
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
                : DayClosureDAO.getBusinessDate();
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
        if (currentClosure != null && currentClosure.getId() > 0 && "CLOSED".equalsIgnoreCase(currentClosure.getStatus())) {
            return; // Already closed/finalized shift cannot refresh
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
                return dao.generateClosureSummary(DayClosureDAO.getBusinessDate());
            }
        };
        task.setOnSucceeded(e -> {
            this.currentClosure = task.getValue();
            if (currentClosure != null && currentClosure.getClosureDate().isBefore(DayClosureDAO.getBusinessDate()) && "OPEN".equals(currentClosure.getStatus())) {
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
            // Keep the save action disabled when the state could not be read.  A
            // shift must never be started from an unknown/partially loaded state.
            btnSaveClosure.setDisable(true);
        });
        AppExecutor.runTask(task);
    }

    private void updateUI() {
        if (currentClosure == null) return;
        
        openingBalanceField.setText(currentClosure.getOpeningBalance().toString());
        systemCashLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemCash()));
        if (creditCollectionsLabel != null) {
            creditCollectionsLabel.setText(String.format("Rs. %,.2f", currentClosure.getCreditCollectedTotal()));
        }
        if (cashWithdrawnLabel != null) {
            BigDecimal withdrawn = currentClosure.getCashWithdrawn();
            cashWithdrawnLabel.setText(withdrawn.compareTo(BigDecimal.ZERO) > 0 ? String.format("- Rs. %,.2f", withdrawn) : "Rs. 0.00");
        }
        if (expectedDrawerCashLabel != null) {
            BigDecimal expectedDrawerCash = currentClosure.getOpeningBalance()
                    .add(currentClosure.getSystemCash())
                    .subtract(currentClosure.getCashWithdrawn())
                    .add(currentClosure.getCashIn());
            expectedDrawerCashLabel.setText(String.format("Rs. %,.2f", expectedDrawerCash));
        }
        systemUpiLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemUpi()));
        systemCardLabel.setText(String.format("Rs. %,.2f", currentClosure.getSystemCard()));
        
        calculateTotalExpected();
        handleRefreshMovements();
        
        // Populate Financial Summary (Phase 2)
        salesCountLabel.setText(currentClosure.getSalesCount() + " Invoices");
        salesValueLabel.setText(String.format("Rs. %,.2f", currentClosure.getSalesValue()));
        returnsCountLabel.setText(currentClosure.getReturnsCount() + " Returns");
        returnsValueLabel.setText(String.format("Rs. %,.2f", currentClosure.getReturnsValue()));
        
        BigDecimal netTax = currentClosure.getTotalCgst().add(currentClosure.getTotalSgst()).add(currentClosure.getTotalIgst());
        netTaxLabel.setText(String.format("Rs. %,.2f", netTax));
        cgstLabel.setText(String.format("C: %,.1f", currentClosure.getTotalCgst()));
        sgstLabel.setText(String.format("S: %,.1f", currentClosure.getTotalSgst()));
        igstLabel.setText(String.format("I: %,.1f", currentClosure.getTotalIgst()));
        
        grossProfitLabel.setText(String.format("Rs. %,.2f", currentClosure.getGrossProfit()));
        outstandingRecLabel.setText(String.format("Rs. %,.2f", currentClosure.getOutstandingReceivables()));
        outstandingPayLabel.setText(String.format("Rs. %,.2f", currentClosure.getOutstandingPayables()));
        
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
            if (actualCardField != null) actualCardField.setDisable(true);
            if (actualUpiField != null) actualUpiField.setDisable(true);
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
            if (actualCardField != null) actualCardField.setDisable(false);
            if (actualUpiField != null) actualUpiField.setDisable(false);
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
            if (actualCardField != null) actualCardField.setDisable(true);
            if (actualUpiField != null) actualUpiField.setDisable(true);
            notesArea.setDisable(true);
            
            btnSaveClosure.setText("🚀 Start Shift");
            btnSaveClosure.setDisable(false);
            btnRefresh.setDisable(false);
            
            calculateDifference();
        }
    }
    @FXML
    private void handleLoadHistory() {
        if (historyTable != null) {
            java.util.List<DayClosure> recentClosures = dao.getRecentClosures(15);
            historyTable.setItems(javafx.collections.FXCollections.observableArrayList(recentClosures));
        }
    }

    private void calculateTotalExpected() {
        if (currentClosure == null) return;
        BigDecimal expected = currentClosure.getOpeningBalance()
                .add(currentClosure.getSystemCash())
                .subtract(currentClosure.getCashWithdrawn())
                .add(currentClosure.getCashIn())
                .add(currentClosure.getSystemUpi())
                .add(currentClosure.getSystemCard())
                .add(currentClosure.getSystemBankTransfer())
                .add(currentClosure.getSystemOther());
        currentClosure.setSystemTotalExpected(expected);
        systemTotalLabel.setText(String.format("Rs. %,.2f", expected));

        if (totalShiftSalesLabel != null) {
            BigDecimal totalCollected = currentClosure.getSystemCash()
                    .add(currentClosure.getSystemUpi())
                    .add(currentClosure.getSystemCard())
                    .add(currentClosure.getSystemBankTransfer())
                    .add(currentClosure.getSystemOther());
            totalShiftSalesLabel.setText(String.format("Rs. %,.2f", totalCollected));
        }

        if (expectedDrawerCashLabel != null) {
            BigDecimal expectedDrawerCash = currentClosure.getOpeningBalance()
                    .add(currentClosure.getSystemCash())
                    .subtract(currentClosure.getCashWithdrawn())
                    .add(currentClosure.getCashIn());
            expectedDrawerCashLabel.setText(String.format("Rs. %,.2f", expectedDrawerCash));
        }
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
        
        // Expected Cash in Drawer = Opening + Cash Sales - Cash Withdrawn + Cash In
        BigDecimal expectedDrawerCash = currentClosure.getOpeningBalance()
                .add(currentClosure.getSystemCash())
                .subtract(currentClosure.getCashWithdrawn())
                .add(currentClosure.getCashIn());
        
        // Difference = Actual Cash Counted - Expected Drawer Cash
        BigDecimal diff = actualCash.subtract(expectedDrawerCash);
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
        if (currentClosure == null || btnSaveClosure.isDisabled()) return;
        
        // Handle "Start New Shift" mode
        if (currentClosure.getId() > 0 && "CLOSED".equals(currentClosure.getStatus())) {
            BigDecimal carryForwardCash = currentClosure.getActualCashCounted() != null
                    ? currentClosure.getActualCashCounted()
                    : BigDecimal.ZERO;
            currentClosure = new DayClosure();
            currentClosure.setClosureDate(DayClosureDAO.getBusinessDate());
            currentClosure.setOpeningBalance(carryForwardCash);
            // Do not carry final-count values from the closed shift into the new
            // shift form.  The opening float is the only value that carries over.
            actualCashField.clear();
            if (actualCardField != null) actualCardField.clear();
            if (actualUpiField != null) actualUpiField.clear();
            notesArea.clear();
            updateUI();
            openingBalanceField.requestFocus();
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
            // --- CLOSING VALIDATION (runs on JavaFX thread) ---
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

            // Require a note if there is a discrepancy
            BigDecimal expectedDrawerCash = currentClosure.getOpeningBalance()
                    .add(currentClosure.getSystemCash())
                    .subtract(currentClosure.getCashWithdrawn())
                    .add(currentClosure.getCashIn());
            BigDecimal diff = actualCash.subtract(expectedDrawerCash);
            if (diff.compareTo(BigDecimal.ZERO) != 0 && (notesArea.getText() == null || notesArea.getText().trim().isEmpty())) {
                AlertUtil.showWarning("Discrepancy Detected", "There is a cash short/excess. Please enter a reason in the notes field before submitting.");
                return;
            }

            if (!AlertUtil.showConfirm("Submit Shift Closure", "Are you sure you want to close this shift?", "This action will finalize the current shift totals.")) {
                return;
            }

            if (currentClosure.getUnresolvedGlFailures() > 0) {
                if (!AlertUtil.showConfirm("Unposted Accounting Entries", 
                        "There are " + currentClosure.getUnresolvedGlFailures() + " unresolved GL posting failures.", 
                        "This will cause the Trial Balance to drift. Close shift anyway?")) {
                    return;
                }
            }

            currentClosure.setActualCashCounted(actualCash);
            currentClosure.setCashShortExcess(diff);

            // Inject card/upi into JSON string
            String cardVal = actualCardField != null ? actualCardField.getText() : "0";
            String upiVal = actualUpiField != null ? actualUpiField.getText() : "0";
            String finalJson = String.format("{\"denominations\": %s, \"actualCard\": \"%s\", \"actualUpi\": \"%s\"}", 
                (denominationJson == null || denominationJson.isEmpty() ? "{}" : denominationJson), 
                (cardVal == null || cardVal.isEmpty() ? "0" : cardVal), 
                (upiVal == null || upiVal.isEmpty() ? "0" : upiVal));
            currentClosure.setDenominationJson(finalJson);

            String notes = notesArea.getText() == null ? "" : notesArea.getText().trim();
            if (currentClosure.getClosureDate().isBefore(DayClosureDAO.getBusinessDate())) {
                String auditNote = "[LATE CLOSURE recorded on " + LocalDateTime.now().format(java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME) + "]";
                notes = notes.isEmpty() ? auditNote : notes + " " + auditNote;
            }
            currentClosure.setNotes(notes);
            currentClosure.setStatus("CLOSED");
        }

        
        btnSaveClosure.setDisable(true);

        // Snapshot closure state for background task (immutable copy of current values)
        final DayClosure closureToSave = currentClosure;
        final boolean isClosingShift = "CLOSED".equals(closureToSave.getStatus());

        javafx.concurrent.Task<ShiftCloseOutcome> saveTask = new javafx.concurrent.Task<>() {
            @Override
            protected ShiftCloseOutcome call() throws Exception {
                // PRE-FLIGHT CHECKS — run on background thread since they touch the DB
                if (isClosingShift) {
                    DayClosureDAO.PendingItemCounts pending = dao.getPendingItemCounts();
                    if (pending.hasIssues()) {
                        StringBuilder msg = new StringBuilder("The following items are still open:\n");
                        if (pending.heldSales() > 0)
                            msg.append("  \u2022 ").append(pending.heldSales()).append(" held sale(s) not yet finalised\n");
                        if (pending.pendingAdvanceOrders() > 0)
                            msg.append("  \u2022 ").append(pending.pendingAdvanceOrders()).append(" advance order(s) pending\n");
                        msg.append("\nDo you still want to close the shift?");

                        // Ask user on the FX thread and wait for their answer
                        final boolean[] proceed = {false};
                        final Object lock = new Object();
                        javafx.application.Platform.runLater(() -> {
                            proceed[0] = AlertUtil.showConfirm(
                                "Unresolved Items", "Close Shift Anyway?", msg.toString());
                            synchronized (lock) { lock.notifyAll(); }
                        });
                        synchronized (lock) { lock.wait(10_000); } // max 10s wait
                        if (!proceed[0]) return new ShiftCloseOutcome(false, false, null, null); // operator declined
                    }
                }
                updateMessage("Saving shift closure in database...");
                boolean saved = dao.saveClosure(closureToSave, SessionManager.getCurrentUser().getId());
                if (!saved) {
                    return new ShiftCloseOutcome(false, false, null, null);
                }

                boolean reportSent = false;
                String recipient = null;
                String reportError = null;

                if (isClosingShift && com.saitech.pos.util.OwnerReportSettings.enabled()) {
                    updateMessage("Generating and sending Owner Operations Report email...");
                    logger.info("Synchronously delivering Owner Operations Report for shift closure {}...", closureToSave.getId());
                    try {
                        com.saitech.pos.service.OwnerReportWorker.processDueSynchronously();
                        com.saitech.pos.model.OwnerReportJob job = new com.saitech.pos.dao.OwnerReportDAO().getLatestJobForClosure(closureToSave.getId());
                        if (job != null) {
                            recipient = job.recipient();
                            if ("SENT".equals(job.status())) {
                                reportSent = true;
                                logger.info("Owner Operations Report successfully emailed to {} for shift closure {}", recipient, closureToSave.getId());
                            } else {
                                reportError = job.lastError();
                                logger.warn("Owner Operations Report status is {} after delivery attempt: {}", job.status(), reportError);
                            }
                        }
                    } catch (Exception ex) {
                        logger.error("Error delivering Owner Operations Report for shift closure {}", closureToSave.getId(), ex);
                        reportError = ex.getMessage();
                    }
                }

                return new ShiftCloseOutcome(true, reportSent, recipient, reportError);
            }
        };
        progressIndicator.visibleProperty().bind(saveTask.runningProperty());
        saveTask.setOnSucceeded(e -> {
            ShiftCloseOutcome outcome = saveTask.getValue();
            if (outcome != null && outcome.success()) {
                if (isClosingShift) {
                    String emailNotice;
                    if (com.saitech.pos.util.OwnerReportSettings.enabled()) {
                        if (outcome.reportSent()) {
                            emailNotice = "\n\n✅ Owner Operations Report has been emailed to " + (outcome.recipient() != null ? outcome.recipient() : "owner") + ".";
                        } else if (outcome.reportError() != null && !outcome.reportError().isBlank()) {
                            emailNotice = "\n\n⚠️ Owner report email could not be sent (" + outcome.reportError() + "). It will automatically retry.";
                        } else {
                            emailNotice = "\n\nOwner operations report is queued for delivery.";
                        }
                    } else {
                        emailNotice = "";
                    }
                    AlertUtil.showInfo("Shift Management", "Shift closed successfully. All totals are recorded securely." + emailNotice);
                    String auditDesc = String.format("Shift Closed | Expected: %.2f | Actual: %.2f | Diff: %.2f | Withdrawn: %.2f | In: %.2f | Notes: %s",
                        closureToSave.getSystemTotalExpected() != null ? closureToSave.getSystemTotalExpected() : BigDecimal.ZERO,
                        closureToSave.getActualCashCounted() != null ? closureToSave.getActualCashCounted() : BigDecimal.ZERO,
                        closureToSave.getCashShortExcess() != null ? closureToSave.getCashShortExcess() : BigDecimal.ZERO,
                        closureToSave.getCashWithdrawn() != null ? closureToSave.getCashWithdrawn() : BigDecimal.ZERO,
                        closureToSave.getCashIn() != null ? closureToSave.getCashIn() : BigDecimal.ZERO,
                        closureToSave.getNotes() != null ? closureToSave.getNotes() : "");
                    auditDAO.log("day_closure", closureToSave.getId(), "SHIFT_CLOSE", auditDesc);

                    // Background analytics refresh, backup & stock reconciliation
                    AppExecutor.execute(() -> {
                        logger.info("JOB ANALYTICS_CACHE action=refresh status=started trigger=day_closure");
                        boolean refreshed = analyticsDAO.refreshAnalyticsCache();
                        if (refreshed) {
                            logger.info("JOB ANALYTICS_CACHE action=refresh status=completed");
                        } else {
                            logger.warn("JOB ANALYTICS_CACHE action=refresh status=failed — dashboard data may be stale until next refresh");
                        }

                        // Phase 4: Automated Backup
                        logger.info("JOB BACKUP action=run status=started trigger=day_closure");
                        backupService.runAutoBackup();

                        // Phase 5: Reconcile Physical Stock
                        logger.info("JOB RECONCILE_STOCK action=run status=started trigger=day_closure");
                        auditDAO.reconcilePhysicalStock();
                    });
                } else {
                    AlertUtil.showInfo("Shift Management", "Shift started successfully. You can now track sales for this period.");
                    auditDAO.log("day_closure", closureToSave.getId(), "SHIFT_OPEN",
                        "Shift started with opening balance: " + closureToSave.getOpeningBalance());
                }
                loadCurrentClosure();
                handleLoadHistory();
            } else {
                // success=false can mean operator declined pre-flight OR DB error
                if (isClosingShift) {
                    btnSaveClosure.setDisable(false); // re-enable so they can retry
                } else {
                    AlertUtil.showError("Database Error", isStarting
                        ? "Unable to start the shift. No OPEN shift was recorded. Please try again."
                        : "Unable to update the shift state in the database.");
                    btnSaveClosure.setDisable(false);
                }
            }
        });
        saveTask.setOnFailed(e -> {
            logger.error("Failed to save day closure", saveTask.getException());
            Throwable failure = saveTask.getException();
            Throwable root = failure;
            while (root != null && root.getCause() != null) root = root.getCause();
            String detail = root != null && root.getMessage() != null ? root.getMessage() : "Unknown database error";
            AlertUtil.showError("System Error", (isClosingShift ? "An error occurred while closing the shift. " : "An error occurred while starting the shift. ") + detail);
            btnSaveClosure.setDisable(false);
        });
        AppExecutor.runTask(saveTask);
    }

    @FXML
    private void handleDenominationPopup() {
        Dialog<BigDecimal> dialog = new Dialog<>();
        dialog.setTitle("Cash Denominations");
        dialog.setHeaderText("Enter exact count of each note/coin");

        ButtonType saveButtonType = new ButtonType("Calculate & Apply", ButtonBar.ButtonData.OK_DONE);
        dialog.getDialogPane().getButtonTypes().addAll(saveButtonType, ButtonType.CANCEL);

        GridPane grid = new GridPane();
        grid.setHgap(10);
        grid.setVgap(10);
        grid.setPadding(new Insets(20, 150, 10, 10));

        TextField f500 = new TextField(); f500.setPromptText("Count");
        TextField f200 = new TextField(); f200.setPromptText("Count");
        TextField f100 = new TextField(); f100.setPromptText("Count");
        TextField f50 = new TextField(); f50.setPromptText("Count");
        TextField f20 = new TextField(); f20.setPromptText("Count");
        TextField f10 = new TextField(); f10.setPromptText("Count");
        TextField coins = new TextField(); coins.setPromptText("Total Coin Value");

        grid.add(new Label("₹ 500:"), 0, 0); grid.add(f500, 1, 0);
        grid.add(new Label("₹ 200:"), 0, 1); grid.add(f200, 1, 1);
        grid.add(new Label("₹ 100:"), 0, 2); grid.add(f100, 1, 2);
        grid.add(new Label("₹ 50:"), 0, 3); grid.add(f50, 1, 3);
        grid.add(new Label("₹ 20:"), 0, 4); grid.add(f20, 1, 4);
        grid.add(new Label("₹ 10:"), 0, 5); grid.add(f10, 1, 5);
        grid.add(new Label("Coins Total:"), 0, 6); grid.add(coins, 1, 6);

        dialog.getDialogPane().setContent(grid);

        dialog.setResultConverter(dialogButton -> {
            if (dialogButton == saveButtonType) {
                try {
                    int c500 = f500.getText().isEmpty() ? 0 : Integer.parseInt(f500.getText());
                    int c200 = f200.getText().isEmpty() ? 0 : Integer.parseInt(f200.getText());
                    int c100 = f100.getText().isEmpty() ? 0 : Integer.parseInt(f100.getText());
                    int c50 = f50.getText().isEmpty() ? 0 : Integer.parseInt(f50.getText());
                    int c20 = f20.getText().isEmpty() ? 0 : Integer.parseInt(f20.getText());
                    int c10 = f10.getText().isEmpty() ? 0 : Integer.parseInt(f10.getText());
                    BigDecimal coinVal = coins.getText().isEmpty() ? BigDecimal.ZERO : new BigDecimal(coins.getText());

                    BigDecimal total = new BigDecimal(c500 * 500)
                            .add(new BigDecimal(c200 * 200))
                            .add(new BigDecimal(c100 * 100))
                            .add(new BigDecimal(c50 * 50))
                            .add(new BigDecimal(c20 * 20))
                            .add(new BigDecimal(c10 * 10))
                            .add(coinVal);

                    denominationJson = String.format("{\"500\":%d,\"200\":%d,\"100\":%d,\"50\":%d,\"20\":%d,\"10\":%d,\"coins\":%.2f}", 
                        c500, c200, c100, c50, c20, c10, coinVal);

                    return total;
                } catch (Exception e) {
                    AlertUtil.showError("Invalid Input", "Please enter valid numeric counts.");
                }
            }
            return null;
        });

        dialog.showAndWait().ifPresent(total -> {
            actualCashField.setText(total.toString());
            calculateDifference();
        });
    }

    @FXML
    private void handleOpenCashMovement() {
        try {
            FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/cash_movement_dialog.fxml"));
            Parent page = loader.load();
            CashMovementDialogController dialogCtrl = loader.getController();

            BigDecimal estimatedCash = currentClosure != null
                    ? currentClosure.getOpeningBalance()
                            .add(currentClosure.getSystemCash())
                            .subtract(currentClosure.getCashWithdrawn())
                            .add(currentClosure.getCashIn())
                    : BigDecimal.ZERO;
            dialogCtrl.setDrawerEstimate(estimatedCash);
            if (currentClosure != null && currentClosure.getId() > 0) {
                dialogCtrl.setDayClosureId(currentClosure.getId());
            }

            Stage dialogStage = new Stage();
            dialogStage.setTitle("Cash Movement / Withdrawal");
            dialogStage.initModality(Modality.WINDOW_MODAL);
            if (rootPane != null && rootPane.getScene() != null && rootPane.getScene().getWindow() != null) {
                dialogStage.initOwner(rootPane.getScene().getWindow());
            }
            Scene scene = UiUtil.createStyledScene(getClass(), page);
            dialogStage.setScene(scene);
            dialogStage.showAndWait();

            if (dialogCtrl.isSaved()) {
                loadCurrentClosure();
                handleRefreshMovements();
            }
        } catch (Exception e) {
            logger.error("Error opening Cash Movement Dialog", e);
            AlertUtil.showError("Error", "Could not open Cash Movement dialog: " + e.getMessage());
        }
    }

    @FXML
    private void handleRefreshMovements() {
        if (cashMovementTable == null) return;
        LocalDate targetDate = closureDatePicker != null && closureDatePicker.getValue() != null
                ? closureDatePicker.getValue()
                : DayClosureDAO.getBusinessDate();
        int closureId = currentClosure != null ? currentClosure.getId() : 0;
        javafx.concurrent.Task<java.util.List<CashMovement>> task = new javafx.concurrent.Task<>() {
            @Override
            protected java.util.List<CashMovement> call() {
                return cashMovementDAO.getCashMovementsForClosure(closureId, targetDate);
            }
        };
        task.setOnSucceeded(e -> cashMovementTable.setItems(javafx.collections.FXCollections.observableArrayList(task.getValue())));
        AppExecutor.runTask(task);
    }

    private record ShiftCloseOutcome(boolean success, boolean reportSent, String recipient, String reportError) {}
}
