package com.saitech.pos.controller;

import com.saitech.pos.dao.YearEndDAO;
import com.saitech.pos.dao.YearEndDAO.PreFlightResult;
import com.saitech.pos.dao.YearEndDAO.YearEndResult;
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

    @FXML
    private void handleClosingStockReport() {
        YearEndResult selected = closureTable.getSelectionModel().getSelectedItem();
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
        YearEndResult selected = closureTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            AlertUtil.showError("No Selection", "Please select a closed financial year from the table.");
            return;
        }
        progressIndicator.setVisible(true);
        CompletableFuture.supplyAsync(() -> yearEndDAO.getTradingAccount(selected.closureId()))
                .thenAccept(ta -> Platform.runLater(() -> {
                    progressIndicator.setVisible(false);
                    if (ta == null) {
                        AlertUtil.showError("Error", "Could not compute Trading Account.");
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    sb.append("═══════════════════════════════════════════════════════════════\n");
                    sb.append("                   TRADING ACCOUNT — ").append(ta.financialYearLabel()).append("\n");
                    sb.append("═══════════════════════════════════════════════════════════════\n\n");
                    sb.append(String.format("  Opening Stock Value:         Rs. %15s%n", ta.openingStockValue().toPlainString()));
                    sb.append(String.format("  (+) Purchases:               Rs. %15s%n", ta.totalPurchases().toPlainString()));
                    sb.append(String.format("  (-) Purchase Returns:        Rs. %15s%n", ta.purchaseReturns().toPlainString()));
                    sb.append(String.format("  (-) Closing Stock Value:     Rs. %15s%n", ta.closingStockValue().toPlainString()));
                    sb.append("                                   ─────────────────\n");
                    sb.append(String.format("  Cost of Goods Sold (COGS):   Rs. %15s%n%n", ta.costOfGoodsSold().toPlainString()));
                    sb.append(String.format("  Sales Revenue:               Rs. %15s%n", ta.totalSales().toPlainString()));
                    sb.append(String.format("  (-) Sales Returns:           Rs. %15s%n", ta.salesReturns().toPlainString()));
                    sb.append("                                   ─────────────────\n");
                    sb.append(String.format("  Net Sales:                   Rs. %15s%n%n", ta.totalSales().subtract(ta.salesReturns()).toPlainString()));
                    sb.append("═══════════════════════════════════════════════════════════════\n");
                    sb.append(String.format("  GROSS PROFIT:                Rs. %15s%n", ta.grossProfit().toPlainString()));
                    sb.append("═══════════════════════════════════════════════════════════════\n");

                    Alert reportAlert = new Alert(Alert.AlertType.INFORMATION);
                    reportAlert.setTitle("Trading Account — " + ta.financialYearLabel());
                    reportAlert.setHeaderText("Profit & Loss Summary");
                    javafx.scene.control.TextArea textArea = new javafx.scene.control.TextArea(sb.toString());
                    textArea.setEditable(false);
                    textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 13px;");
                    textArea.setPrefWidth(650);
                    textArea.setPrefHeight(400);
                    reportAlert.getDialogPane().setContent(textArea);
                    reportAlert.getDialogPane().setMinWidth(700);
                    reportAlert.showAndWait();
                }));
    }

    @FXML
    private void handleGstAnnualSummary() {
        YearEndResult selected = closureTable.getSelectionModel().getSelectedItem();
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
                "   Use the Export buttons below (Item Master & Stock CSV).\n\n" +
                "STEP 2: Go to Procurement → New Purchase Invoice\n" +
                "   Vendor name: type 'Opening Stock' or 'Previous System'\n" +
                "   Enter each item with: Batch No, Expiry Date, Qty,\n" +
                "   Purchase Rate (your cost price), MRP.\n" +
                "   Set Tax = Exempt (no GST on opening stock entry).\n" +
                "   Save — this creates proper batch records in inventory.\n\n" +
                "STEP 3: Verify\n" +
                "   Go to Inventory to confirm items and stock quantities.\n\n" +
                "Tip: For bulk entry, use Procurement → Import from CSV."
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
