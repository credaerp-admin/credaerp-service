package com.saitech.pos.controller;

import com.saitech.pos.dao.YearEndDAO;
import com.saitech.pos.dao.YearEndDAO.PreFlightResult;
import com.saitech.pos.dao.YearEndDAO.YearEndResult;
import com.saitech.pos.dao.YearEndDAO.ProfitAndLossStatement;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.MigrationExporter;
import com.saitech.pos.util.Permission;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.*;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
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
    @FXML private Label expiredStockIcon, expiredStockCount, expiredStockStatus;
    @FXML private Label unfiledGstIcon, unfiledGstCount, unfiledGstStatus;
    @FXML private Label alreadyClosedIcon, alreadyClosedValue, alreadyClosedStatus;
    
    @FXML private VBox blockingWarningBox;
    @FXML private Button btnCloseYear;
    
    @FXML private TableView<YearEndResult> closureTable;
    @FXML private TableColumn<YearEndResult, String> colFyLabel;
    @FXML private TableColumn<YearEndResult, String> colEndDate;
    @FXML private TableColumn<YearEndResult, String> colItemCount;
    @FXML private TableColumn<YearEndResult, String> colCostValue;
    @FXML private TableColumn<YearEndResult, String> colClosedBy;
    @FXML private TableColumn<YearEndResult, String> colStatus;
    
    @FXML private Button btnReopenYear;

    // Keep the last row available while a report button receives focus. Some
    // JavaFX skins clear the selection model when focus moves to the button.
    private YearEndResult lastSelectedClosure;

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
        colClosedBy.setCellValueFactory(d -> new SimpleStringProperty(
                d.getValue().closedByName() == null || d.getValue().closedByName().isBlank()
                        ? "—" : d.getValue().closedByName()));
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
            if (newVal != null) {
                lastSelectedClosure = newVal;
            }
            btnReopenYear.setDisable(newVal == null || !"CLOSED".equalsIgnoreCase(newVal.status()));
        });
    }

    private YearEndResult selectedClosure() {
        YearEndResult selected = closureTable.getSelectionModel().getSelectedItem();
        return selected != null ? selected : lastSelectedClosure;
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
        updateItem(expiredStockIcon, expiredStockCount, expiredStockStatus, result.expiredStockItems(), false);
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
        YearEndResult selected = selectedClosure();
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

    @FXML
    private void handleClosingStockReport() {
        YearEndResult selected = selectedClosure();
        if (selected == null) {
            AlertUtil.showError("No Selection", "Please select a closed financial year from the table.");
            return;
        }
        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.getClosingStockReport(selected.closureId()))
                .thenAccept(items -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    if (items.isEmpty()) {
                        AlertUtil.showInfo("Empty", "No closing stock data found for " + selected.financialYearLabel());
                        return;
                    }

                    // Build a table-based report dialog
                    StringBuilder sb = new StringBuilder();
                    sb.append(String.format("%-40s %8s %12s %12s %14s %14s%n", "Item Name", "Qty", "Cost Rate", "MRP", "Cost Value", "MRP Value"));
                    sb.append("-".repeat(100)).append("\n");
                    BigDecimal totalCost = BigDecimal.ZERO, totalMrp = BigDecimal.ZERO;
                    for (var item : items) {
                        sb.append(String.format("%-40s %8d %12s %12s %14s %14s%n",
                                truncate(item.itemName(), 40), item.quantity(),
                                item.purchaseRate().toPlainString(), item.mrp().toPlainString(),
                                item.costValue().toPlainString(), item.mrpValue().toPlainString()));
                        totalCost = totalCost.add(item.costValue());
                        totalMrp = totalMrp.add(item.mrpValue());
                    }
                    sb.append("-".repeat(100)).append("\n");
                    sb.append(String.format("%-40s %8s %12s %12s %14s %14s%n", "TOTAL (" + items.size() + " items)", "", "", "",
                            totalCost.toPlainString(), totalMrp.toPlainString()));

                    Alert reportAlert = new Alert(Alert.AlertType.INFORMATION);
                    reportAlert.setTitle("Closing Stock Valuation Report — " + selected.financialYearLabel());
                    reportAlert.setHeaderText("Closing Stock as at " + selected.fyEndDate());
                    javafx.scene.control.TextArea ta = new javafx.scene.control.TextArea(sb.toString());
                    ta.setEditable(false);
                    ta.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
                    ta.setPrefWidth(850);
                    ta.setPrefHeight(500);
                    reportAlert.getDialogPane().setContent(ta);
                    reportAlert.getDialogPane().setMinWidth(900);
                    reportAlert.showAndWait();
                }));
    }

    @FXML
    private void handleTradingAccount() {
        YearEndResult selected = selectedClosure();
        if (selected == null) {
            AlertUtil.showError("No Selection", "Please select a closed financial year from the table.");
            return;
        }
        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.getProfitAndLossStatement(selected.closureId()))
                .thenAccept(pl -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    if (pl == null) {
                        AlertUtil.showError("Error", "Could not compute Profit & Loss Statement.");
                        return;
                    }

                    // CA-standard format: Trading Account → P&L Account
                    StringBuilder sb = new StringBuilder();
                    String line1 = "═".repeat(65);
                    String line2 = "─".repeat(65);

                    sb.append(line1).append("\n");
                    sb.append(String.format("    TRADING & PROFIT AND LOSS ACCOUNT — %s%n", pl.financialYearLabel()));
                    sb.append(String.format("    For the period: %s  to  %s%n", pl.fyStart(), pl.fyEnd()));
                    sb.append(line1).append("\n\n");

                    // ── TRADING ACCOUNT ──
                    sb.append("  ── TRADING ACCOUNT ─────────────────────────────────────\n\n");
                    sb.append(String.format("  Opening Stock                        Rs. %14s%n", fmt(pl.openingStockValue())));
                    sb.append(String.format("  (+) Gross Purchases                  Rs. %14s%n", fmt(pl.totalPurchases())));
                    sb.append(String.format("  (-) Purchase Returns                 Rs. %14s%n", fmt(pl.purchaseReturns())));
                    sb.append(String.format("  (-) Closing Stock                    Rs. %14s%n", fmt(pl.closingStockValue())));
                    sb.append(line2).append("\n");
                    sb.append(String.format("  Cost of Goods Sold (COGS)            Rs. %14s%n%n", fmt(pl.costOfGoodsSold())));
                    sb.append(String.format("  Sales Revenue                        Rs. %14s%n", fmt(pl.totalSales())));
                    sb.append(String.format("  (-) Sales Returns                    Rs. %14s%n", fmt(pl.salesReturns())));
                    sb.append(line2).append("\n");
                    sb.append(String.format("  Net Sales                            Rs. %14s%n", fmt(pl.totalSales().subtract(pl.salesReturns()))));
                    sb.append(line1).append("\n");
                    String gpLabel = pl.grossProfit().compareTo(BigDecimal.ZERO) >= 0 ? "GROSS PROFIT" : "GROSS LOSS";
                    sb.append(String.format("  %-40s Rs. %14s%n", gpLabel, fmt(pl.grossProfit().abs())));
                    sb.append(line1).append("\n\n");

                    // ── P&L ACCOUNT ──
                    sb.append("  ── PROFIT & LOSS ACCOUNT ───────────────────────────────\n\n");
                    sb.append(String.format("  %-40s Rs. %14s%n", gpLabel + " b/d", fmt(pl.grossProfit().abs())));
                    sb.append("\n  Operating Expenses:\n");

                    if (pl.salariesAndWages().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Salaries & Wages               Rs. %14s%n", fmt(pl.salariesAndWages())));
                    if (pl.rentExpense().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Rent Expense                   Rs. %14s%n", fmt(pl.rentExpense())));
                    if (pl.utilitiesExpense().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Utilities                      Rs. %14s%n", fmt(pl.utilitiesExpense())));
                    if (pl.freightAndCarriage().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Freight & Carriage             Rs. %14s%n", fmt(pl.freightAndCarriage())));
                    if (pl.repairsAndMaintenance().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Repairs & Maintenance          Rs. %14s%n", fmt(pl.repairsAndMaintenance())));
                    if (pl.advertisingExpense().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Advertising                    Rs. %14s%n", fmt(pl.advertisingExpense())));
                    if (pl.bankCharges().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Bank Charges                   Rs. %14s%n", fmt(pl.bankCharges())));
                    if (pl.discountAllowed().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Discount Allowed               Rs. %14s%n", fmt(pl.discountAllowed())));
                    if (pl.roundOffExpense().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Round Off                      Rs. %14s%n", fmt(pl.roundOffExpense())));
                    if (pl.pettyExpenses().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Petty Expenses                 Rs. %14s%n", fmt(pl.pettyExpenses())));
                    if (pl.otherExpenses().compareTo(BigDecimal.ZERO) > 0)
                        sb.append(String.format("    Other Expenses                 Rs. %14s%n", fmt(pl.otherExpenses())));
                    sb.append(line2).append("\n");
                    sb.append(String.format("  Total Operating Expenses             Rs. %14s%n%n", fmt(pl.totalOperatingExpenses())));

                    if (pl.totalOtherIncome().compareTo(BigDecimal.ZERO) > 0) {
                        sb.append("  Other Income:\n");
                        if (pl.interestIncome().compareTo(BigDecimal.ZERO) > 0)
                            sb.append(String.format("    Interest Income                Rs. %14s%n", fmt(pl.interestIncome())));
                        if (pl.otherIncome().compareTo(BigDecimal.ZERO) > 0)
                            sb.append(String.format("    Miscellaneous Income           Rs. %14s%n", fmt(pl.otherIncome())));
                        sb.append(line2).append("\n");
                        sb.append(String.format("  Total Other Income                   Rs. %14s%n%n", fmt(pl.totalOtherIncome())));
                    }

                    sb.append(line1).append("\n");
                    String npbtLabel = pl.netProfitBeforeTax().compareTo(BigDecimal.ZERO) >= 0
                            ? "NET PROFIT BEFORE TAX" : "NET LOSS BEFORE TAX";
                    sb.append(String.format("  %-40s Rs. %14s%n", npbtLabel, fmt(pl.netProfitBeforeTax().abs())));
                    if (pl.incomeTaxProvision().compareTo(BigDecimal.ZERO) > 0) {
                        sb.append(String.format("  (-) Income Tax Provision             Rs. %14s%n", fmt(pl.incomeTaxProvision())));
                        sb.append(line2).append("\n");
                        sb.append(String.format("  NET PROFIT AFTER TAX                 Rs. %14s%n", fmt(pl.netProfitAfterTax().abs())));
                    }
                    sb.append(line1).append("\n");
                    sb.append("\n  Note: Tax provision must be finalized by your CA before filing ITR.\n");

                    Alert reportAlert = new Alert(Alert.AlertType.INFORMATION);
                    reportAlert.setTitle("Trading & P&L Account — " + pl.financialYearLabel());
                    reportAlert.setHeaderText("CA-Certified Profit & Loss Statement");
                    javafx.scene.control.TextArea textArea = new javafx.scene.control.TextArea(sb.toString());
                    textArea.setEditable(false);
                    textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12.5px;");
                    textArea.setPrefWidth(720);
                    textArea.setPrefHeight(580);
                    reportAlert.getDialogPane().setContent(textArea);
                    reportAlert.getDialogPane().setMinWidth(760);
                    reportAlert.showAndWait();
                }));
    }

    private String fmt(BigDecimal v) {
        if (v == null) return "0.00";
        return String.format("%,.2f", v);
    }

    @FXML
    private void handleGstAnnualSummary() {
        YearEndResult selected = selectedClosure();
        if (selected == null) {
            AlertUtil.showError("No Selection", "Please select a closed financial year from the table.");
            return;
        }
        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.getGstAnnualSummary(selected.closureId()))
                .thenAccept(gs -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    if (gs == null) {
                        AlertUtil.showError("Error", "No GST data found for this closure.");
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    sb.append("═══════════════════════════════════════════════════════════════\n");
                    sb.append("              GSTR-9 ANNUAL RETURN DATA — ").append(selected.financialYearLabel()).append("\n");
                    sb.append("═══════════════════════════════════════════════════════════════\n\n");
                    sb.append("  OUTWARD SUPPLIES (Sales)\n");
                    sb.append(String.format("    Taxable Value:             Rs. %15s%n", gs.salesTaxable().toPlainString()));
                    sb.append(String.format("    CGST:                      Rs. %15s%n", gs.salesCgst().toPlainString()));
                    sb.append(String.format("    SGST:                      Rs. %15s%n", gs.salesSgst().toPlainString()));
                    sb.append(String.format("    IGST:                      Rs. %15s%n", gs.salesIgst().toPlainString()));
                    sb.append(String.format("    Net Sales:                 Rs. %15s%n%n", gs.salesNet().toPlainString()));
                    sb.append("  INWARD SUPPLIES (Purchases)\n");
                    sb.append(String.format("    Taxable Value:             Rs. %15s%n", gs.purchaseTaxable().toPlainString()));
                    sb.append(String.format("    CGST:                      Rs. %15s%n", gs.purchaseCgst().toPlainString()));
                    sb.append(String.format("    SGST:                      Rs. %15s%n", gs.purchaseSgst().toPlainString()));
                    sb.append(String.format("    IGST:                      Rs. %15s%n", gs.purchaseIgst().toPlainString()));
                    sb.append(String.format("    Net Purchases:             Rs. %15s%n%n", gs.purchaseNet().toPlainString()));
                    sb.append("  RETURNS\n");
                    sb.append(String.format("    Sales Returns (CN):        Rs. %15s%n", gs.salesReturns().toPlainString()));
                    sb.append(String.format("    Purchase Returns (DN):     Rs. %15s%n%n", gs.purchaseReturns().toPlainString()));
                    sb.append("  SUMMARY\n");
                    sb.append(String.format("    Annual Turnover:           Rs. %15s%n", gs.annualTurnover().toPlainString()));
                    sb.append(String.format("    ITC Available:             Rs. %15s%n", gs.itcAvailable().toPlainString()));
                    sb.append(String.format("    ITC Claimed:               Rs. %15s%n", gs.itcClaimed().toPlainString()));
                    sb.append(String.format("    Total Invoices:            %19d%n", gs.invoiceCount()));
                    sb.append(String.format("    Total Returns:             %19d%n", gs.returnCount()));
                    sb.append("═══════════════════════════════════════════════════════════════\n");

                    Alert reportAlert = new Alert(Alert.AlertType.INFORMATION);
                    reportAlert.setTitle("GSTR-9 Annual Summary — " + selected.financialYearLabel());
                    reportAlert.setHeaderText("GST Annual Return Data for CA / Filing");
                    javafx.scene.control.TextArea textArea = new javafx.scene.control.TextArea(sb.toString());
                    textArea.setEditable(false);
                    textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 13px;");
                    textArea.setPrefWidth(700);
                    textArea.setPrefHeight(500);
                    reportAlert.getDialogPane().setContent(textArea);
                    reportAlert.getDialogPane().setMinWidth(750);
                    reportAlert.showAndWait();
                }));
    }

    private String truncate(String s, int maxLen) {
        return s != null && s.length() > maxLen ? s.substring(0, maxLen - 3) + "..." : (s != null ? s : "");
    }

    @FXML
    private void handleDeadStockReport() {
        LocalDate start = fyStartDatePicker.getValue();
        LocalDate end = fyEndDatePicker.getValue();
        if (start == null || end == null) {
            AlertUtil.showError("Select Period", "Please select a financial year first.");
            return;
        }

        // Ask for slow-moving threshold
        TextInputDialog thresholdDialog = new TextInputDialog("10");
        thresholdDialog.setTitle("Slow-Moving Threshold");
        thresholdDialog.setHeaderText("Define 'Slow-Moving' threshold");
        thresholdDialog.setContentText("Items with total qty sold below this value will be flagged as slow-moving:");
        var thresholdResult = thresholdDialog.showAndWait();
        if (thresholdResult.isEmpty()) return;

        int threshold;
        try {
            threshold = Integer.parseInt(thresholdResult.get().trim());
        } catch (NumberFormatException e) {
            threshold = 10;
        }

        final int finalThreshold = threshold;
        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.getDeadSlowMovingStock(start, end, finalThreshold))
                .thenAccept(items -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    if (items.isEmpty()) {
                        AlertUtil.showInfo("Great News!", "No dead or slow-moving stock found for the selected period.");
                        return;
                    }

                    int deadCount = 0, slowCount = 0;
                    BigDecimal deadValue = BigDecimal.ZERO, slowValue = BigDecimal.ZERO;
                    StringBuilder sb = new StringBuilder();
                    sb.append(String.format("%-35s %8s %10s %14s %15s%n", "Item Name", "Stock", "Sold", "Stock Value", "Category"));
                    sb.append("═".repeat(90)).append("\n");

                    for (var item : items) {
                        sb.append(String.format("%-35s %8d %10d %14s %15s%n",
                                truncate(item.itemName(), 35), item.currentStock(), item.qtySold(),
                                "Rs." + item.stockValue().toPlainString(), item.movementCategory()));
                        if ("DEAD STOCK".equals(item.movementCategory())) {
                            deadCount++;
                            deadValue = deadValue.add(item.stockValue());
                        } else {
                            slowCount++;
                            slowValue = slowValue.add(item.stockValue());
                        }
                    }
                    sb.append("═".repeat(90)).append("\n");
                    sb.append(String.format("%nSummary: %d Dead Stock items (Rs.%s) | %d Slow-Moving items (Rs.%s)%n",
                            deadCount, deadValue.toPlainString(), slowCount, slowValue.toPlainString()));
                    sb.append(String.format("Total blocked capital: Rs.%s%n", deadValue.add(slowValue).toPlainString()));

                    Alert reportAlert = new Alert(Alert.AlertType.WARNING);
                    reportAlert.setTitle("Dead / Slow-Moving Stock Report");
                    reportAlert.setHeaderText(deadCount + " dead + " + slowCount + " slow-moving items found");
                    javafx.scene.control.TextArea ta = new javafx.scene.control.TextArea(sb.toString());
                    ta.setEditable(false);
                    ta.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 12px;");
                    ta.setPrefWidth(800);
                    ta.setPrefHeight(500);
                    reportAlert.getDialogPane().setContent(ta);
                    reportAlert.getDialogPane().setMinWidth(850);
                    reportAlert.showAndWait();
                }));
    }

    @FXML
    private void handleStockAuditSheet() {
        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.getStockAuditSheet())
                .thenAccept(items -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    if (items.isEmpty()) {
                        AlertUtil.showInfo("Empty", "No stock batches found.");
                        return;
                    }

                    StringBuilder sb = new StringBuilder();
                    sb.append("PHYSICAL STOCK AUDIT SHEET\n");
                    sb.append("Generated: ").append(java.time.LocalDateTime.now().toString().replace("T", " ").substring(0, 19)).append("\n");
                    sb.append("═".repeat(120)).append("\n");
                    sb.append(String.format("%-30s %-15s %-12s %10s %10s %10s   %s%n",
                            "Item Name", "Batch No", "Expiry", "Sys Qty", "MRP", "Cost Rate", "Physical Qty (fill)"));
                    sb.append("─".repeat(120)).append("\n");

                    int totalBatches = 0;
                    int totalSystemQty = 0;
                    for (var item : items) {
                        String expiry = item.expiryDate() != null ? item.expiryDate().toString() : "N/A";
                        sb.append(String.format("%-30s %-15s %-12s %10d %10s %10s   ____________%n",
                                truncate(item.itemName(), 30),
                                truncate(item.batchNo() != null ? item.batchNo() : "-", 15),
                                expiry,
                                item.systemQuantity(),
                                item.mrp().toPlainString(),
                                item.purchaseRate().toPlainString()));
                        totalBatches++;
                        totalSystemQty += item.systemQuantity();
                    }
                    sb.append("─".repeat(120)).append("\n");
                    sb.append(String.format("Total: %d batches, %d system qty%n", totalBatches, totalSystemQty));
                    sb.append("\nInstructions: Print this sheet → Count physical stock → Enter in Stock Adjustment screen\n");
                    sb.append("Variance = Physical Qty - System Qty. Post adjustments via Inventory → Stock Adjustment.\n");

                    Alert reportAlert = new Alert(Alert.AlertType.INFORMATION);
                    reportAlert.setTitle("Stock Audit Sheet");
                    reportAlert.setHeaderText("Physical Stock Count Sheet — " + totalBatches + " batches");
                    javafx.scene.control.TextArea ta = new javafx.scene.control.TextArea(sb.toString());
                    ta.setEditable(false);
                    ta.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 11px;");
                    ta.setPrefWidth(900);
                    ta.setPrefHeight(550);
                    reportAlert.getDialogPane().setContent(ta);
                    reportAlert.getDialogPane().setMinWidth(950);
                    reportAlert.showAndWait();
                }));
    }

    @FXML
    private void handleOpeningStockEntry() {
        Alert info = new Alert(Alert.AlertType.INFORMATION);
        info.setTitle("Stock Carry-Forward & Opening Stock");
        info.setHeaderText("How stock is handled at Year-End");
        info.setContentText(
                "━━━━ EXISTING SYSTEM USERS ━━━━\n" +
                "✅ Your stock AUTOMATICALLY carries forward.\n" +
                "   Year-end closure only creates an audit snapshot.\n" +
                "   All item batches with quantity > 0 continue unchanged.\n" +
                "   No action is needed from you.\n\n" +
                "━━━━ MIGRATING FROM ANOTHER SOFTWARE ━━━━\n" +
                "If you are setting up for the FIRST TIME and have existing stock\n" +
                "from a previous system (Tally / Marg / manual), enter it as follows:\n\n" +
                "STEP 1: Export from your old system\n" +
                "   Export your Master Data (Items, Vendors, Customers) and Opening Stock.\n\n" +
                "STEP 2: Go to Inventory → Opening Stock / Import\n" +
                "   Use the Bulk Upload tool to import your Opening Stock CSV.\n" +
                "   This ensures your stock is migrated safely WITHOUT generating\n" +
                "   fake GST ITC or inflating Vendor Payables.\n" +
                "   Do NOT use Procurement for opening stock.\n\n" +
                "STEP 3: Verify\n" +
                "   Go to Inventory to confirm items and stock quantities."
        );
        info.getDialogPane().setMinWidth(600);
        info.getDialogPane().setMinHeight(480);
        info.showAndWait();
    }

    @FXML
    private void handleExportInventoryFromYearEnd() {
        runExport("inventory", "Export Item Master & Closing Stock",
                file -> MigrationExporter.exportInventory(file));
    }

    @FXML
    private void handleExportCustomersFromYearEnd() {
        runExport("customers", "Export Customer Balances",
                file -> MigrationExporter.exportCustomers(file));
    }

    @FXML
    private void handleExportVendorsFromYearEnd() {
        runExport("vendors", "Export Vendor Balances",
                file -> MigrationExporter.exportVendors(file));
    }

    private void runExport(String prefix, String title, ExportAction action) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.setInitialFileName("export_" + prefix + "_" + System.currentTimeMillis() + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        java.io.File file = chooser.showSaveDialog(
                financialYearComboBox.getScene().getWindow());
        if (file == null) return;

        Task<Void> task = new Task<>() {
            @Override protected Void call() throws Exception {
                action.run(file);
                return null;
            }
            @Override protected void succeeded() {
                AlertUtil.showInfo("Export Successful",
                        "Data exported to:\n" + file.getAbsolutePath());
            }
            @Override protected void failed() {
                logger.error("Export failed", getException());
                AlertUtil.showError("Export Failed",
                        "Could not export: " + getException().getMessage());
            }
        };
        AppExecutor.runTask(task);
    }

    @FunctionalInterface
    private interface ExportAction {
        void run(java.io.File file) throws Exception;
    }
}
