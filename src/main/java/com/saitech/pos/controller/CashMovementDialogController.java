package com.saitech.pos.controller;

import com.saitech.pos.dao.CashMovementDAO;
import com.saitech.pos.model.CashMovement;
import com.saitech.pos.util.AlertUtil;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.stage.Stage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;

/**
 * Controller for Cash Movement & Withdrawal modal dialog.
 * Enables cashiers and managers to record midday cash drops, bank deposits,
 * owner drawings, and petty expenses with double-entry GL posting and zero drift.
 */
public class CashMovementDialogController {
    private static final Logger logger = LoggerFactory.getLogger(CashMovementDialogController.class);

    @FXML private ToggleGroup movementTypeGroup;
    @FXML private RadioButton radioCashOut;
    @FXML private RadioButton radioCashIn;

    @FXML private ComboBox<String> categoryCombo;
    @FXML private TextField amountField;
    @FXML private TextField recipientField;
    @FXML private TextArea reasonArea;
    @FXML private Label lblDrawerEstimate;
    @FXML private Button btnSubmit;

    private boolean saved = false;
    private final CashMovementDAO cashMovementDAO = new CashMovementDAO();
    private BigDecimal currentDrawerCash = BigDecimal.ZERO;
    private Integer dayClosureId = null;

    @FXML
    public void initialize() {
        populateCategories(true);
        if (movementTypeGroup != null) {
            movementTypeGroup.selectedToggleProperty().addListener((obs, oldVal, newVal) -> {
                boolean isCashOut = radioCashOut.isSelected();
                populateCategories(isCashOut);
            });
        }

        if (amountField != null) {
            amountField.textProperty().addListener((obs, oldVal, newVal) -> {
                if (newVal != null && !newVal.matches("\\d*(\\.\\d{0,2})?")) {
                    amountField.setText(oldVal);
                }
            });
        }
    }

    public void setDrawerEstimate(BigDecimal estimatedCash) {
        this.currentDrawerCash = estimatedCash != null ? estimatedCash : BigDecimal.ZERO;
        if (lblDrawerEstimate != null) {
            lblDrawerEstimate.setText(String.format("Estimated Cash in Till: Rs. %,.2f", currentDrawerCash));
        }
    }

    public void setDayClosureId(Integer dayClosureId) {
        this.dayClosureId = dayClosureId;
    }

    private void populateCategories(boolean isCashOut) {
        if (categoryCombo == null) return;
        if (isCashOut) {
            categoryCombo.setItems(FXCollections.observableArrayList(
                    "Bank Deposit",
                    "Owner Drawing",
                    "Petty / Shop Expense",
                    "Safe Drop",
                    "Other"
            ));
            categoryCombo.setValue("Bank Deposit");
        } else {
            categoryCombo.setItems(FXCollections.observableArrayList(
                    "Float Addition / Deposit",
                    "Owner Capital Addition",
                    "Other"
            ));
            categoryCombo.setValue("Float Addition / Deposit");
        }
    }

    @FXML private void handleQuick500() { setAmount("500"); }
    @FXML private void handleQuick1000() { setAmount("1000"); }
    @FXML private void handleQuick2000() { setAmount("2000"); }
    @FXML private void handleQuick5000() { setAmount("5000"); }

    private void setAmount(String amt) {
        if (amountField != null) {
            amountField.setText(amt);
            amountField.positionCaret(amt.length());
        }
    }

    @FXML
    private void handleSubmit() {
        String amtText = amountField != null && amountField.getText() != null ? amountField.getText().trim() : "";
        if (amtText.isEmpty()) {
            AlertUtil.showWarning("Input Error", "Please enter the cash amount.");
            return;
        }

        BigDecimal amount;
        try {
            amount = new BigDecimal(amtText);
            if (amount.compareTo(BigDecimal.ZERO) <= 0) {
                AlertUtil.showWarning("Input Error", "Amount must be greater than zero.");
                return;
            }
        } catch (NumberFormatException e) {
            AlertUtil.showWarning("Input Error", "Invalid numeric amount.");
            return;
        }

        boolean isCashOut = radioCashOut == null || radioCashOut.isSelected();
        String catDisplay = categoryCombo != null ? categoryCombo.getValue() : "Other";
        String category = toCategoryCode(catDisplay, isCashOut);
        String recipient = recipientField != null && recipientField.getText() != null ? recipientField.getText().trim() : "";
        String reason = reasonArea != null && reasonArea.getText() != null ? reasonArea.getText().trim() : "";

        if (isCashOut && currentDrawerCash.compareTo(BigDecimal.ZERO) > 0 && amount.compareTo(currentDrawerCash) > 0) {
            boolean confirm = AlertUtil.showConfirm("Withdrawal Exceeds Estimated Drawer Cash",
                    "The withdrawal amount (Rs. " + amount + ") exceeds the current estimated cash in the drawer (Rs. " + currentDrawerCash + ").\nDo you still wish to proceed?",
                    "Ensure physical cash is indeed available in the till before handing out cash.");
            if (!confirm) return;
        }

        String actionDesc = isCashOut ? "Withdraw Rs. " + amount + " from drawer for " + catDisplay + "?"
                                      : "Add Rs. " + amount + " into drawer as " + catDisplay + "?";
        if (!AlertUtil.showConfirm("Confirm Cash Movement", actionDesc, "This transaction will be posted to the General Ledger and audit trail.")) {
            return;
        }

        CashMovement movement = new CashMovement(
                isCashOut ? CashMovement.TYPE_CASH_OUT : CashMovement.TYPE_CASH_IN,
                category,
                amount,
                recipient,
                reason
        );
        if (dayClosureId != null && dayClosureId > 0) {
            movement.setDayClosureId(dayClosureId);
        }

        try {
            boolean ok = cashMovementDAO.recordCashMovement(movement);
            if (ok) {
                saved = true;
                AlertUtil.showInfo("Success", "Cash movement " + movement.getMovementNo() + " recorded and posted to ledger.");
                closeDialog();
            } else {
                AlertUtil.showError("Error", "Failed to save cash movement.");
            }
        } catch (Exception e) {
            logger.error("Failed to record cash movement", e);
            AlertUtil.showError("Database Error", "Failed to record cash movement: " + e.getMessage());
        }
    }

    @FXML
    private void handleCancel() {
        closeDialog();
    }

    private void closeDialog() {
        if (btnSubmit != null && btnSubmit.getScene() != null && btnSubmit.getScene().getWindow() != null) {
            Stage stage = (Stage) btnSubmit.getScene().getWindow();
            stage.close();
        }
    }

    public boolean isSaved() {
        return saved;
    }

    private String toCategoryCode(String display, boolean isCashOut) {
        if (display == null) return CashMovement.CAT_OTHER;
        return switch (display) {
            case "Bank Deposit" -> CashMovement.CAT_BANK_DEPOSIT;
            case "Owner Drawing", "Owner Capital Addition" -> CashMovement.CAT_OWNER_DRAWING;
            case "Petty / Shop Expense" -> CashMovement.CAT_PETTY_EXPENSE;
            case "Safe Drop" -> CashMovement.CAT_SAFE_DROP;
            default -> CashMovement.CAT_OTHER;
        };
    }
}
