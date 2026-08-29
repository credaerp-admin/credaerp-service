package com.saitech.pos.controller;

import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.dao.GstFilingPeriodDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.ExtendedReportDAO;
import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.GstReconciliationDAO;
import com.saitech.pos.dao.GstUploadDAO;
import com.saitech.pos.dao.Gst2bImportDAO;
import com.saitech.pos.dao.GstPortalImportDAO;
import com.saitech.pos.model.GstPortalPurchaseDoc;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.model.GstUploadLog;
import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.GstReturnSnapshot;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.service.GSTUploadQueueService;
import com.saitech.pos.service.GSTUploadService;
import com.saitech.pos.util.Gstr1JsonBuilder;
import com.saitech.pos.util.Gstr3bJsonBuilder;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AuthorizationService;
import com.saitech.pos.util.Permission;
import com.saitech.pos.util.ReportTableConfigurator;
import com.saitech.pos.util.ReportColumnConfig;
import com.saitech.pos.util.TableFormatUtil;
import com.saitech.pos.model.ColumnType;
import com.saitech.pos.service.ValidationIssue;
import com.saitech.pos.service.GSTExportService;
import com.saitech.pos.service.GSTSnapshotService;
import com.saitech.pos.service.GstValidationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import javafx.scene.layout.Priority;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;

import java.util.HashMap;
import javafx.application.Platform;
import javafx.collections.FXCollections;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TabPane;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.scene.control.Tab;
import javafx.scene.control.TextField;
import javafx.scene.control.TableView;
import javafx.scene.control.TableColumn;
import javafx.scene.control.Alert;
import javafx.scene.control.TableCell;
import javafx.scene.control.TextInputDialog;
import javafx.scene.control.TextArea;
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

    @FXML
    private ComboBox<String> periodSelector;
    @FXML
    private TabPane mainTabPane;
    @FXML
    private Label statusBadge;

    // Dashboard labels
    @FXML
    private Label outwardTaxableLabel;
    @FXML
    private Label outwardTaxLabel;
    @FXML
    private Label inwardTaxableLabel;
    @FXML
    private Label inwardTaxLabel;
    @FXML
    private Label netLiabilityLabel;

    // Action buttons
    @FXML
    private Button exportJsonBtn;
    @FXML
    private Button uploadToGstBtn;
    @FXML
    private Button markFiledBtn;
    @FXML
    private Label openingItcLabel;
    @FXML
    private Button adjustItcBtn;
    @FXML
    private Button fixIssuesBtn;

    @FXML
    private Tab correctionTab;

    // GSTR-1
    @FXML
    private ComboBox<String> gstr1TableSelector;
    @FXML
    private TextField gstr1SearchField;
    @FXML
    private TableView<Map<String, Object>> gstr1Table;

    // GSTR-3B
    @FXML
    private TableView<Map<String, Object>> gstr3bOutwardTable;
    @FXML
    private TableView<Map<String, Object>> gstr3bItcTable;

    // Reconciliation
    @FXML
    private TableView<Map<String, Object>> reconDetailTable;

    // Validation
    @FXML
    private Label validationCountLabel;
    @FXML
    private TableView<ValidationIssue> validationTable;
    @FXML
    private TableColumn<ValidationIssue, Object> valSeverityCol;
    @FXML
    private TableColumn<ValidationIssue, Object> valContextCol;
    @FXML
    private TableColumn<ValidationIssue, Object> valRefCol;
    @FXML
    private TableColumn<ValidationIssue, Object> valMessageCol;

    // Upload History
    @FXML
    private TableView<GstUploadLog> uploadLogTable;
    @FXML
    private TableColumn<GstUploadLog, Object> uploadTypeCol;
    @FXML
    private TableColumn<GstUploadLog, Object> uploadStatusCol;
    @FXML
    private TableColumn<GstUploadLog, Object> uploadRefCol;
    @FXML
    private TableColumn<GstUploadLog, LocalDateTime> uploadTimeCol;
    @FXML
    private TableColumn<GstUploadLog, Void> uploadActionCol;

    // Reconciliation
    @FXML
    private Label reconBooksSalesLabel;
    @FXML
    private Label reconPortalGstr1Label;
    @FXML
    private Label reconSalesDiffLabel;
    @FXML
    private Label reconBooksPurchaseLabel;
    @FXML
    private Label reconPortalItcLabel;
    @FXML
    private Label reconPortalItcHintLabel;
    @FXML
    private Label reconPurchaseDiffLabel;

    private final TaxReportDAO taxReportDAO = new TaxReportDAO();
    private final GstFilingPeriodDAO gstFilingPeriodDAO = new GstFilingPeriodDAO();
    private final GstValidationService validationService = new GstValidationService();
    private final SaleDAO saleDAO = new SaleDAO();
    private final ExtendedReportDAO extendedReportDAO = new ExtendedReportDAO();
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private final GstReconciliationDAO reconciliationDAO = new GstReconciliationDAO();
    private final com.saitech.pos.service.CADashboardService dashboardService = new com.saitech.pos.service.CADashboardService();
    private final Gstr1JsonBuilder gstr1JsonBuilder = new Gstr1JsonBuilder(taxReportDAO);
    private final Gstr3bJsonBuilder gstr3bJsonBuilder = new Gstr3bJsonBuilder(taxReportDAO);
    private final GSTSnapshotService snapshotService = new GSTSnapshotService();
    private final GSTExportService exportService = new GSTExportService();
    private final GstUploadDAO gstUploadDAO = new GstUploadDAO();
    private final GSTUploadService uploadService = new GSTUploadService();
    private final GSTUploadQueueService uploadQueueService = new GSTUploadQueueService();

    private LocalDate periodStart;
    private LocalDate periodEnd;
    private Map<String, Object> currentPeriodInfo;

    /**
     * Shared state for targeted navigation from Reports/Dashboard
     * 0: Dashboard, 1: GSTR-1, 2: GSTR-3B, 3: Recon, 4: Validations
     */
    public static int targetTabIndex = 0;

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL location, ResourceBundle resources) {
        if (!AuthorizationService.requirePermission(Permission.GST_FILING, rootPane)) return;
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

        // Enforce grow priorities for full workspace utilization
        VBox.setVgrow(gstr1Table, Priority.ALWAYS);
        VBox.setVgrow(gstr3bOutwardTable, Priority.ALWAYS);
        VBox.setVgrow(gstr3bItcTable, Priority.ALWAYS);
        VBox.setVgrow(validationTable, Priority.ALWAYS);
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
                AlertUtil.showInfo("Drill-down",
                        "Please refer to the GSTR-1 Sales Register tab for itemized outward supplies.");
            }
        });

        gstr3bItcTable.setOnMouseClicked(event -> {
            if (event.getClickCount() == 2 && gstr3bItcTable.getSelectionModel().getSelectedItem() != null) {
                Map<String, Object> row = gstr3bItcTable.getSelectionModel().getSelectedItem();
                String tableCode = (String) row.get("table_code");
                if ("4(A)(5)".equals(tableCode)) {
                    AlertUtil.showInfo("Drill-down",
                            "To view Eligible ITC records, please refer to the Purchase Register for this period.");
                } else if ("4(B)".equals(tableCode)) {
                    AlertUtil.showInfo("Drill-down",
                            "To view Reversed ITC records, please refer to the Purchase Return Register for this period.");
                }
            }
        });
    }

    private void setupPeriodSelector() {
        List<String> periods = new ArrayList<>();
        YearMonth current = YearMonth.now();
        
        // 1. Monthly (last 12 months)
        for (int i = 0; i < 12; i++) {
            periods.add(current.minusMonths(i).toString());
        }
        
        // 2. Quarterly (last 4 quarters)
        int year = current.getYear();
        for (int i = 0; i < 4; i++) {
            periods.add(year + "-Q1");
            periods.add(year + "-Q2");
            periods.add(year + "-Q3");
            periods.add(year + "-Q4");
            year--;
        }
        
        // 3. Yearly (last 2 FY)
        year = current.getYear();
        periods.add(year + "-FY");
        periods.add((year - 1) + "-FY");

        periodSelector.setItems(FXCollections.observableArrayList(periods));
        
        periodSelector.setConverter(new javafx.util.StringConverter<String>() {
            @Override
            public String toString(String object) {
                if (object == null) return null;
                if (object.endsWith("-Q1")) return object + " (Apr-Jun)";
                if (object.endsWith("-Q2")) return object + " (Jul-Sep)";
                if (object.endsWith("-Q3")) return object + " (Oct-Dec)";
                if (object.endsWith("-Q4")) return object.substring(0,4) + "-Q4 (Jan-Mar)";
                if (object.endsWith("-FY")) return "FY " + object.substring(0,4) + "-" + (Integer.parseInt(object.substring(0,4))+1);
                return object;
            }
            @Override
            public String fromString(String string) {
                return string;
            }
        });

        periodSelector.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                updatePeriodDates(newVal);
                if (periodStart != null && periodEnd != null) {
                    loadPeriodData(newVal);
                }
            }
        });
        // Select current month by default
        periodSelector.setValue(periods.get(0));
    }

    private void updatePeriodDates(String newVal) {
        if (newVal.endsWith("-Q1")) {
            int y = Integer.parseInt(newVal.substring(0,4));
            periodStart = LocalDate.of(y, 4, 1);
            periodEnd = LocalDate.of(y, 6, 30);
        } else if (newVal.endsWith("-Q2")) {
            int y = Integer.parseInt(newVal.substring(0,4));
            periodStart = LocalDate.of(y, 7, 1);
            periodEnd = LocalDate.of(y, 9, 30);
        } else if (newVal.endsWith("-Q3")) {
            int y = Integer.parseInt(newVal.substring(0,4));
            periodStart = LocalDate.of(y, 10, 1);
            periodEnd = LocalDate.of(y, 12, 31);
        } else if (newVal.endsWith("-Q4")) {
            int y = Integer.parseInt(newVal.substring(0,4));
            periodStart = LocalDate.of(y+1, 1, 1);
            periodEnd = LocalDate.of(y+1, 3, 31);
        } else if (newVal.endsWith("-FY")) {
            int y = Integer.parseInt(newVal.substring(0,4));
            periodStart = LocalDate.of(y, 4, 1);
            periodEnd = LocalDate.of(y+1, 3, 31);
        } else {
            YearMonth ym = YearMonth.parse(newVal);
            periodStart = ym.atDay(1);
            periodEnd = ym.atEndOfMonth();
        }
    }

    private String getFp() {
        if (periodEnd != null) {
            return periodEnd.format(java.time.format.DateTimeFormatter.ofPattern("yyyyMM"));
        }
        return periodSelector.getValue().replace("-", "");
    }

    private String getFpLegacy() {
        if (periodEnd != null) {
            return periodEnd.format(java.time.format.DateTimeFormatter.ofPattern("MMyyyy"));
        }
        String p = periodSelector.getValue();
        if (p.length() >= 7) return p.substring(5, 7) + p.substring(0, 4);
        return p;
    }

    private String getNextPeriod(String current) {
        if (current.endsWith("-Q1")) return current.substring(0,4) + "-Q2";
        if (current.endsWith("-Q2")) return current.substring(0,4) + "-Q3";
        if (current.endsWith("-Q3")) return current.substring(0,4) + "-Q4";
        if (current.endsWith("-Q4")) return (Integer.parseInt(current.substring(0,4)) + 1) + "-Q1";
        if (current.endsWith("-FY")) return (Integer.parseInt(current.substring(0,4)) + 1) + "-FY";
        try {
            java.time.YearMonth ym = java.time.YearMonth.parse(current);
            return ym.plusMonths(1).toString();
        } catch (Exception e) {
            if (periodStart != null) return periodStart.plusMonths(1).format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
            return current;
        }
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
        gstr1TableSelector.setItems(FXCollections.observableArrayList("B2B Invoices", "B2CL (Large)", "B2CS (Small)",
                "Credit/Debit Notes", "HSN Summary"));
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
                if (empty || item == null)
                    setText(null);
                else
                    setText(item.format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")));
            }
        });

        TableFormatUtil.setupRichCellFactory(uploadTypeCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(uploadStatusCol, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(uploadRefCol, ColumnType.TEXT);

        // Update header to be more intuitive for CAs
        uploadRefCol.setText("ARN / REFERENCE");

        uploadActionCol.setCellFactory(column -> new TableCell<>() {
            private final Button actionBtn = new Button("✔ Mark Success");
            {
                actionBtn.getStyleClass().setAll("button", "btn-success");
                actionBtn.setOnAction(e -> {
                    GstUploadLog log = getTableView().getItems().get(getIndex());
                    if ("PENDING".equals(log.getStatus())) {
                        handleMarkUploadSuccess(log);
                    }
                });
            }

            @Override
            protected void updateItem(Void item, boolean empty) {
                super.updateItem(item, empty);
                if (empty)
                    setGraphic(null);
                else {
                    GstUploadLog log = getTableView().getItems().get(getIndex());
                    if ("PENDING".equals(log.getStatus())) {
                        setGraphic(actionBtn);
                        setAlignment(javafx.geometry.Pos.CENTER);
                    } else {
                        setGraphic(null);
                    }
                }
            }
        });
    }

    private void loadUploadLogs() {
        String period = periodSelector.getValue();
        if (period == null || period.length() < 7) {
            logger.warn("[Upload History] Invalid period: {}", period);
            return;
        }
        // Support both YYYYMM and MMYYYY formats for backward compatibility
        String fp = getFp(); // YYYYMM (e.g., 202605)
        String fpLegacy = getFpLegacy(); // MMYYYY (e.g., 052026)

        AppExecutor.execute(() -> {
            List<GstUploadLog> logs = gstUploadDAO.getLogsByPeriod(fp);
            // Also fetch legacy format logs if current format returns empty
            if (logs.isEmpty()) {
                logs = gstUploadDAO.getLogsByPeriod(fpLegacy);
            }
            final List<GstUploadLog> finalLogs = logs;
            logger.info("[Upload History] Loaded {} logs for period {} (formats: {}/{})",
                    finalLogs.size(), period, fp, fpLegacy);
            Platform.runLater(() -> {
                uploadLogTable.setItems(FXCollections.observableArrayList(finalLogs));
            });
        });
    }

    private void handleMarkUploadSuccess(GstUploadLog log) {
        boolean confirm = AlertUtil.showConfirm("Confirm Upload Success", 
            "Mark this upload as SUCCESS and permanently close the tax period?", 
            "This will lock all transactions for the period.");
        
        if (!confirm) return;

        AppExecutor.execute(() -> {
            try {
                // Update log status
                gstUploadDAO.updateStatus(log.getId(), "SUCCESS", log.getReferenceId(), null);

                // Lock period and transactions
                String period = periodSelector.getValue();
                String fp = getFp();
                
                gstFilingPeriodDAO.updateStatuses(period, "FILED", "FILED");
                if (log.getReferenceId() != null && !log.getReferenceId().isEmpty()) {
                    gstFilingPeriodDAO.updateArn(period, log.getReferenceId());
                }
                snapshotService.updateStatus(fp, "FILED");
                gstFilingPeriodDAO.lockTransactions(periodStart, periodEnd);

                Platform.runLater(() -> {
                    AlertUtil.showInfo("Success", "Tax period successfully closed and locked.");
                    loadUploadLogs();
                    loadPeriodData(period);
                });
            } catch (Exception e) {
                logger.error("Failed to mark upload as success", e);
                Platform.runLater(() -> AlertUtil.showError("Error", "Could not update status: " + e.getMessage()));
            }
        });
    }

    private void updateStatusBadge() {
        if (currentPeriodInfo == null)
            return;

        boolean isLocked = (Boolean) currentPeriodInfo.getOrDefault("snapshot_locked", false);
        String gstr1Status = (String) currentPeriodInfo.get("gstr1_status");

        if (isLocked) {
            statusBadge.setText("LOCKED");
            statusBadge.setStyle("-fx-background-color: #fee2e2; -fx-text-fill: #991b1b;");
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(true);
        } else if ("FILED".equals(gstr1Status)) {
            statusBadge.setText("FILED");
            statusBadge.setStyle("-fx-background-color: #dcfce7; -fx-text-fill: #166534;");
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(false);
        } else if ("EXPORTED".equals(gstr1Status)) {
            statusBadge.setText("READY");
            statusBadge.setStyle("-fx-background-color: #e0f2fe; -fx-text-fill: #075985;");
            markFiledBtn.setDisable(false);
            exportJsonBtn.setDisable(false);
            uploadToGstBtn.setDisable(false);
        } else if ("GENERATED".equals(gstr1Status)) {
            statusBadge.setText("GENERATED");
            statusBadge.setStyle("-fx-background-color: #fef9c3; -fx-text-fill: #854d0e;");
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(false);
            uploadToGstBtn.setDisable(false);
        } else {
            statusBadge.setText("DRAFT");
            statusBadge.setStyle("-fx-background-color: #f1f5f9; -fx-text-fill: #475569;");
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(true);
            uploadToGstBtn.setDisable(true);
        }
    }

    private void loadDashboardSummary() {
        String period = periodSelector.getValue();
        if (period == null)
            return;

        AppExecutor.execute(() -> {
            try {
                java.time.YearMonth ym = java.time.YearMonth.parse(period);
                java.time.LocalDate start = ym.atDay(1);
                java.time.LocalDate end = ym.atEndOfMonth();

                com.saitech.pos.dto.DashboardSummary summary = dashboardService.getSummary(start, end);

                Platform.runLater(() -> {
                    outwardTaxableLabel.setText(String.format("₹ %,.2f", summary.getTotalSales()));
                    outwardTaxLabel.setText(String.format("Tax: %,.2f", summary.getOutputTax()));
                    inwardTaxableLabel.setText(String.format("₹ %,.2f", summary.getTotalPurchase()));
                    inwardTaxLabel.setText(String.format("Tax: %,.2f", summary.getItcAvailable()));
                    netLiabilityLabel.setText(String.format("₹ %,.2f", summary.getNetPayable()));
                    if (openingItcLabel != null) {
                        openingItcLabel.setText(String.format("Opening ITC: ₹ %,.2f", summary.getOpeningItc()));
                    }

                    if (summary.getArn() != null && !summary.getArn().isEmpty()) {
                        updateStatusBadge();
                    }
                });
            } catch (Exception e) {
                logger.error("Failed to load dashboard summary", e);
            }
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
                    sb.append("Date           : ")
                            .append(invoice.getInvoiceDate() != null
                                    ? invoice.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm"))
                                    : "")
                            .append("\n");
                    sb.append("Customer       : ")
                            .append(invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in")
                            .append("\n");
                    sb.append("Total Amount   : Rs. ").append(invoice.getTotalAmount()).append("\n");
                    sb.append("Tax Amount     : Rs. ").append(invoice.getTaxAmount()).append("\n");
                    sb.append("Net Amount     : Rs. ").append(invoice.getNetAmount()).append("\n\n");

                    sb.append("=== ITEMS (").append(invoice.getItems() != null ? invoice.getItems().size() : 0)
                            .append(") ===\n");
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
        if (selection == null)
            return;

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
                gstr1Table.getColumns().clear();
                if (data != null && !data.isEmpty()) {
                    gstr1Table.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
                    TableFormatUtil.configureStandardTable(gstr1Table);

                    // ── Section-aware GST portal column definitions ─────────────────────────────
                    // Keys MUST match mapGstResultSet() output in TaxReportDAO
                    record GstrCol(String header, String key, double ratio, ColumnType type) {}

                    List<GstrCol> columns;
                    if ("B2B Invoices".equals(selection) || "B2CL (Large)".equals(selection)) {
                        columns = List.of(
                            new GstrCol("GSTIN",                  "gstin",                0.16, ColumnType.TEXT),
                            new GstrCol("RECIPIENT NAME",         "recipient_name",        0.18, ColumnType.TEXT),
                            new GstrCol("INVOICE NO",             "invoice_no",            0.12, ColumnType.TEXT),
                            new GstrCol("INVOICE DATE",           "invoice_date",          0.10, ColumnType.DATE),
                            new GstrCol("INVOICE VALUE",          "total_invoice_value",   0.10, ColumnType.AMOUNT),
                            new GstrCol("POS STATE",              "pos_state",             0.08, ColumnType.TEXT),
                            new GstrCol("REVERSE CHARGE",         "reverse_charge",        0.07, ColumnType.TEXT),
                            new GstrCol("INV TYPE",               "invoice_type",          0.07, ColumnType.TEXT),
                            new GstrCol("RATE (%)",               "rate",                  0.06, ColumnType.AMOUNT),
                            new GstrCol("TAXABLE VALUE",          "taxable_value",         0.10, ColumnType.AMOUNT),
                            new GstrCol("IGST",                   "total_igst",            0.09, ColumnType.AMOUNT),
                            new GstrCol("CGST",                   "total_cgst",            0.09, ColumnType.AMOUNT),
                            new GstrCol("SGST/UTGST",             "total_sgst",            0.09, ColumnType.AMOUNT),
                            new GstrCol("CESS",                   "cess_amount",           0.07, ColumnType.AMOUNT)
                        );
                    } else if ("B2CS (Small)".equals(selection)) {
                        columns = List.of(
                            new GstrCol("TYPE",                   "supply_nature",         0.10, ColumnType.TEXT),
                            new GstrCol("POS STATE",              "pos_state",             0.10, ColumnType.TEXT),
                            new GstrCol("RATE (%)",               "rate",                  0.08, ColumnType.AMOUNT),
                            new GstrCol("TAXABLE VALUE",          "taxable_value",         0.14, ColumnType.AMOUNT),
                            new GstrCol("IGST",                   "total_igst",            0.12, ColumnType.AMOUNT),
                            new GstrCol("CGST",                   "total_cgst",            0.12, ColumnType.AMOUNT),
                            new GstrCol("SGST/UTGST",             "total_sgst",            0.12, ColumnType.AMOUNT),
                            new GstrCol("CESS",                   "cess_amount",           0.10, ColumnType.AMOUNT),
                            new GstrCol("TOTAL TAX",              "total_tax",             0.12, ColumnType.AMOUNT)
                        );
                    } else if ("Credit/Debit Notes".equals(selection)) {
                        columns = List.of(
                            new GstrCol("SECTION",                "section",               0.07, ColumnType.TEXT),
                            new GstrCol("GSTIN",                  "gstin",                0.14, ColumnType.TEXT),
                            new GstrCol("RECIPIENT NAME",         "recipient_name",        0.16, ColumnType.TEXT),
                            new GstrCol("NOTE NO",                "invoice_no",            0.10, ColumnType.TEXT),
                            new GstrCol("NOTE DATE",              "invoice_date",          0.09, ColumnType.DATE),
                            new GstrCol("ORIGINAL INVOICE",       "original_invoice_no",   0.10, ColumnType.TEXT),
                            new GstrCol("ORIGINAL DATE",          "original_invoice_date", 0.09, ColumnType.DATE),
                            new GstrCol("RATE (%)",               "rate",                  0.06, ColumnType.AMOUNT),
                            new GstrCol("TAXABLE VALUE",          "taxable_value",         0.10, ColumnType.AMOUNT),
                            new GstrCol("IGST",                   "total_igst",            0.08, ColumnType.AMOUNT),
                            new GstrCol("CGST",                   "total_cgst",            0.08, ColumnType.AMOUNT),
                            new GstrCol("SGST/UTGST",             "total_sgst",            0.08, ColumnType.AMOUNT),
                            new GstrCol("CESS",                   "cess_amount",           0.05, ColumnType.AMOUNT)
                        );
                    } else if ("HSN Summary".equals(selection)) {
                        // HSN data comes from getHSNSummary — different DAO method, different keys
                        columns = List.of(
                            new GstrCol("CLASS",                  "classification",        0.06, ColumnType.TEXT),
                            new GstrCol("HSN/SAC CODE",           "hsn",                   0.10, ColumnType.TEXT),
                            new GstrCol("DESCRIPTION",            "hsn_description",       0.22, ColumnType.TEXT),
                            new GstrCol("UQC",                    "uqc",                   0.06, ColumnType.TEXT),
                            new GstrCol("TOTAL QUANTITY",         "total_pieces",          0.08, ColumnType.QTY),
                            new GstrCol("TOTAL VALUE",            "total",                 0.10, ColumnType.AMOUNT),
                            new GstrCol("TAXABLE VALUE",          "taxable_value",         0.10, ColumnType.AMOUNT),
                            new GstrCol("IGST",                   "igst",                  0.09, ColumnType.AMOUNT),
                            new GstrCol("CGST",                   "cgst",                  0.09, ColumnType.AMOUNT),
                            new GstrCol("SGST/UTGST",             "sgst",                  0.09, ColumnType.AMOUNT),
                            new GstrCol("CESS",                   "cess_amount",           0.01, ColumnType.AMOUNT)
                        );
                    } else {
                        // Fallback for future sections
                        columns = List.of(
                            new GstrCol("SECTION",      "section",        0.10, ColumnType.TEXT),
                            new GstrCol("INVOICE NO",   "invoice_no",     0.15, ColumnType.TEXT),
                            new GstrCol("DATE",         "invoice_date",   0.10, ColumnType.DATE),
                            new GstrCol("TAXABLE",      "taxable_value",  0.15, ColumnType.AMOUNT),
                            new GstrCol("CGST",         "total_cgst",     0.12, ColumnType.AMOUNT),
                            new GstrCol("SGST",         "total_sgst",     0.12, ColumnType.AMOUNT),
                            new GstrCol("IGST",         "total_igst",     0.12, ColumnType.AMOUNT),
                            new GstrCol("TOTAL TAX",    "total_tax",      0.14, ColumnType.AMOUNT)
                        );
                    }

                    // Build columns — only show columns whose key exists in the first data row
                    Map<String, Object> firstRow = data.getFirst();
                    for (GstrCol c : columns) {
                        if (!firstRow.containsKey(c.key())) continue; // Skip if key missing from DAO
                        var col = ReportTableConfigurator.buildMapColumn(c.header(), c.key(), c.ratio(), c.type(), gstr1Table);
                        TableFormatUtil.setupWrappingHeader(col);
                        gstr1Table.getColumns().add(col);
                    }

                    gstr1Table.setItems(FXCollections.observableArrayList(data));
                } else {
                    gstr1Table.setItems(FXCollections.observableArrayList());
                    gstr1Table.setPlaceholder(new Label("No data found for this section in the selected period."));
                }
            });
        });
    }

    private void loadGstr3bData() {
        gstr3bOutwardTable.getColumns().clear();
        gstr3bItcTable.getColumns().clear();

        AppExecutor.execute(() -> {
            List<Map<String, Object>> gstr3b = taxReportDAO.getGstr3bReport(periodStart, periodEnd,
                    periodSelector.getValue());
            if (gstr3b == null)
                return;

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
        if (data == null || data.isEmpty())
            return;

        // Check if this is a GSTR-3B table (has table_code + metric columns)
        Map<String, Object> firstRow = data.get(0);
        boolean isGstr3b = firstRow.containsKey("table_code") && firstRow.containsKey("metric");

        if (isGstr3b) {
            // Explicit column definitions for GSTR-3B with balanced proportional widths (total = 1.0)
            // METRIC column is reduced to allow wrapping, and ALL columns are forced proportional 
            // to ensure they fit in a single view point without horizontal scrolling.
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("TABLE", "table_code", 0.07, ColumnType.TEXT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("METRIC / DESCRIPTION", "metric", 0.28, ColumnType.TEXT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("TAXABLE VALUE", "taxable_value", 0.12, ColumnType.AMOUNT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("IGST", "igst", 0.11, ColumnType.AMOUNT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("CGST", "cgst", 0.11, ColumnType.AMOUNT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("SGST/UTGST", "sgst", 0.11, ColumnType.AMOUNT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("TOTAL TAX", "total_tax", 0.11, ColumnType.AMOUNT), table));
            table.getColumns().add(TableFormatUtil.createMapColumn(new ReportColumnConfig<>("REMARKS", "note", 0.09, ColumnType.TEXT), table));
        } else {
            // Generic fallback for other dynamic tables
            List<ReportColumnConfig<Map<String, Object>>> configs = new ArrayList<>();
            double totalWeight = 0;
            for (String key : firstRow.keySet()) {
                double weight = 1.0;
                totalWeight += weight;

                ColumnType type = ColumnType.TEXT;
                if (key.contains("value") || key.contains("amount") || key.contains("tax") || key.contains("itc")
                        || key.contains("total")) {
                    type = ColumnType.AMOUNT;
                } else if (key.contains("date")) {
                    type = ColumnType.DATE;
                } else if (key.contains("count") || key.contains("qty")) {
                    type = ColumnType.INTEGER;
                }
                configs.add(new ReportColumnConfig<>(key.replace("_", " ").toUpperCase(), key, weight, type));
            }

            for (ReportColumnConfig<Map<String, Object>> config : configs) {
                config.setWidthRatio(config.getWidthRatio() / totalWeight);
                table.getColumns().add(TableFormatUtil.createConstrainedMapColumn(config, table));
            }
        }
        table.setItems(FXCollections.observableArrayList(data));
    }

    private void addCol(TableView<Map<String, Object>> table, String header, String key, double ratio,
            ColumnType type) {
        table.getColumns().add(ReportTableConfigurator.buildMapColumn(header, key, ratio, type, table));
    }

    @FXML
    private void handleAdjustItc() {
        String period = periodSelector.getValue();
        if (period == null || period.isEmpty()) return;
        
        TextInputDialog dialog = new TextInputDialog("0.00");
        dialog.setTitle("Set Opening ITC");
        dialog.setHeaderText("Opening ITC Balance for " + period);
        dialog.setContentText("Enter opening ITC amount:");
        
        dialog.showAndWait().ifPresent(amountStr -> {
            try {
                java.math.BigDecimal amount = new java.math.BigDecimal(amountStr);
                gstFilingPeriodDAO.setOpeningItc(period, amount);
                loadPeriodData(period);
            } catch (Exception e) {
                AlertUtil.showError("Invalid Amount", "Please enter a valid number.");
            }
        });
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

                if (fixIssuesBtn != null) {
                    fixIssuesBtn.setDisable(issues.isEmpty());
                }

                if (issues.isEmpty()) {
                    AlertUtil.showInfo("Validations Complete", "No issues found. Ready for export.");
                } else if (hasErrors) {
                    AlertUtil.showError("Validation Failed", "Found " + issues.size()
                            + " issues including ERRORs. You must resolve these before filing.");
                } else {
                    AlertUtil.showWarning("Validations Complete", "Found " + issues.size()
                            + " warnings. Please review the Validations tab. Export is allowed.");
                }
            });
        });
    }

    @FXML
    private void handleFixIssues() {
        if (correctionTab != null) {
            mainTabPane.getSelectionModel().select(correctionTab);
        }
    }

    @FXML
    private void handleGenerateReturns() {
        if (periodStart == null)
            return;

        String period = periodSelector.getValue();
        String fp = getFp();

        AppExecutor.execute(() -> {
            try {
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";

                // Generate GSTR-1 JSON
                String gstr1Json = gstr1JsonBuilder.buildGstr1Json(gstin, fp, periodStart, periodEnd);
                snapshotService.saveSnapshot(
                        new GstReturnSnapshot(0, 0, gstin, fp, "GSTR1", gstr1Json, "DRAFT", LocalDateTime.now()));

                // Generate GSTR-3B JSON
                String gstr3bJson = gstr3bJsonBuilder.buildGstr3bJson(gstin, fp, periodStart, periodEnd, period);
                snapshotService.saveSnapshot(
                        new GstReturnSnapshot(0, 0, gstin, fp, "GSTR3B", gstr3bJson, "DRAFT", LocalDateTime.now()));

                Platform.runLater(() -> {
                    gstFilingPeriodDAO.updateStatuses(period, "GENERATED", "GENERATED");
                    loadPeriodData(period);
                    AlertUtil.showInfo("Generated",
                            "GSTR-1 and GSTR-3B JSON returns generated and snapshotted to database.");
                });
            } catch (Exception e) {
                logger.error("Failed to generate GST returns", e);
                Platform.runLater(() -> AlertUtil.showError("Generation Failed",
                        "Could not generate returns: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleUploadToGst() {
        if (periodStart == null) return;
        String period = periodSelector.getValue();
        String fp = getFp();

        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Log GST Upload");
        dialog.setHeaderText("Manual GST Portal Upload");
        dialog.setContentText("Please enter the Reference Number (ARN) obtained from the GST Portal:");

        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty()) return;
        
        String refNo = result.get().trim();
        if (refNo.isEmpty()) {
            AlertUtil.showWarning("Input Required", "Reference Number cannot be empty.");
            return;
        }

        AppExecutor.execute(() -> {
            try {
                Optional<GstReturnSnapshot> gstr1Snap = snapshotService.getLatestSnapshot(fp, "GSTR1");
                if (gstr1Snap.isEmpty()) {
                    Platform.runLater(() -> AlertUtil.showWarning("Missing Data", "Please generate returns first."));
                    return;
                }

                GstUploadLog log = GstUploadLog.builder()
                        .gstin(gstr1Snap.get().gstin())
                        .period(fp)
                        .type(gstr1Snap.get().type())
                        .status("PENDING")
                        .referenceId(refNo)
                        .build();
                gstUploadDAO.saveLog(log);

                Platform.runLater(() -> {
                    AlertUtil.showInfo("Upload Logged",
                            "Upload reference saved. Please verify the status on the GST portal later and update it in the 'Upload History' tab.");
                    loadUploadLogs();
                });
            } catch (Exception e) {
                logger.error("Failed to log manual GST upload", e);
                Platform.runLater(() -> AlertUtil.showError("Upload Failed", "Could not save upload log: " + e.getMessage()));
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
                AlertUtil.showInfo("Status Sync",
                        "Status check complete. If processed by GSTN, status will update to SUCCESS.");
            });
        });
    }

    @FXML
    private void handleExportJson() {
        if (periodStart == null)
            return;

        String period = periodSelector.getValue();
        String fp = getFp();

        AppExecutor.execute(() -> {
            try {
                // Get snapshots
                Optional<GstReturnSnapshot> gstr1Snap = snapshotService.getLatestSnapshot(fp, "GSTR1");
                Optional<GstReturnSnapshot> gstr3bSnap = snapshotService.getLatestSnapshot(fp, "GSTR3B");

                if (gstr1Snap.isEmpty() || gstr3bSnap.isEmpty()) {
                    Platform.runLater(() -> AlertUtil.showWarning("Missing Data", "Please generate returns first."));
                    return;
                }

                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";

                // Export to structured local folders
                File gstr1File = exportService.exportJson(fp, "GSTR1", gstr1Snap.get().jsonData());
                File gstr3bFile = exportService.exportJson(fp, "GSTR3B", gstr3bSnap.get().jsonData());

                // Log manual export event
                gstUploadDAO.saveLog(GstUploadLog.builder()
                        .gstin(gstin)
                        .period(fp)
                        .type("MANUAL_JSON_EXPORT")
                        .status("SUCCESS")
                        .referenceId("MANUAL EXPORT")
                        .createdAt(LocalDateTime.now())
                        .build());

                Platform.runLater(() -> {
                    gstFilingPeriodDAO.touchPortalPackExported(period);
                    loadPeriodData(period);
                    AlertUtil.showInfo("Exported",
                            "GSTR-1 and GSTR-3B JSON exported to:\n" + gstr1File.getParentFile().getAbsolutePath());
                });
            } catch (IOException e) {
                logger.error("Failed to export GST JSON files", e);
                Platform.runLater(
                        () -> AlertUtil.showError("Export Failed", "Could not export files: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleMarkFiled() {
        String period = periodSelector.getValue();
        String fp = getFp();

        // 1. Prompt for ARN (Application Reference Number) - Audit Requirement
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Mark as Filed");
        dialog.setHeaderText("Filing Confirmation: " + period);
        dialog.setContentText("Please enter the Application Reference Number (ARN) from the GST Portal:");

        Optional<String> result = dialog.showAndWait();
        if (result.isEmpty())
            return; // User cancelled

        String arn = result.get().trim();

        boolean confirm = AlertUtil.showConfirm("Confirm Final Lock",
                "Marking this period as FILED will permanently lock all " + period + " transactions.",
                "This will also calculate and carry forward any excess ITC to the next period. Continue?");
        if (!confirm)
            return;

        AppExecutor.execute(() -> {
            try {
                // 2. Calculate ITC Carry Forward
                com.saitech.pos.service.CADashboardService dashboardService = new com.saitech.pos.service.CADashboardService();
                com.saitech.pos.dto.DashboardSummary summary = dashboardService.getSummary(periodStart, periodEnd);

                BigDecimal totalItc = summary.getItcAvailable().add(summary.getOpeningItc());
                BigDecimal netLiability = summary.getOutputTax()
                        .subtract(totalItc)
                        .add(summary.getItcReversed());

                BigDecimal excessItc = netLiability.compareTo(BigDecimal.ZERO) < 0 ? netLiability.abs()
                        : BigDecimal.ZERO;

                String nextPeriod = getNextPeriod(period);

                // 3. Update Database Status & Save ARN
                gstFilingPeriodDAO.updateStatuses(period, "FILED", "FILED");
                if (!arn.isEmpty()) {
                    gstFilingPeriodDAO.updateArn(period, arn);
                }
                snapshotService.updateStatus(fp, "FILED");

                // 4. Lock Transactions
                gstFilingPeriodDAO.lockTransactions(periodStart, periodEnd);
                gstFilingPeriodDAO.setSnapshotLocked(period, true);

                // 5. Trigger Carry Forward if applicable
                if (excessItc.compareTo(BigDecimal.ZERO) > 0) {
                    gstFilingPeriodDAO.carryForwardItc(period, nextPeriod, excessItc);
                    logger.info("ITC Carry Forward triggered: {} from {} to {}", excessItc, period, nextPeriod);
                }

                // 6. Log filing confirmation
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                gstUploadDAO.saveLog(GstUploadLog.builder()
                        .gstin(gstin)
                        .period(fp)
                        .type("PORTAL_FILING_CONFIRMED")
                        .status("SUCCESS")
                        .referenceId(arn)
                        .createdAt(LocalDateTime.now())
                        .build());

                Platform.runLater(() -> {
                    loadPeriodData(period);
                    AlertUtil.showInfo("Filed & Locked", "Period " + period + " marked as FILED.\nARN: "
                            + (arn.isEmpty() ? "Not Provided" : arn) + "\nITC Carry Forward: " + excessItc);
                });
            } catch (Exception e) {
                logger.error("Failed to mark period as filed", e);
                Platform.runLater(() -> AlertUtil.showError("Action Failed",
                        "Could not complete filing/locking: " + e.getMessage()));
            }
        });
    }

    @FXML
    private void handleExportGstr1() {
        // Implementation for standard Excel export
    }

    @FXML
    private void handleRefreshRecon() {
        if (periodStart == null)
            return;
        AppExecutor.execute(() -> {
            // Books Sales
            BigDecimal booksSales = BigDecimal.ZERO;
            List<Map<String, Object>> sales = extendedReportDAO.getSalesSummary(periodStart, periodEnd);
            if (sales != null) {
                for (Map<String, Object> r : sales) {
                    booksSales = booksSales.add((BigDecimal) r.getOrDefault("total_taxable", BigDecimal.ZERO));
                }
            }
            List<Map<String, Object>> salesRet = extendedReportDAO.getSalesReturnSummary(periodStart, periodEnd);
            if (salesRet != null) {
                for (Map<String, Object> r : salesRet) {
                    booksSales = booksSales.subtract((BigDecimal) r.getOrDefault("total_taxable", BigDecimal.ZERO));
                }
            }

            // Portal GSTR-1 — FIX: Credit notes (CDNR/CDNUR) must be SUBTRACTED from gross sales.
            // Previously ALL taxable_value rows were added, causing CDNR to inflate the total:
            //   ₹420 (B2CS) + ₹210 (CDNR) = ₹630  ← OLD BUG
            //   ₹420 (B2CS) - ₹210 (CDNR) = ₹210  ← CORRECT (net outward supply)
            BigDecimal portalGstr1 = BigDecimal.ZERO;
            List<Map<String, Object>> gstr1 = taxReportDAO.getGSTR1Report(periodStart, periodEnd);
            if (gstr1 != null) {
                for (Map<String, Object> r : gstr1) {
                    String section = (String) r.get("section");
                    if (section == null) continue;
                    BigDecimal taxable = (BigDecimal) r.getOrDefault("taxable_value", BigDecimal.ZERO);
                    if (taxable == null) taxable = BigDecimal.ZERO;
                    // Credit notes reduce taxable turnover — subtract them
                    if ("CDNR".equals(section) || "CDNUR".equals(section)) {
                        portalGstr1 = portalGstr1.subtract(taxable);
                    // Non-financial summary rows — skip entirely
                    } else if ("DOC".equals(section) || "NIL_RATED".equals(section)
                            || "EXEMPT".equals(section) || "NON_GST".equals(section)) {
                        // skip
                    } else {
                        // B2B, B2BA, B2CL, B2CLA, B2CS, B2CSA, EXP, EXPA — add
                        portalGstr1 = portalGstr1.add(taxable);
                    }
                }
            }

            // Books Purchase
            BigDecimal booksPurchase = BigDecimal.ZERO;
            List<Map<String, Object>> purchases = extendedReportDAO.getPurchaseSummary(periodStart, periodEnd);
            if (purchases != null) {
                for (Map<String, Object> r : purchases) {
                    booksPurchase = booksPurchase.add((BigDecimal) r.getOrDefault("total_taxable", BigDecimal.ZERO));
                }
            }
            List<Map<String, Object>> purchaseRet = extendedReportDAO.getPurchaseReturnSummary(periodStart, periodEnd);
            if (purchaseRet != null) {
                for (Map<String, Object> r : purchaseRet) {
                    booksPurchase = booksPurchase
                            .subtract((BigDecimal) r.getOrDefault("total_taxable", BigDecimal.ZERO));
                }
            }

            // Portal 2B ITC — read from actual imported GSTR-2B data (gst_2b_import table).
            // Previously this read from getGstr3bReport() (books-derived), which always matched
            // Books (Purchase) and made the reconciliation meaningless before any JSON import.
            Gst2bImportDAO gstr2bDao = new Gst2bImportDAO();
            java.util.Map<String, BigDecimal> gstr2bTotals = gstr2bDao.getImportTotals(periodSelector.getValue());
            BigDecimal portalItcRaw = gstr2bTotals.get("taxable_value");
            // Zero total means no import has been done for this period yet
            boolean gstr2bImported = portalItcRaw != null && portalItcRaw.compareTo(BigDecimal.ZERO) != 0;
            BigDecimal portalItc = portalItcRaw != null ? portalItcRaw : BigDecimal.ZERO;

            final BigDecimal fBooksSales = booksSales;
            final BigDecimal fPortalGstr1 = portalGstr1;
            final BigDecimal fBooksPurchase = booksPurchase;
            final BigDecimal fPortalItc = portalItc;
            final boolean fGstr2bImported = gstr2bImported;

            Platform.runLater(() -> {
                reconBooksSalesLabel.setText(String.format("%,.2f", fBooksSales));
                reconPortalGstr1Label.setText(String.format("%,.2f", fPortalGstr1));
                BigDecimal sDiff = fBooksSales.subtract(fPortalGstr1);
                reconSalesDiffLabel.setText(String.format("%,.2f", sDiff));
                if (sDiff.compareTo(BigDecimal.ZERO) != 0)
                    reconSalesDiffLabel.setStyle("-fx-text-fill: red; -fx-font-weight: bold; -fx-font-size: 18px;");
                else
                    reconSalesDiffLabel.setStyle("-fx-text-fill: green; -fx-font-weight: bold; -fx-font-size: 18px;");

                reconBooksPurchaseLabel.setText(String.format("%,.2f", fBooksPurchase));

                if (fGstr2bImported) {
                    // GSTR-2B JSON has been imported — show real portal value and diff
                    reconPortalItcLabel.setText(String.format("%,.2f", fPortalItc));
                    reconPortalItcLabel.setStyle("-fx-font-size: 16px; -fx-font-weight: bold;");
                    if (reconPortalItcHintLabel != null) reconPortalItcHintLabel.setVisible(false);
                    BigDecimal pDiff = fBooksPurchase.subtract(fPortalItc);
                    reconPurchaseDiffLabel.setText(String.format("%,.2f", pDiff));
                    if (pDiff.compareTo(BigDecimal.ZERO) != 0)
                        reconPurchaseDiffLabel.setStyle("-fx-text-fill: red; -fx-font-weight: bold; -fx-font-size: 18px;");
                    else
                        reconPurchaseDiffLabel.setStyle("-fx-text-fill: green; -fx-font-weight: bold; -fx-font-size: 18px;");
                } else {
                    // GSTR-2B JSON not yet imported — show placeholder so the user knows comparison isn't available
                    reconPortalItcLabel.setText("Not Imported");
                    reconPortalItcLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #888888;");
                    if (reconPortalItcHintLabel != null) reconPortalItcHintLabel.setVisible(true);
                    reconPurchaseDiffLabel.setText("N/A");
                    reconPurchaseDiffLabel.setStyle("-fx-font-size: 13px; -fx-font-weight: bold; -fx-text-fill: #888888;");
                }

                loadReconDetailData();
            });
        });
    }

    private void loadReconDetailData() {
        String period = periodSelector.getValue();
        AppExecutor.execute(() -> {
            try {
                List<Map<String, Object>> data = reconciliationDAO.getGstr2bReconciliation(period);
                Platform.runLater(() -> {
                    // Curation: Only relevant columns for reconciliation
                    TableFormatUtil.configureStandardTable(reconDetailTable);
                    reconDetailTable.setColumnResizePolicy(TableView.UNCONSTRAINED_RESIZE_POLICY);
                    reconDetailTable.getColumns().clear();
                    reconDetailTable.getColumns().add(TableFormatUtil.createConstrainedMapColumn(
                            new ReportColumnConfig<>("GSTIN", "gstin", 0.14, ColumnType.TEXT), reconDetailTable));
                    reconDetailTable.getColumns().add(TableFormatUtil.createConstrainedMapColumn(
                            new ReportColumnConfig<>("INV NO", "inv_no", 0.12, ColumnType.TEXT), reconDetailTable));
                    reconDetailTable.getColumns().add(TableFormatUtil.createConstrainedMapColumn(
                            new ReportColumnConfig<>("DATE", "book_date", 0.13, ColumnType.DATE), reconDetailTable));
                    reconDetailTable.getColumns()
                            .add(TableFormatUtil.createConstrainedMapColumn(
                                    new ReportColumnConfig<>("BOOK VAL", "book_txval", 0.13, ColumnType.AMOUNT),
                                    reconDetailTable));
                    reconDetailTable.getColumns()
                            .add(TableFormatUtil.createConstrainedMapColumn(
                                    new ReportColumnConfig<>("PORTAL VAL", "portal_txval", 0.13, ColumnType.AMOUNT),
                                    reconDetailTable));
                    reconDetailTable.getColumns().add(TableFormatUtil.createConstrainedMapColumn(
                            new ReportColumnConfig<>("DIFF", "difference", 0.10, ColumnType.AMOUNT), reconDetailTable));

                    reconDetailTable.getColumns().add(TableFormatUtil.createConstrainedMapColumn(
                            new ReportColumnConfig<>("STATUS", "status", 0.15, ColumnType.TEXT), reconDetailTable));
                    reconDetailTable.getColumns()
                            .add(TableFormatUtil
                                    .createConstrainedMapColumn(new ReportColumnConfig<>("REASON / MATCHING DETAILS",
                                            "mismatch_reason", 0.29, ColumnType.TEXT), reconDetailTable));

                    reconDetailTable.setItems(FXCollections.observableArrayList(data));
                });
            } catch (Exception e) {
                logger.error("Failed to load reconciliation detail data", e);
            }
        });
    }

    @FXML
    private void handleImportGstr2b() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Select GSTR-2B JSON File");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("JSON Files", "*.json"));
        File file = fileChooser.showOpenDialog(markFiledBtn.getScene().getWindow());

        if (file != null) {
            AppExecutor.execute(() -> {
                try {
                    ObjectMapper mapper = new ObjectMapper();
                    Map<String, Object> root = mapper.readValue(file, Map.class);

                    // Simple GSTR-2B parser for standard B2B invoices
                    List<Map<String, Object>> itms = new ArrayList<>();
                    if (root.containsKey("b2b")) {
                        List<Map<String, Object>> b2bList = (List<Map<String, Object>>) root.get("b2b");
                        for (Map<String, Object> b2b : b2bList) {
                            String ctin = (String) b2b.get("ctin");
                            List<Map<String, Object>> invs = (List<Map<String, Object>>) b2b.get("inv");
                            for (Map<String, Object> inv : invs) {
                                Map<String, Object> record = new HashMap<>();
                                record.put("gstin", root.get("gstin"));
                                record.put("supplier_gstin", ctin);
                                record.put("invoice_no", inv.get("inum"));
                                record.put("invoice_date", LocalDate.parse((String) inv.get("idt"),
                                        DateTimeFormatter.ofPattern("dd-MM-yyyy")));

                                BigDecimal txval = BigDecimal.ZERO;
                                BigDecimal cgst = BigDecimal.ZERO;
                                BigDecimal sgst = BigDecimal.ZERO;
                                BigDecimal igst = BigDecimal.ZERO;

                                List<Map<String, Object>> itmList = (List<Map<String, Object>>) inv.get("itms");
                                for (Map<String, Object> itm : itmList) {
                                    Map<String, Object> det = (Map<String, Object>) itm.get("itm_det");
                                    txval = txval.add(new BigDecimal(det.get("txval").toString()));
                                    cgst = cgst.add(new BigDecimal(det.getOrDefault("camt", 0).toString()));
                                    sgst = sgst.add(new BigDecimal(det.getOrDefault("samt", 0).toString()));
                                    igst = igst.add(new BigDecimal(det.getOrDefault("iamt", 0).toString()));
                                }

                                record.put("taxable_value", txval);
                                record.put("cgst", cgst);
                                record.put("sgst", sgst);
                                record.put("igst", igst);
                                record.put("source_json", mapper.writeValueAsString(inv));
                                itms.add(record);
                            }
                        }
                    }

                    if (!itms.isEmpty()) {
                        Gst2bImportDAO importDAO = new Gst2bImportDAO();
                        importDAO.deleteByPeriod(periodSelector.getValue());
                        importDAO.saveImportBatch(itms);

                        // Also write into gst_portal_purchase_doc so the reconciliation detail
                        // table (which reads ONLY from gst_portal_purchase_doc, source_type='GSTR2B')
                        // can match portal records against books and show PORTAL VAL correctly.
                        GstPortalImportDAO portalDAO = new GstPortalImportDAO();
                        String taxPeriod = periodSelector.getValue();
                        List<com.saitech.pos.model.GstPortalPurchaseDoc> portalDocs = new java.util.ArrayList<>();
                        for (Map<String, Object> rec : itms) {
                            com.saitech.pos.model.GstPortalPurchaseDoc doc = new com.saitech.pos.model.GstPortalPurchaseDoc();
                            doc.setTenantId(TenantContext.getCurrentTenantId());
                            doc.setTaxPeriod(taxPeriod);
                            doc.setSourceType("GSTR2B");
                            doc.setPortalSection("B2B");
                            doc.setSupplierGstin((String) rec.get("supplier_gstin"));
                            doc.setDocumentType("INV");
                            doc.setDocumentNumber((String) rec.get("invoice_no"));
                            doc.setDocumentDate((java.time.LocalDate) rec.get("invoice_date"));
                            java.math.BigDecimal txval = (java.math.BigDecimal) rec.get("taxable_value");
                            java.math.BigDecimal cgst  = (java.math.BigDecimal) rec.get("cgst");
                            java.math.BigDecimal sgst  = (java.math.BigDecimal) rec.get("sgst");
                            java.math.BigDecimal igst  = (java.math.BigDecimal) rec.get("igst");
                            doc.setTaxableValue(txval);
                            doc.setCgstAmount(cgst);
                            doc.setSgstAmount(sgst);
                            doc.setIgstAmount(igst);
                            doc.setCessAmount(java.math.BigDecimal.ZERO);
                            doc.setTotalTax(cgst.add(sgst).add(igst));
                            doc.setTotalValue(txval.add(cgst).add(sgst).add(igst));
                            doc.setItcAvailability("Y");
                            doc.setRawPayload((String) rec.get("source_json"));
                            portalDocs.add(doc);
                        }
                        try (java.sql.Connection conn2 = com.saitech.pos.util.DatabaseUtil.getConnection()) {
                            portalDAO.deletePortalPurchaseDocsForPeriod(conn2, taxPeriod, "GSTR2B");
                            portalDAO.insertPortalPurchaseDocs(conn2, portalDocs);
                        } catch (Exception ex) {
                            logger.warn("Failed to mirror GSTR-2B import to gst_portal_purchase_doc — reconciliation detail may be incomplete: {}", ex.getMessage());
                        }
                    }

                    Platform.runLater(() -> {
                        handleRefreshRecon();
                        AlertUtil.showInfo("Import Successful", "GSTR-2B data has been imported (" + itms.size()
                                + " invoices) and reconciliation summary updated.");
                    });
                } catch (Exception e) {
                    logger.error("Failed to import GSTR-2B", e);
                    Platform.runLater(() -> AlertUtil.showError("Import Failed",
                            "Error parsing GSTR-2B JSON: " + e.getMessage()));
                }
            });
        }
    }
}
