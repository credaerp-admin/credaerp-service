package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.service.GSTExportService;
import com.saitech.pos.service.GSTSnapshotService;
import com.saitech.pos.service.GstValidationService;
import com.saitech.pos.service.ValidationIssue;
import com.saitech.pos.util.*;
import com.saitech.pos.model.ColumnType;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.*;
import javafx.scene.control.cell.PropertyValueFactory;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.IOException;
import java.math.BigDecimal;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;

public class GstFilingController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(GstFilingController.class);

    @FXML private ComboBox<String> periodSelector;
    @FXML private TabPane mainTabPane;
    @FXML private Label statusBadge;

    // Dashboard labels
    @FXML private Label outwardTaxableLabel;
    @FXML private Label outwardTaxLabel;
    @FXML private Label inwardTaxableLabel;
    @FXML private Label inwardTaxLabel;
    @FXML private Label netLiabilityLabel;

    // Action buttons
    @FXML private Button exportJsonBtn;
    @FXML private Button uploadToGstBtn;
    @FXML private Button markFiledBtn;
    @FXML private Button lockPeriodBtn;

    // GSTR-1
    @FXML private ComboBox<String> gstr1TableSelector;
    @FXML private TextField gstr1SearchField;
    @FXML private TableView<Map<String, Object>> gstr1Table;

    // GSTR-3B
    @FXML private TableView<Map<String, Object>> gstr3bOutwardTable;
    @FXML private TableView<Map<String, Object>> gstr3bItcTable;

    // Validation
    @FXML private Label validationCountLabel;
    @FXML private TableView<ValidationIssue> validationTable;
    @FXML private TableColumn<ValidationIssue, Object> valSeverityCol;
    @FXML private TableColumn<ValidationIssue, Object> valContextCol;
    @FXML private TableColumn<ValidationIssue, Object> valRefCol;
    @FXML private TableColumn<ValidationIssue, Object> valMessageCol;

    // Upload History
    @FXML private TableView<GstUploadLog> uploadLogTable;
    @FXML private TableColumn<GstUploadLog, Object> uploadTypeCol;
    @FXML private TableColumn<GstUploadLog, Object> uploadStatusCol;
    @FXML private TableColumn<GstUploadLog, Object> uploadRefCol;
    @FXML private TableColumn<GstUploadLog, LocalDateTime> uploadTimeCol;
    @FXML private TableColumn<GstUploadLog, Void> uploadActionCol;

    // Reconciliation
    @FXML private Label reconBooksSalesLabel;
    @FXML private Label reconPortalGstr1Label;
    @FXML private Label reconSalesDiffLabel;
    @FXML private Label reconBooksPurchaseLabel;
    @FXML private Label reconPortalItcLabel;
    @FXML private Label reconPurchaseDiffLabel;

    private final TaxReportDAO taxReportDAO = new TaxReportDAO();
    private final GstFilingPeriodDAO gstFilingPeriodDAO = new GstFilingPeriodDAO();
    private final GstValidationService validationService = new GstValidationService();
    private final SaleDAO saleDAO = new SaleDAO();
    private final com.saitech.pos.dao.ExtendedReportDAO extendedReportDAO = new com.saitech.pos.dao.ExtendedReportDAO();
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private final Gstr1JsonBuilder gstr1JsonBuilder = new Gstr1JsonBuilder(taxReportDAO);
    private final Gstr3bJsonBuilder gstr3bJsonBuilder = new Gstr3bJsonBuilder(taxReportDAO);
    private final GSTSnapshotService snapshotService = new GSTSnapshotService();
    private final GSTExportService exportService = new GSTExportService();
    private final com.saitech.pos.dao.GstUploadDAO gstUploadDAO = new com.saitech.pos.dao.GstUploadDAO();
    private final com.saitech.pos.service.GSTUploadService uploadService = new com.saitech.pos.service.GSTUploadService();
    private final com.saitech.pos.service.GSTUploadQueueService uploadQueueService = new com.saitech.pos.service.GSTUploadQueueService();

    private LocalDate periodStart;
    private LocalDate periodEnd;
    private Map<String, Object> currentPeriodInfo;
    
    /**
     * Shared state for targeted navigation from Reports/Dashboard
     * 0: Dashboard, 1: GSTR-1, 2: GSTR-3B, 3: Recon, 4: Validations
     */
    public static int targetTabIndex = 0;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        setupPeriodSelector();
        setupValidationTable();
        setupUploadLogTable();
        setupGstr1TableSelector();
        setupDrillDowns();

        // Handle targeted navigation from other modules
        Platform.runLater(() -> {
            if (targetTabIndex > 0 && targetTabIndex < mainTabPane.getTabs().size()) {
                mainTabPane.getSelectionModel().select(targetTabIndex);
            }
            targetTabIndex = 0; // Reset for next time
        });
    }
    
    private void setupDrillDowns() {
        gstr1Table.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && gstr1Table.getSelectionModel().getSelectedItem() != null) {
                Map<String, Object> row = gstr1Table.getSelectionModel().getSelectedItem();
                String invoiceNo = (String) row.get("invoice_no");
                if (invoiceNo != null) {
                    showSaleDetails(invoiceNo);
                }
            }
        });
        
        gstr3bOutwardTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2) {
                AlertUtil.showInfo("Drill-down", "Please refer to the GSTR-1 Sales Register tab for itemized outward supplies.");
            }
        });
        
        gstr3bItcTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && gstr3bItcTable.getSelectionModel().getSelectedItem() != null) {
                Map<String, Object> row = gstr3bItcTable.getSelectionModel().getSelectedItem();
                String tableCode = (String) row.get("table_code");
                if ("4(A)(5)".equals(tableCode)) {
                    AlertUtil.showInfo("Drill-down", "To view Eligible ITC records, please refer to the Purchase Register for this period.");
                } else if ("4(B)".equals(tableCode)) {
                    AlertUtil.showInfo("Drill-down", "To view Reversed ITC records, please refer to the Purchase Return Register for this period.");
                }
            }
        });
    }

    private void setupPeriodSelector() {
        List<String> periods = new ArrayList<>();
        YearMonth current = YearMonth.now();
        for (int i = 0; i < 12; i++) {
            periods.add(current.minusMonths(i).toString());
        }
        periodSelector.setItems(FXCollections.observableArrayList(periods));
        periodSelector.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                YearMonth ym = YearMonth.parse(newVal);
                periodStart = ym.atDay(1);
                periodEnd = ym.atEndOfMonth();
                loadPeriodData(newVal);
            }
        });
        // Select current month by default
        periodSelector.setValue(periods.get(0));
    }

    private void setupValidationTable() {
        TableFormatUtil.configureStandardTable(validationTable);
        valSeverityCol.prefWidthProperty().bind(validationTable.widthProperty().multiply(0.15));
        valContextCol.prefWidthProperty().bind(validationTable.widthProperty().multiply(0.15));
        valRefCol.prefWidthProperty().bind(validationTable.widthProperty().multiply(0.20));
        valMessageCol.prefWidthProperty().bind(validationTable.widthProperty().multiply(0.50));

        valSeverityCol.setCellValueFactory(new PropertyValueFactory<>("severity"));
        valContextCol.setCellValueFactory(new PropertyValueFactory<>("context"));
        valRefCol.setCellValueFactory(new PropertyValueFactory<>("referenceId"));
        valMessageCol.setCellValueFactory(new PropertyValueFactory<>("message"));

        TableFormatUtil.setupRichCellFactory(valSeverityCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(valContextCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(valRefCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(valMessageCol, ColumnType.TEXT);
    }

    private void setupGstr1TableSelector() {
        gstr1TableSelector.setItems(FXCollections.observableArrayList("B2B Invoices", "B2CL (Large)", "B2CS (Small)", "Credit/Debit Notes", "HSN Summary"));
        gstr1TableSelector.setValue("B2B Invoices");
        gstr1TableSelector.valueProperty().addListener((obs, oldVal, newVal) -> loadGstr1Data());
    }

    private void loadPeriodData(String taxPeriod) {
        gstFilingPeriodDAO.upsertPeriod(taxPeriod);
        currentPeriodInfo = gstFilingPeriodDAO.getPeriod(taxPeriod);
        
        updateStatusBadge();
        loadDashboardSummary();
        loadGstr1Data();
        loadGstr3bData();
        handleRefreshRecon();
        
        // Clear previous validations
        validationTable.setItems(FXCollections.observableArrayList());
        validationCountLabel.setText("0 Issues Found");
        exportJsonBtn.setDisable(true);
        uploadToGstBtn.setDisable(true);
        markFiledBtn.setDisable(true);
        loadUploadLogs();
    }

    private void setupUploadLogTable() {
        TableFormatUtil.configureStandardTable(uploadLogTable);
        uploadTypeCol.prefWidthProperty().bind(uploadLogTable.widthProperty().multiply(0.20));
        uploadStatusCol.prefWidthProperty().bind(uploadLogTable.widthProperty().multiply(0.20));
        uploadRefCol.prefWidthProperty().bind(uploadLogTable.widthProperty().multiply(0.25));
        uploadTimeCol.prefWidthProperty().bind(uploadLogTable.widthProperty().multiply(0.20));
        uploadActionCol.prefWidthProperty().bind(uploadLogTable.widthProperty().multiply(0.15));

        uploadTypeCol.setCellValueFactory(new PropertyValueFactory<>("type"));
        uploadStatusCol.setCellValueFactory(new PropertyValueFactory<>("status"));
        uploadRefCol.setCellValueFactory(new PropertyValueFactory<>("referenceId"));
        uploadTimeCol.setCellValueFactory(new PropertyValueFactory<>("createdAt"));
        
        uploadTimeCol.setCellFactory(column -> new TableCell<>() {
            @Override
            protected void updateItem(LocalDateTime item, boolean empty) {
                super.updateItem(item, empty);
                if (empty || item == null) setText(null);
                else setText(item.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
            }
        });

        TableFormatUtil.setupRichCellFactory(uploadTypeCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(uploadStatusCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(uploadRefCol, ColumnType.TEXT);

        uploadActionCol.setCellFactory(column -> new TableCell<>() {
            private final Button retryBtn = new Button("🔄 Retry");
            {
                retryBtn.getStyleClass().add("btn-secondary");
                retryBtn.setOnAction(e -> {
                    GstUploadLog log = getTableView().getItems().get(getIndex());
                    handleRetryUpload(log);
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty) setGraphic(null);
                else {
                    GstUploadLog log = getTableView().getItems().get(getIndex());
                    retryBtn.setVisible("FAILED".equals(log.getStatus()));
                    setGraphic(retryBtn);
                    setAlignment(javafx.geometry.Pos.CENTER);
                }
            }
        });
    }

    private void loadUploadLogs() {
        String period = periodSelector.getValue();
        if (period == null) return;
        String fp = period.replace("-", "");
        AppExecutor.execute(() -> {
            List<GstUploadLog> logs = gstUploadDAO.getLogsByPeriod(fp);
            Platform.runLater(() -> uploadLogTable.setItems(FXCollections.observableArrayList(logs)));
        });
    }

    private void handleRetryUpload(GstUploadLog log) {
        uploadQueueService.processUpload(log);
        AlertUtil.showInfo("Retry Initiated", "Upload retry has been queued for background processing.");
        loadUploadLogs();
    }

    private void updateStatusBadge() {
        if (currentPeriodInfo == null) return;
        
        boolean isLocked = (Boolean) currentPeriodInfo.getOrDefault("snapshot_locked", false);
        String gstr1Status = (String) currentPeriodInfo.get("gstr1_status");
        
        if (isLocked) {
            statusBadge.setText("LOCKED");
            statusBadge.setStyle("-fx-background-color: #fee2e2; -fx-text-fill: #991b1b;");
            lockPeriodBtn.setDisable(true);
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(true);
        } else if ("FILED".equals(gstr1Status)) {
            statusBadge.setText("FILED");
            statusBadge.setStyle("-fx-background-color: #dcfce7; -fx-text-fill: #166534;");
            lockPeriodBtn.setDisable(false);
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(false);
        } else if ("EXPORTED".equals(gstr1Status)) {
            statusBadge.setText("READY");
            statusBadge.setStyle("-fx-background-color: #e0f2fe; -fx-text-fill: #075985;");
            lockPeriodBtn.setDisable(false);
            markFiledBtn.setDisable(false);
            exportJsonBtn.setDisable(false);
            uploadToGstBtn.setDisable(false);
        } else if ("GENERATED".equals(gstr1Status)) {
            statusBadge.setText("GENERATED");
            statusBadge.setStyle("-fx-background-color: #fef9c3; -fx-text-fill: #854d0e;");
            lockPeriodBtn.setDisable(true);
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(false);
            uploadToGstBtn.setDisable(false);
        } else {
            statusBadge.setText("DRAFT");
            statusBadge.setStyle("-fx-background-color: #f1f5f9; -fx-text-fill: #475569;");
            lockPeriodBtn.setDisable(true);
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(true);
            uploadToGstBtn.setDisable(true);
        }
    }

    private void loadDashboardSummary() {
        AppExecutor.execute(() -> {
            // Outward totals (Mocked aggregation from DAO for brevity)
            List<Map<String, Object>> gstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
            BigDecimal outTaxable = BigDecimal.ZERO;
            BigDecimal outTax = BigDecimal.ZERO;
            if (gstr1 != null) {
                for (Map<String, Object> r : gstr1) {
                    outTaxable = outTaxable.add((BigDecimal) r.getOrDefault("taxable_value", BigDecimal.ZERO));
                    outTax = outTax.add((BigDecimal) r.getOrDefault("igst_amount", BigDecimal.ZERO))
                                   .add((BigDecimal) r.getOrDefault("cgst_amount", BigDecimal.ZERO))
                                   .add((BigDecimal) r.getOrDefault("sgst_amount", BigDecimal.ZERO));
                }
            }
            
            final BigDecimal finalOutTaxable = outTaxable;
            final BigDecimal finalOutTax = outTax;

            Platform.runLater(() -> {
                outwardTaxableLabel.setText(String.format("%,.2f", finalOutTaxable));
                outwardTaxLabel.setText(String.format("Tax: %,.2f", finalOutTax));
                
                // For a full implementation, we'd do the same for inward/3B
                inwardTaxableLabel.setText("Check 3B");
                inwardTaxLabel.setText("Check 3B");
                netLiabilityLabel.setText(String.format("%,.2f", finalOutTax)); // Placeholder logic
            });
        });
    }

    private void showSaleDetails(String invoiceNo) {
        AppExecutor.execute(() -> {
            SaleInvoice invoice = saleDAO.getInvoiceByNo(invoiceNo);
            if (invoice != null) {
                Platform.runLater(() -> {
                    StringBuilder sb = new StringBuilder();
                    sb.append("=== SALES INVOICE DETAILS ===\n");
                    sb.append("Invoice No     : ").append(invoice.getInvoiceNo()).append("\n");
                    sb.append("Date           : ").append(invoice.getInvoiceDate() != null ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "").append("\n");
                    sb.append("Customer       : ").append(invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in").append("\n");
                    sb.append("Total Amount   : Rs. ").append(invoice.getTotalAmount()).append("\n");
                    sb.append("Tax Amount     : Rs. ").append(invoice.getTaxAmount()).append("\n");
                    sb.append("Net Amount     : Rs. ").append(invoice.getNetAmount()).append("\n\n");
                    
                    sb.append("=== ITEMS (").append(invoice.getItems() != null ? invoice.getItems().size() : 0).append(") ===\n");
                    if (invoice.getItems() != null) {
                        for (com.saitech.pos.model.SaleItem item : invoice.getItems()) {
                            sb.append(item.getItemName()).append(" | Qty: ").append(item.getQuantity())
                              .append(" | Tax: ").append(item.getTaxAmount())
                              .append(" | Net: ").append(item.getNetAmount()).append("\n");
                        }
                    }
                    
                    Alert alert = new Alert(Alert.AlertType.INFORMATION);
                    alert.setTitle("Invoice Details Drill-down");
                    alert.setHeaderText("Invoice: " + invoice.getInvoiceNo());
                    TextArea textArea = new TextArea(sb.toString());
                    textArea.setEditable(false);
                    textArea.setPrefWidth(600);
                    textArea.setPrefHeight(400);
                    textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 14px;");
                    alert.getDialogPane().setContent(textArea);
                    alert.showAndWait();
                });
            }
        });
    }

    private void loadGstr1Data() {
        String selection = gstr1TableSelector.getValue();
        if (selection == null) return;
        
        gstr1Table.getColumns().clear();
        AppExecutor.execute(() -> {
            List<Map<String, Object>> data;
            if ("B2B Invoices".equals(selection)) {
                List<Map<String, Object>> allGstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
                data = new ArrayList<>();
                if (allGstr1 != null) {
                    for (Map<String, Object> row : allGstr1) {
                        String section = (String) row.get("section");
                        if ("B2B".equals(section) || "B2BA".equals(section)) {
                            data.add(row);
                        }
                    }
                }
            } else if ("B2CL (Large)".equals(selection)) {
                List<Map<String, Object>> allGstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
                data = new ArrayList<>();
                if (allGstr1 != null) {
                    for (Map<String, Object> row : allGstr1) {
                        String section = (String) row.get("section");
                        if ("B2CL".equals(section) || "B2CLA".equals(section)) {
                            data.add(row);
                        }
                    }
                }
            } else if ("B2CS (Small)".equals(selection)) {
                List<Map<String, Object>> allGstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
                data = new ArrayList<>();
                if (allGstr1 != null) {
                    for (Map<String, Object> row : allGstr1) {
                        String section = (String) row.get("section");
                        if ("B2CS".equals(section) || "B2CSA".equals(section)) {
                            data.add(row);
                        }
                    }
                }
            } else if ("Credit/Debit Notes".equals(selection)) {
                List<Map<String, Object>> allGstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
                data = new ArrayList<>();
                if (allGstr1 != null) {
                    for (Map<String, Object> row : allGstr1) {
                        String section = (String) row.get("section");
                        if ("CDNR".equals(section) || "CDNUR".equals(section)) {
                            data.add(row);
                        }
                    }
                }
            } else if ("HSN Summary".equals(selection)) {
                data = taxReportDAO.getHSNSummary(periodStart, periodEnd);
            } else {
                data = new ArrayList<>();
            }
            
            Platform.runLater(() -> {
                if (data != null && !data.isEmpty()) {
                    Map<String, Object> firstRow = data.get(0);
                    for (String key : firstRow.keySet()) {
                        TableColumn<Map<String, Object>, String> col = new TableColumn<>(key.replace("_", " ").toUpperCase());
                        col.setCellValueFactory(cd -> new SimpleStringProperty(String.valueOf(cd.getValue().get(key))));
                        gstr1Table.getColumns().add(col);
                    }
                    gstr1Table.setItems(FXCollections.observableArrayList(data));
                } else {
                    gstr1Table.setItems(FXCollections.observableArrayList());
                }
            });
        });
    }

    private void loadGstr3bData() {
        gstr3bOutwardTable.getColumns().clear();
        gstr3bItcTable.getColumns().clear();
        
        AppExecutor.execute(() -> {
            List<Map<String, Object>> gstr3b = taxReportDAO.getGstr3bReport(periodStart, periodEnd);
            if (gstr3b == null) return;
            
            List<Map<String, Object>> outwardData = new ArrayList<>();
            List<Map<String, Object>> itcData = new ArrayList<>();
            
            BigDecimal eligibleItc = BigDecimal.ZERO;
            BigDecimal reversedItc = BigDecimal.ZERO;
            
            for (Map<String, Object> row : gstr3b) {
                String code = (String) row.get("table_code");
                if (code != null && code.startsWith("3.1")) {
                    outwardData.add(row);
                } else if (code != null && code.startsWith("4")) {
                    itcData.add(row);
                    if ("4(A)(5)".equals(code)) {
                        eligibleItc = eligibleItc.add((BigDecimal) row.getOrDefault("total_tax", BigDecimal.ZERO));
                    } else if ("4(B)".equals(code)) {
                        reversedItc = reversedItc.add((BigDecimal) row.getOrDefault("total_tax", BigDecimal.ZERO));
                    }
                }
            }
            
            final BigDecimal netItc = eligibleItc.subtract(reversedItc);
            
            Platform.runLater(() -> {
                inwardTaxLabel.setText(String.format("Net ITC: %,.2f", netItc));
                
                if (!outwardData.isEmpty()) {
                    setupDynamicTable(gstr3bOutwardTable, outwardData);
                }
                if (!itcData.isEmpty()) {
                    setupDynamicTable(gstr3bItcTable, itcData);
                }
            });
        });
    }
    
    private void setupDynamicTable(TableView<Map<String, Object>> table, List<Map<String, Object>> data) {
        TableFormatUtil.configureStandardTable(table);
        table.getColumns().clear();
        if (data == null || data.isEmpty()) return;
        Map<String, Object> firstRow = data.get(0);
        int colCount = firstRow.size();
        double ratio = 1.0 / colCount;
        
        for (String key : firstRow.keySet()) {
            ColumnType type = ColumnType.TEXT;
            if (key.contains("value") || key.contains("amount") || key.contains("tax") || key.contains("itc") || key.contains("total")) {
                type = ColumnType.AMOUNT;
            } else if (key.contains("date")) {
                type = ColumnType.DATE;
            } else if (key.contains("count") || key.contains("qty")) {
                type = ColumnType.INTEGER;
            }
            
            ReportColumnConfig<Map<String, Object>> config = new ReportColumnConfig<>(
                key.replace("_", " ").toUpperCase(),
                key,
                ratio,
                type
            );
            table.getColumns().add(TableFormatUtil.createMapColumn(config, table));
        }
        table.setItems(FXCollections.observableArrayList(data));
    }

    @FXML
    private void handleRunValidations() {
        AppExecutor.execute(() -> {
            List<ValidationIssue> issues = validationService.runValidations(periodStart, periodEnd);
            Platform.runLater(() -> {
                validationTable.setItems(FXCollections.observableArrayList(issues));
                validationCountLabel.setText(issues.size() + " Issues Found");
                
                boolean hasErrors = issues.stream().anyMatch(i -> i.getSeverity() == ValidationIssue.Severity.ERROR);
                
                exportJsonBtn.setDisable(hasErrors);
                uploadToGstBtn.setDisable(hasErrors);
                
                if (issues.isEmpty()) {
                    AlertUtil.showInfo("Validations Complete", "No issues found. Ready for export.");
                } else if (hasErrors) {
                    AlertUtil.showError("Validation Failed", "Found " + issues.size() + " issues including ERRORs. You must resolve these before filing.");
                } else {
                    AlertUtil.showWarning("Validations Complete", "Found " + issues.size() + " warnings. Please review the Validations tab. Export is allowed.");
                }
            });
        });
    }

    @FXML
    private void handleGenerateReturns() {
        if (periodStart == null) return;
        
        String period = periodSelector.getValue();
        String fp = period.replace("-", "");
        
        AppExecutor.execute(() -> {
            try {
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                
                // Generate GSTR-1 JSON
                String gstr1Json = gstr1JsonBuilder.buildGstr1Json(gstin, fp, periodStart, periodEnd);
                snapshotService.saveSnapshot(new GstReturnSnapshot(0, 0, gstin, fp, "GSTR1", gstr1Json, "DRAFT", LocalDateTime.now()));
                
                // Generate GSTR-3B JSON
                String gstr3bJson = gstr3bJsonBuilder.buildGstr3bJson(gstin, fp, periodStart, periodEnd);
                snapshotService.saveSnapshot(new GstReturnSnapshot(0, 0, gstin, fp, "GSTR3B", gstr3bJson, "DRAFT", LocalDateTime.now()));
                
                Platform.runLater(() -> {
                    gstFilingPeriodDAO.updateStatuses(period, "GENERATED", "GENERATED");
                    loadPeriodData(period);
                    AlertUtil.showInfo("Generated", "GSTR-1 and GSTR-3B JSON returns generated and snapshotted to database.");
                });
            } catch (Exception e) {
                logger.error("Failed to generate GST returns", e);
                Platform.runLater(() -> AlertUtil.showError("Generation Failed", "Could not generate returns: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleUploadToGst() {
        if (periodStart == null) return;
        String period = periodSelector.getValue();
        String fp = period.replace("-", "");

        AppExecutor.execute(() -> {
            try {
                // 1. Get GSTR-1 Snapshot
                Optional<GstReturnSnapshot> gstr1Snap = snapshotService.getLatestSnapshot(fp, "GSTR1");
                if (gstr1Snap.isEmpty()) {
                    Platform.runLater(() -> AlertUtil.showWarning("Missing Data", "Please generate returns first."));
                    return;
                }

                // 2. Create Upload Log
                GstUploadLog log = uploadService.initiateUpload(gstr1Snap.get());
                
                // 3. Process Upload
                uploadQueueService.processUpload(log);
                
                Platform.runLater(() -> {
                    AlertUtil.showInfo("Upload Initiated", "GSTR-1 upload initiated. You can track progress in the 'Upload History' tab.");
                    loadUploadLogs();
                });
            } catch (Exception e) {
                logger.error("Failed to initiate GST upload", e);
                Platform.runLater(() -> AlertUtil.showError("Upload Failed", "Could not initiate upload: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleCheckUploadStatus() {
        AppExecutor.execute(() -> {
            List<GstUploadLog> logs = uploadLogTable.getItems();
            for (GstUploadLog log : logs) {
                if ("PROCESSING".equals(log.getStatus())) {
                    uploadQueueService.checkStatus(log);
                }
            }
            Platform.runLater(() -> {
                loadUploadLogs();
                AlertUtil.showInfo("Status Sync", "Status check complete. If processed by GSTN, status will update to SUCCESS.");
            });
        });
    }

    @FXML
    private void handleExportJson() {
        if (periodStart == null) return;
        
        String period = periodSelector.getValue();
        String fp = period.replace("-", "");
        
        AppExecutor.execute(() -> {
            try {
                // Get snapshots
                Optional<GstReturnSnapshot> gstr1Snap = snapshotService.getLatestSnapshot(fp, "GSTR1");
                Optional<GstReturnSnapshot> gstr3bSnap = snapshotService.getLatestSnapshot(fp, "GSTR3B");
                
                if (gstr1Snap.isEmpty() || gstr3bSnap.isEmpty()) {
                    Platform.runLater(() -> AlertUtil.showWarning("Missing Data", "Please generate returns first."));
                    return;
                }
                
                // Export to structured local folders
                File gstr1File = exportService.exportJson(fp, "GSTR1", gstr1Snap.get().jsonData());
                File gstr3bFile = exportService.exportJson(fp, "GSTR3B", gstr3bSnap.get().jsonData());
                
                Platform.runLater(() -> {
                    gstFilingPeriodDAO.touchPortalPackExported(period);
                    loadPeriodData(period);
                    AlertUtil.showInfo("Exported", "GSTR-1 and GSTR-3B JSON exported to:\n" + gstr1File.getParentFile().getAbsolutePath());
                });
            } catch (IOException e) {
                logger.error("Failed to export GST JSON files", e);
                Platform.runLater(() -> AlertUtil.showError("Export Failed", "Could not export files: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleMarkFiled() {
        String period = periodSelector.getValue();
        String fp = period.replace("-", "");
        
        boolean confirm = AlertUtil.showConfirm("Mark as Filed", "Lock Period: " + period, "This will lock all invoices and returns for " + period + ". This action is permanent. Continue?");
        if (!confirm) return;
        
        AppExecutor.execute(() -> {
            try {
                // 1. Update Database Status
                gstFilingPeriodDAO.updateStatuses(period, "FILED", "FILED");
                snapshotService.updateStatus(fp, "FILED");
                
                // 2. Lock Transactions
                gstFilingPeriodDAO.lockTransactions(periodStart, periodEnd);
                
                // 3. Set Snapshot Lock
                gstFilingPeriodDAO.setSnapshotLocked(period, true);
                
                Platform.runLater(() -> {
                    loadPeriodData(period);
                    AlertUtil.showInfo("Filed & Locked", "Period " + period + " is now marked as FILED and all transactions are LOCKED.");
                });
            } catch (Exception e) {
                logger.error("Failed to mark period as filed", e);
                Platform.runLater(() -> AlertUtil.showError("Action Failed", "Could not complete filing/locking: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleLockPeriod() {
        String period = periodSelector.getValue();
        gstFilingPeriodDAO.setSnapshotLocked(period, true);
        loadPeriodData(period);
        AlertUtil.showInfo("Locked", "Tax period " + period + " is now permanently locked.");
    }

    @FXML
    private void handleExportGstr1() {
        // Implementation for standard Excel export
    }

    @FXML
    private void handleRefreshRecon() {
        if (periodStart == null) return;
        AppExecutor.execute(() -> {
            // Books Sales
            BigDecimal booksSales = BigDecimal.ZERO;
            List<Map<String, Object>> sales = extendedReportDAO.getSalesSummary(periodStart, periodEnd);
            if (sales != null) {
                for (Map<String, Object> r : sales) {
                    booksSales = booksSales.add((BigDecimal) r.getOrDefault("taxable_amount", BigDecimal.ZERO));
                }
            }
            List<Map<String, Object>> salesRet = extendedReportDAO.getSalesReturnSummary(periodStart, periodEnd);
            if (salesRet != null) {
                for (Map<String, Object> r : salesRet) {
                    booksSales = booksSales.subtract((BigDecimal) r.getOrDefault("taxable_amount", BigDecimal.ZERO));
                }
            }
            
            // Portal GSTR-1
            BigDecimal portalGstr1 = BigDecimal.ZERO;
            List<Map<String, Object>> gstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
            if (gstr1 != null) {
                for (Map<String, Object> r : gstr1) {
                    portalGstr1 = portalGstr1.add((BigDecimal) r.getOrDefault("taxable_value", BigDecimal.ZERO));
                }
            }
            
            // Books Purchase
            BigDecimal booksPurchase = BigDecimal.ZERO;
            List<Map<String, Object>> purchases = extendedReportDAO.getPurchaseSummary(periodStart, periodEnd);
            if (purchases != null) {
                for (Map<String, Object> r : purchases) {
                    booksPurchase = booksPurchase.add((BigDecimal) r.getOrDefault("taxable_amount", BigDecimal.ZERO));
                }
            }
            List<Map<String, Object>> purchaseRet = extendedReportDAO.getPurchaseReturnSummary(periodStart, periodEnd);
            if (purchaseRet != null) {
                for (Map<String, Object> r : purchaseRet) {
                    booksPurchase = booksPurchase.subtract((BigDecimal) r.getOrDefault("taxable_amount", BigDecimal.ZERO));
                }
            }
            
            // Portal 3B ITC
            BigDecimal portalItc = BigDecimal.ZERO;
            List<Map<String, Object>> gstr3b = taxReportDAO.getGstr3bReport(periodStart, periodEnd);
            if (gstr3b != null) {
                for (Map<String, Object> r : gstr3b) {
                    String code = (String) r.get("table_code");
                    if ("4(A)(5)".equals(code)) {
                        portalItc = portalItc.add((BigDecimal) r.getOrDefault("taxable_value", BigDecimal.ZERO)); 
                    } else if ("4(B)".equals(code)) {
                        portalItc = portalItc.subtract((BigDecimal) r.getOrDefault("taxable_value", BigDecimal.ZERO));
                    }
                }
            }
            
            final BigDecimal fBooksSales = booksSales;
            final BigDecimal fPortalGstr1 = portalGstr1;
            final BigDecimal fBooksPurchase = booksPurchase;
            final BigDecimal fPortalItc = portalItc;
            
            Platform.runLater(() -> {
                reconBooksSalesLabel.setText(String.format("%,.2f", fBooksSales));
                reconPortalGstr1Label.setText(String.format("%,.2f", fPortalGstr1));
                BigDecimal sDiff = fBooksSales.subtract(fPortalGstr1);
                reconSalesDiffLabel.setText(String.format("%,.2f", sDiff));
                if (sDiff.compareTo(BigDecimal.ZERO) != 0) reconSalesDiffLabel.setStyle("-fx-text-fill: red; -fx-font-weight: bold; -fx-font-size: 18px;");
                else reconSalesDiffLabel.setStyle("-fx-text-fill: green; -fx-font-weight: bold; -fx-font-size: 18px;");
                
                reconBooksPurchaseLabel.setText(String.format("%,.2f", fBooksPurchase));
                reconPortalItcLabel.setText(String.format("%,.2f", fPortalItc));
                BigDecimal pDiff = fBooksPurchase.subtract(fPortalItc);
                reconPurchaseDiffLabel.setText(String.format("%,.2f", pDiff));
                if (pDiff.compareTo(BigDecimal.ZERO) != 0) reconPurchaseDiffLabel.setStyle("-fx-text-fill: red; -fx-font-weight: bold; -fx-font-size: 18px;");
                else reconPurchaseDiffLabel.setStyle("-fx-text-fill: green; -fx-font-weight: bold; -fx-font-size: 18px;");
            });
        });
    }
}
