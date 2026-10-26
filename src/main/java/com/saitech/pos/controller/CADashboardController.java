package com.saitech.pos.controller;

import com.saitech.pos.dao.GlAccountDAO;
import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.dao.YearEndDAO;
import com.saitech.pos.dto.DashboardSummary;
import com.saitech.pos.service.CADashboardService;
import com.saitech.pos.service.GstDiagnosticService;
import com.saitech.pos.util.*;
import com.saitech.pos.model.ColumnType;
import javafx.application.Platform;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.concurrent.Task;
import javafx.event.ActionEvent;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.chart.BarChart;
import javafx.scene.chart.LineChart;
import javafx.scene.chart.PieChart;
import javafx.scene.chart.XYChart;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.Scene;
import javafx.stage.Stage;
import javafx.stage.FileChooser;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;

public class CADashboardController implements Initializable {
    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(CADashboardController.class);

    // ── State ──────────────────────────────────────────────────────────────────
    private DashboardSummary currentSummary;
    private List<Map<String, Object>> currentGstSummary;
    private String currentPeriod;
    private LocalDate currentStart, currentEnd;
    private int currentClosureId = -1;
    private YearEndDAO.ProfitAndLossStatement currentPnl;
    private List<GlAccountDAO.TrialBalanceLine> currentTrialBalance;

    // ── FXML injections — Header ───────────────────────────────────────────────
    @FXML private ComboBox<String> periodSelector;
    @FXML private Label fyStatusBadge;
    @FXML private Button btnCloseReopenFy;
    @FXML private VBox insightsContainer;
    @FXML private TabPane mainTabPane;

    // ── Tab 1: GST Summary ─────────────────────────────────────────────────────
    @FXML private Label lblTotalSales;
    @FXML private Label lblTotalPurchase;
    @FXML private Label lblOutputTax;
    @FXML private Label lblItcAvailable;
    @FXML private Label lblItcReversed;
    @FXML private Label lblNetPayable;
    @FXML private LineChart<String, Number> trendChart;
    @FXML private PieChart taxPieChart;
    @FXML private BarChart<String, Number> itcBarChart;
    @FXML private TableView<Map<String, Object>> tblGstSummary;
    @FXML private TableColumn<Map<String, Object>, String> colRate;
    @FXML private TableColumn<Map<String, Object>, String> colTaxable;
    @FXML private TableColumn<Map<String, Object>, String> colCgst;
    @FXML private TableColumn<Map<String, Object>, String> colSgst;
    @FXML private TableColumn<Map<String, Object>, String> colIgst;
    @FXML private TableColumn<Map<String, Object>, String> colTotalTax;
    @FXML private VBox alertsContainer;

    // ── Tab 2: P&L ─────────────────────────────────────────────────────────────
    @FXML private Label lblPnlPeriod;
    @FXML private VBox pnlContent;

    // ── Tab 3: Trial Balance ───────────────────────────────────────────────────
    @FXML private Label lblTbStatus;
    @FXML private Label lblTbBalance;
    @FXML private TableView<GlAccountDAO.TrialBalanceLine> tblTrialBalance;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColType;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColCode;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColName;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColObDr;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColObCr;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColPDr;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColPCr;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColCloseDr;
    @FXML private TableColumn<GlAccountDAO.TrialBalanceLine, String> tbColCloseCr;

    // ── Tab 4: Receivables ─────────────────────────────────────────────────────
    @FXML private Label lblTotalReceivable;
    @FXML private TableView<CADashboardService.AgingLine> tblReceivables;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcColName;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcCol0_30;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcCol31_60;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcCol61_90;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcCol90plus;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcColTotal;
    @FXML private TableColumn<CADashboardService.AgingLine, String> rcColRisk;

    // ── Tab 5: Payables ────────────────────────────────────────────────────────
    @FXML private Label lblTotalPayable;
    @FXML private TableView<CADashboardService.AgingLine> tblPayables;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyColName;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyCol0_30;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyCol31_60;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyCol61_90;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyCol90plus;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyColTotal;
    @FXML private TableColumn<CADashboardService.AgingLine, String> pyColRisk;

    // ── Tab 6: GL Vouchers ─────────────────────────────────────────────────────
    @FXML private ComboBox<String> glVoucherTypeFilter;
    @FXML private Label lblGlVoucherCount;
    @FXML private TableView<Map<String, Object>> tblGlVouchers;
    @FXML private TableColumn<Map<String, Object>, String> glColDate;
    @FXML private TableColumn<Map<String, Object>, String> glColType;
    @FXML private TableColumn<Map<String, Object>, String> glColRef;
    @FXML private TableColumn<Map<String, Object>, String> glColAccount;
    @FXML private TableColumn<Map<String, Object>, String> glColName;
    @FXML private TableColumn<Map<String, Object>, String> glColDebit;
    @FXML private TableColumn<Map<String, Object>, String> glColCredit;
    @FXML private TableColumn<Map<String, Object>, String> glColNarration;

    // ── Services ───────────────────────────────────────────────────────────────
    private CADashboardService dashboardService;
    private TaxReportDAO taxReportDAO;
    private GstDiagnosticService diagnosticService;
    private YearEndDAO yearEndDAO;
    private GlAccountDAO glAccountDAO;

    @FXML private javafx.scene.layout.VBox rootPane;

    private static final NumberFormat INR = NumberFormat.getInstance(new Locale("en", "IN"));
    static { INR.setMinimumFractionDigits(2); INR.setMaximumFractionDigits(2); }

    // ── Initialization ─────────────────────────────────────────────────────────

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(
                com.saitech.pos.util.Permission.CA_DASHBOARD, rootPane)) return;

        dashboardService = new CADashboardService();
        taxReportDAO     = new TaxReportDAO();
        diagnosticService = new GstDiagnosticService(taxReportDAO);
        yearEndDAO       = new YearEndDAO();
        glAccountDAO     = new GlAccountDAO();

        setupGstTable();
        setupTrialBalanceTable();
        setupAgingTables();
        setupGlVouchersTable();
        setupGlVoucherTypeFilter();
        setupPeriodSelector();

        // Lazy load tabs: load extra data only when the user clicks a tab
        mainTabPane.getSelectionModel().selectedItemProperty().addListener((obs, old, now) -> {
            if (now != null) onTabSelected(now.getText());
        });

        loadData();
    }

    private void onTabSelected(String tabText) {
        if (tabText == null) return;
        if (tabText.contains("Trial Balance") && currentTrialBalance == null && currentStart != null) {
            loadTrialBalance();
        } else if ((tabText.contains("Receivables") || tabText.contains("Payables")) && currentStart != null) {
            loadAgingData();
        } else if (tabText.contains("GL Vouchers") && currentStart != null) {
            loadGlVouchers(null);
        }
    }

    // ── Period Selector Setup ──────────────────────────────────────────────────

    private void setupPeriodSelector() {
        String scheme = "MONTHLY";
        try {
            com.saitech.pos.model.CompanySettings cs = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
            if (cs != null && cs.getGstFilingScheme() != null) scheme = cs.getGstFilingScheme();
        } catch (Exception ignored) {}

        List<String> periods = com.saitech.pos.service.GstDueDateService.allowedPeriods(scheme);
        periodSelector.getItems().setAll(periods);

        periodSelector.setConverter(new javafx.util.StringConverter<>() {
            @Override public String toString(String p) {
                if (p == null) return null;
                if (p.endsWith("-Q1")) return p.substring(0, 4) + " Apr-Jun (Q1)";
                if (p.endsWith("-Q2")) return p.substring(0, 4) + " Jul-Sep (Q2)";
                if (p.endsWith("-Q3")) return p.substring(0, 4) + " Oct-Dec (Q3)";
                if (p.endsWith("-Q4")) return p.substring(0, 4) + " Jan-Mar (Q4)";
                if (p.endsWith("-FY"))  return "FY " + p.substring(0, 4) + "-" + (Integer.parseInt(p.substring(0, 4)) + 1);
                try {
                    YearMonth ym = YearMonth.parse(p);
                    return ym.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, Locale.ENGLISH) + " " + ym.getYear();
                } catch (Exception e) { return p; }
            }
            @Override public String fromString(String s) { return s; }
        });

        periodSelector.setValue(periods.get(0));
        periodSelector.setOnAction(e -> {
            currentTrialBalance = null; // invalidate cached trial balance on period change
            loadData();
        });
    }

    // ── Table Setup ────────────────────────────────────────────────────────────

    private void setupGstTable() {
        TableFormatUtil.configureStandardTable(tblGstSummary);
        ReportTableConfigurator.configureHybridWidth(colRate, tblGstSummary, 0.12, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(colTaxable, tblGstSummary, 0.20, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(colCgst, tblGstSummary, 0.17, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(colSgst, tblGstSummary, 0.17, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(colIgst, tblGstSummary, 0.17, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(colTotalTax, tblGstSummary, 0.17, ColumnType.AMOUNT);

        colRate.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().get("rate") + "%"));
        colTaxable.setCellValueFactory(cd -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("taxable_value"), ColumnType.AMOUNT)));
        colCgst.setCellValueFactory(cd -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("cgst"), ColumnType.AMOUNT)));
        colSgst.setCellValueFactory(cd -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("sgst"), ColumnType.AMOUNT)));
        colIgst.setCellValueFactory(cd -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("igst"), ColumnType.AMOUNT)));
        colTotalTax.setCellValueFactory(cd -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("total_tax"), ColumnType.AMOUNT)));

        TableFormatUtil.setupRichCellFactory(colRate, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(colTaxable, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(colCgst, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(colSgst, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(colIgst, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(colTotalTax, ColumnType.AMOUNT);
    }

    private void setupTrialBalanceTable() {
        TableFormatUtil.configureStandardTable(tblTrialBalance);
        ReportTableConfigurator.configureHybridWidth(tbColType, tblTrialBalance, 0.10, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(tbColCode, tblTrialBalance, 0.08, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(tbColName, tblTrialBalance, 0.22, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(tbColObDr, tblTrialBalance, 0.10, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(tbColObCr, tblTrialBalance, 0.10, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(tbColPDr, tblTrialBalance, 0.10, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(tbColPCr, tblTrialBalance, 0.10, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(tbColCloseDr, tblTrialBalance, 0.10, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(tbColCloseCr, tblTrialBalance, 0.10, ColumnType.AMOUNT);

        tbColType.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().accountType()));
        tbColCode.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().accountCode()));
        tbColName.setCellValueFactory(cd -> new SimpleStringProperty(cd.getValue().accountName()));
        tbColObDr.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().openingDebit())));
        tbColObCr.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().openingCredit())));
        tbColPDr.setCellValueFactory(cd    -> new SimpleStringProperty(fmt(cd.getValue().periodDebits())));
        tbColPCr.setCellValueFactory(cd    -> new SimpleStringProperty(fmt(cd.getValue().periodCredits())));
        tbColCloseDr.setCellValueFactory(cd-> new SimpleStringProperty(fmt(cd.getValue().closingDebit())));
        tbColCloseCr.setCellValueFactory(cd-> new SimpleStringProperty(fmt(cd.getValue().closingCredit())));

        TableFormatUtil.setupRichCellFactory(tbColType, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(tbColCode, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(tbColName, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(tbColObDr, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(tbColObCr, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(tbColPDr, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(tbColPCr, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(tbColCloseDr, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(tbColCloseCr, ColumnType.AMOUNT);

        // Color rows by type
        tblTrialBalance.setRowFactory(tv -> new TableRow<>() {
            @Override protected void updateItem(GlAccountDAO.TrialBalanceLine item, boolean empty) {
                super.updateItem(item, empty);
                if (item == null || empty) { setStyle(""); return; }
                setStyle(switch (item.accountType()) {
                    case "ASSET"     -> "-fx-background-color: #f0fff4;";
                    case "LIABILITY" -> "-fx-background-color: #fff5f5;";
                    case "EQUITY"    -> "-fx-background-color: #fffff0;";
                    case "INCOME"    -> "-fx-background-color: #f0f8ff;";
                    case "EXPENSE"   -> "-fx-background-color: #fff8f0;";
                    default          -> "";
                });
            }
        });
    }

    private void setupAgingTables() {
        // Receivables
        TableFormatUtil.configureStandardTable(tblReceivables);
        ReportTableConfigurator.configureHybridWidth(rcColName, tblReceivables, 0.28, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(rcCol0_30, tblReceivables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(rcCol31_60, tblReceivables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(rcCol61_90, tblReceivables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(rcCol90plus, tblReceivables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(rcColTotal, tblReceivables, 0.14, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(rcColRisk, tblReceivables, 0.10, ColumnType.TEXT);

        rcColName.setCellValueFactory(cd    -> new SimpleStringProperty(cd.getValue().partyName()));
        rcCol0_30.setCellValueFactory(cd    -> new SimpleStringProperty(fmt(cd.getValue().current0to30())));
        rcCol31_60.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().overdue31to60())));
        rcCol61_90.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().overdue61to90())));
        rcCol90plus.setCellValueFactory(cd  -> new SimpleStringProperty(fmt(cd.getValue().overdue90plus())));
        rcColTotal.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().totalOutstanding())));
        rcColRisk.setCellValueFactory(cd    -> new SimpleStringProperty(cd.getValue().riskFlag()));

        TableFormatUtil.setupRichCellFactory(rcColName, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(rcCol0_30, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(rcCol31_60, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(rcCol61_90, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(rcCol90plus, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(rcColTotal, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(rcColRisk, ColumnType.TEXT);
        colorAgingRows(tblReceivables);

        // Payables
        TableFormatUtil.configureStandardTable(tblPayables);
        ReportTableConfigurator.configureHybridWidth(pyColName, tblPayables, 0.28, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(pyCol0_30, tblPayables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(pyCol31_60, tblPayables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(pyCol61_90, tblPayables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(pyCol90plus, tblPayables, 0.12, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(pyColTotal, tblPayables, 0.14, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(pyColRisk, tblPayables, 0.10, ColumnType.TEXT);

        pyColName.setCellValueFactory(cd    -> new SimpleStringProperty(cd.getValue().partyName()));
        pyCol0_30.setCellValueFactory(cd    -> new SimpleStringProperty(fmt(cd.getValue().current0to30())));
        pyCol31_60.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().overdue31to60())));
        pyCol61_90.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().overdue61to90())));
        pyCol90plus.setCellValueFactory(cd  -> new SimpleStringProperty(fmt(cd.getValue().overdue90plus())));
        pyColTotal.setCellValueFactory(cd   -> new SimpleStringProperty(fmt(cd.getValue().totalOutstanding())));
        pyColRisk.setCellValueFactory(cd    -> new SimpleStringProperty(cd.getValue().riskFlag()));

        TableFormatUtil.setupRichCellFactory(pyColName, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(pyCol0_30, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(pyCol31_60, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(pyCol61_90, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(pyCol90plus, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(pyColTotal, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(pyColRisk, ColumnType.TEXT);
        colorAgingRows(tblPayables);
    }

    private void colorAgingRows(TableView<CADashboardService.AgingLine> tv) {
        tv.setRowFactory(t -> new TableRow<>() {
            @Override protected void updateItem(CADashboardService.AgingLine item, boolean empty) {
                super.updateItem(item, empty);
                if (item == null || empty) { setStyle(""); return; }
                setStyle(switch (item.riskFlag()) {
                    case "CRITICAL" -> "-fx-background-color: #ffe5e5;";
                    case "OVERDUE"  -> "-fx-background-color: #fff3cd;";
                    case "WATCH"    -> "-fx-background-color: #fffbea;";
                    default         -> "";
                });
            }
        });
    }

    private void setupGlVouchersTable() {
        TableFormatUtil.configureStandardTable(tblGlVouchers);
        ReportTableConfigurator.configureHybridWidth(glColDate, tblGlVouchers, 0.09, ColumnType.DATE);
        ReportTableConfigurator.configureHybridWidth(glColType, tblGlVouchers, 0.09, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(glColRef, tblGlVouchers, 0.14, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(glColAccount, tblGlVouchers, 0.15, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(glColName, tblGlVouchers, 0.20, ColumnType.TEXT);
        ReportTableConfigurator.configureHybridWidth(glColDebit, tblGlVouchers, 0.09, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(glColCredit, tblGlVouchers, 0.09, ColumnType.AMOUNT);
        ReportTableConfigurator.configureHybridWidth(glColNarration, tblGlVouchers, 0.15, ColumnType.TEXT);

        glColDate.setCellValueFactory(cd     -> new SimpleStringProperty(String.valueOf(cd.getValue().get("voucher_date"))));
        glColType.setCellValueFactory(cd     -> new SimpleStringProperty(String.valueOf(cd.getValue().get("voucher_type"))));
        glColRef.setCellValueFactory(cd      -> new SimpleStringProperty(String.valueOf(cd.getValue().getOrDefault("reference_no", ""))));
        glColAccount.setCellValueFactory(cd  -> new SimpleStringProperty(String.valueOf(cd.getValue().getOrDefault("account_code", ""))));
        glColName.setCellValueFactory(cd     -> new SimpleStringProperty(String.valueOf(cd.getValue().getOrDefault("account_name", ""))));
        glColDebit.setCellValueFactory(cd    -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("debit"), ColumnType.AMOUNT)));
        glColCredit.setCellValueFactory(cd   -> new SimpleStringProperty(TableFormatUtil.formatValue(cd.getValue().get("credit"), ColumnType.AMOUNT)));
        glColNarration.setCellValueFactory(cd-> new SimpleStringProperty(String.valueOf(cd.getValue().getOrDefault("narration", ""))));

        TableFormatUtil.setupRichCellFactory(glColDate, ColumnType.DATE);
        TableFormatUtil.setupRichCellFactory(glColType, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(glColRef, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(glColAccount, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(glColName, ColumnType.TEXT);
        TableFormatUtil.setupRichCellFactory(glColDebit, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(glColCredit, ColumnType.AMOUNT);
        TableFormatUtil.setupRichCellFactory(glColNarration, ColumnType.TEXT);

        // Highlight year-end vouchers in blue
        tblGlVouchers.setRowFactory(tv -> new TableRow<>() {
            @Override protected void updateItem(Map<String, Object> item, boolean empty) {
                super.updateItem(item, empty);
                if (item == null || empty) { setStyle(""); return; }
                String t = String.valueOf(item.getOrDefault("voucher_type", ""));
                setStyle(switch (t) {
                    case "YEAR_END_CLOSING" -> "-fx-background-color: #e8f4ff;";
                    case "OPENING_BALANCE"  -> "-fx-background-color: #e8ffe8;";
                    default -> "";
                });
            }
        });
    }

    private void setupGlVoucherTypeFilter() {
        glVoucherTypeFilter.getItems().setAll(
            "All Types", "SALE", "PURCHASE", "PAYMENT", "RECEIPT",
            "JOURNAL", "YEAR_END_CLOSING", "OPENING_BALANCE", "CONTRA", "DEBIT_NOTE", "CREDIT_NOTE"
        );
        glVoucherTypeFilter.setValue("All Types");
    }

    // ── Main Data Load ─────────────────────────────────────────────────────────

    private void loadData() {
        String period = periodSelector.getValue();
        if (period == null) return;

        GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(period);
        currentStart = range.start();
        currentEnd   = range.end();
        currentTrialBalance = null; // invalidate

        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                DashboardSummary summary = dashboardService.getSummary(currentStart, currentEnd);
                List<Map<String, Object>> gstSummary = taxReportDAO.getGSTSummaryReport(currentStart, currentEnd);
                List<Map<String, Object>> trendData  = dashboardService.getTrendData(currentStart, currentEnd);
                GstDiagnosticService.DiagnosticResult diagnostics = diagnosticService.runHealthCheck(currentStart, currentEnd);
                int closureId = dashboardService.getClosureIdForPeriod(currentStart, currentEnd);
                String fyStatus = closureId >= 0 ? "CLOSED" : dashboardService.getFyStatusLabel(currentStart, currentEnd);

                // P&L: use closure if available for full FY, else estimate for month/quarter/open FY
                boolean isFullFy = currentStart.getMonthValue() == 4 && currentStart.getDayOfMonth() == 1
                        && currentEnd.getMonthValue() == 3 && currentEnd.getDayOfMonth() == 31
                        && currentEnd.getYear() == currentStart.getYear() + 1;
                YearEndDAO.ProfitAndLossStatement pnl = null;
                if (closureId >= 0 && isFullFy) {
                    pnl = yearEndDAO.getProfitAndLossStatement(closureId);
                } else {
                    pnl = dashboardService.getEstimatedPnL(currentStart, currentEnd);
                }
                YearEndDAO.ProfitAndLossStatement finalPnl = pnl;

                Platform.runLater(() -> {
                    currentSummary    = summary;
                    currentGstSummary = gstSummary;
                    currentPeriod     = period;
                    currentClosureId  = closureId;
                    currentPnl        = finalPnl;

                    updateKpis(summary);
                    updateCharts(summary, trendData);
                    tblGstSummary.setItems(FXCollections.observableArrayList(gstSummary));
                    updateAlerts(diagnostics);
                    updateInsights(summary, diagnostics, fyStatus);
                    updateFyStatusBadge(fyStatus);
                    updatePnlTab(finalPnl);
                });
                return null;
            }
        };
        new Thread(task).start();
    }

    private void loadTrialBalance() {
        if (currentStart == null) return;
        int tenantId = com.saitech.pos.util.TenantContext.getCurrentTenantId();
        Task<List<GlAccountDAO.TrialBalanceLine>> task = new Task<>() {
            @Override protected List<GlAccountDAO.TrialBalanceLine> call() {
                return glAccountDAO.getTrialBalance(currentStart, currentEnd, tenantId);
            }
        };
        task.setOnSucceeded(e -> {
            List<GlAccountDAO.TrialBalanceLine> tb = task.getValue();
            currentTrialBalance = tb;
            tblTrialBalance.setItems(FXCollections.observableArrayList(tb));
            // Check if balanced
            BigDecimal totalDr = tb.stream().map(GlAccountDAO.TrialBalanceLine::closingDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal totalCr = tb.stream().map(GlAccountDAO.TrialBalanceLine::closingCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
            boolean balanced = totalDr.compareTo(totalCr) == 0;
            String status = balanced
                ? "✅ Balanced — Total Dr = Cr = ₹ " + fmt(totalDr)
                : "⚠️ DIFFERENCE: Dr ₹ " + fmt(totalDr) + " | Cr ₹ " + fmt(totalCr) + " | Diff ₹ " + fmt(totalDr.subtract(totalCr).abs());
            lblTbBalance.setText(status);
            lblTbBalance.setStyle(balanced ? "-fx-text-fill: #198754; -fx-font-weight: 700;" : "-fx-text-fill: #dc3545; -fx-font-weight: 700;");
            lblTbStatus.setText("Trial Balance for " + currentStart + " to " + currentEnd + " | " + tb.size() + " accounts");
        });
        task.setOnFailed(e -> lblTbStatus.setText("Could not load trial balance: " + task.getException().getMessage()));
        new Thread(task).start();
    }

    private void loadAgingData() {
        Task<Void> task = new Task<>() {
            @Override protected Void call() {
                List<CADashboardService.AgingLine> rec = dashboardService.getReceivablesAging();
                List<CADashboardService.AgingLine> pay = dashboardService.getPayablesAging();
                Platform.runLater(() -> {
                    tblReceivables.setItems(FXCollections.observableArrayList(rec));
                    tblPayables.setItems(FXCollections.observableArrayList(pay));
                    BigDecimal totalRec = rec.stream().map(CADashboardService.AgingLine::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
                    BigDecimal totalPay = pay.stream().map(CADashboardService.AgingLine::totalOutstanding).reduce(BigDecimal.ZERO, BigDecimal::add);
                    lblTotalReceivable.setText("Total: ₹ " + fmt(totalRec));
                    lblTotalPayable.setText("Total: ₹ " + fmt(totalPay));
                });
                return null;
            }
        };
        new Thread(task).start();
    }

    private void loadGlVouchers(String typeFilter) {
        if (currentStart == null) return;
        Task<List<Map<String, Object>>> task = new Task<>() {
            @Override protected List<Map<String, Object>> call() {
                return taxReportDAO.getGlVoucherRegister(currentStart, currentEnd, typeFilter);
            }
        };
        task.setOnSucceeded(e -> {
            List<Map<String, Object>> rows = task.getValue();
            tblGlVouchers.setItems(FXCollections.observableArrayList(rows));
            lblGlVoucherCount.setText(rows.size() + " voucher line(s)");
        });
        task.setOnFailed(e -> lblGlVoucherCount.setText("Error loading vouchers"));
        new Thread(task).start();
    }

    // ── KPI + Chart Updates ────────────────────────────────────────────────────

    private void updateKpis(DashboardSummary s) {
        lblTotalSales.setText("Rs. " + fmt(s.getTotalSales()));
        lblTotalPurchase.setText("Rs. " + fmt(s.getTotalPurchase()));
        lblOutputTax.setText("Rs. " + fmt(s.getOutputTax()));
        if (s.getOpeningItc().compareTo(BigDecimal.ZERO) > 0) {
            lblItcAvailable.setText("Rs. " + fmt(s.getItcAvailable().add(s.getOpeningItc())) + " (inc. " + fmt(s.getOpeningItc()) + " c/f)");
        } else {
            lblItcAvailable.setText("Rs. " + fmt(s.getItcAvailable()));
        }
        lblItcReversed.setText("Rs. " + fmt(s.getItcReversed()));
        lblNetPayable.setText("Rs. " + fmt(s.getNetPayable()));
    }

    private void updateCharts(DashboardSummary s, List<Map<String, Object>> trendData) {
        trendChart.getData().clear();
        XYChart.Series<String, Number> salesSeries = new XYChart.Series<>(); salesSeries.setName("Net Sales");
        XYChart.Series<String, Number> purchSeries = new XYChart.Series<>(); purchSeries.setName("Net Purchase");
        for (Map<String, Object> pt : trendData) {
            String day = ((LocalDate) pt.get("date")).getDayOfMonth() + "";
            salesSeries.getData().add(new XYChart.Data<>(day, (BigDecimal) pt.get("sales")));
            purchSeries.getData().add(new XYChart.Data<>(day, (BigDecimal) pt.get("purchase")));
        }
        trendChart.getData().addAll(salesSeries, purchSeries);

        taxPieChart.getData().clear();
        if (s.getOutputTax().compareTo(BigDecimal.ZERO) > 0) {
            taxPieChart.getData().add(new PieChart.Data("CGST", s.getCgstTotal().doubleValue()));
            taxPieChart.getData().add(new PieChart.Data("SGST", s.getSgstTotal().doubleValue()));
            taxPieChart.getData().add(new PieChart.Data("IGST", s.getIgstTotal().doubleValue()));
        }

        itcBarChart.getData().clear();
        XYChart.Series<String, Number> series = new XYChart.Series<>(); series.setName("GST Overview");
        series.getData().add(new XYChart.Data<>("Output Tax", s.getOutputTax().doubleValue()));
        series.getData().add(new XYChart.Data<>("ITC Avail", s.getItcAvailable().add(s.getOpeningItc()).doubleValue()));
        series.getData().add(new XYChart.Data<>("Net Payable", s.getNetPayable().doubleValue()));
        itcBarChart.getData().add(series);

        UiUtil.installChartTooltips(taxPieChart);
        UiUtil.installChartTooltips(itcBarChart);
        UiUtil.installChartTooltips(trendChart);
    }

    private void updateAlerts(GstDiagnosticService.DiagnosticResult diagnostics) {
        alertsContainer.getChildren().clear();
        if (diagnostics.hasErrors() || diagnostics.getWarningCount() > 0) {
            for (Map<String, Object> issue : diagnostics.getIssues()) {
                Label lbl = new Label("• [" + issue.get("severity") + "] " + issue.get("message"));
                lbl.setWrapText(true);
                lbl.setStyle("-fx-text-fill: " + ("ERROR".equals(issue.get("severity")) ? "red" : "orange"));
                alertsContainer.getChildren().add(lbl);
            }
        } else {
            alertsContainer.getChildren().add(new Label("✅ No issues detected. All clear!"));
        }
    }

    // ── Smart Insights (enhanced) ──────────────────────────────────────────────

    private void updateInsights(DashboardSummary s, GstDiagnosticService.DiagnosticResult diag, String fyStatus) {
        insightsContainer.getChildren().clear();
        Label title = new Label("💡 Smart Insights");
        title.setStyle("-fx-font-weight: 700; -fx-font-size: 13px;");
        insightsContainer.getChildren().add(title);

        HBox badges = new HBox(10);
        badges.setAlignment(javafx.geometry.Pos.CENTER_LEFT);

        // 1. ARN filed
        if (s.getArn() != null && !s.getArn().isBlank()) {
            badges.getChildren().add(badge("✅ FILED — ARN: " + s.getArn(), "#166534", "#dcfce7"));
        }

        // 2. FY Status
        if ("CLOSED".equals(fyStatus)) {
            badges.getChildren().add(badge("🔒 FY Closed", "#1a56db", "#e8f4ff"));
        } else {
            badges.getChildren().add(badge("🔓 FY Open", "#b45309", "#fef3c7"));
        }

        // 3. High ITC reversal
        if (s.getItcAvailable().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal ratio = s.getItcReversed().divide(s.getItcAvailable(), 4, RoundingMode.HALF_UP);
            if (ratio.compareTo(new BigDecimal("0.20")) > 0) {
                badges.getChildren().add(badge("⚠️ High ITC Reversal: " + ratio.multiply(new BigDecimal("100")).setScale(1) + "%", "#92400e", "#fff3cd"));
            }
        }

        // 4. ITC utilisation
        if (s.getOutputTax().compareTo(BigDecimal.ZERO) > 0 && s.getItcAvailable().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal util = s.getItcAvailable().divide(s.getOutputTax(), 4, RoundingMode.HALF_UP);
            if (util.compareTo(new BigDecimal("0.90")) >= 0) {
                badges.getChildren().add(badge("✅ ITC Optimised (" + util.multiply(new BigDecimal("100")).setScale(1) + "% used)", "#166534", "#dcfce7"));
            }
        }

        // 5. High IGST ratio
        if (s.getOutputTax().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal igstRatio = s.getIgstTotal().divide(s.getOutputTax(), 4, RoundingMode.HALF_UP);
            if (igstRatio.compareTo(new BigDecimal("0.50")) > 0) {
                badges.getChildren().add(badge("ℹ️ High IGST: " + igstRatio.multiply(new BigDecimal("100")).setScale(1) + "% interstate", "#1a56db", "#e8f4ff"));
            }
        }

        // 6. Books balanced hint (only if trial balance is loaded)
        if (currentTrialBalance != null && !currentTrialBalance.isEmpty()) {
            BigDecimal dr = currentTrialBalance.stream().map(GlAccountDAO.TrialBalanceLine::closingDebit).reduce(BigDecimal.ZERO, BigDecimal::add);
            BigDecimal cr = currentTrialBalance.stream().map(GlAccountDAO.TrialBalanceLine::closingCredit).reduce(BigDecimal.ZERO, BigDecimal::add);
            if (dr.compareTo(cr) == 0) {
                badges.getChildren().add(badge("✅ Books Balanced", "#166534", "#dcfce7"));
            } else {
                badges.getChildren().add(badge("❌ Books NOT Balanced — Diff ₹" + fmt(dr.subtract(cr).abs()), "#991b1b", "#fee2e2"));
            }
        }

        if (badges.getChildren().isEmpty()) {
            badges.getChildren().add(new Label("Everything looks normal for this period."));
        }
        insightsContainer.getChildren().add(badges);
    }

    private Label badge(String text, String textColor, String bgColor) {
        Label l = new Label(text);
        l.setStyle("-fx-padding: 3 10; -fx-background-color: " + bgColor + "; -fx-background-radius: 12; " +
                   "-fx-text-fill: " + textColor + "; -fx-font-weight: 700; -fx-font-size: 11px;");
        return l;
    }

    private void updateFyStatusBadge(String status) {
        if ("CLOSED".equals(status)) {
            fyStatusBadge.setText("FY: CLOSED 🔒");
            fyStatusBadge.setStyle("-fx-background-color: #e8f4ff; -fx-text-fill: #1a56db; -fx-padding: 3 10; -fx-background-radius: 12; -fx-font-weight: 700; -fx-font-size: 11px;");
            btnCloseReopenFy.setText("🔓 Reopen FY");
            btnCloseReopenFy.getStyleClass().removeAll("btn-warning"); btnCloseReopenFy.getStyleClass().add("btn-secondary");
        } else {
            fyStatusBadge.setText("FY: OPEN 🔓");
            fyStatusBadge.setStyle("-fx-background-color: #fef3c7; -fx-text-fill: #b45309; -fx-padding: 3 10; -fx-background-radius: 12; -fx-font-weight: 700; -fx-font-size: 11px;");
            btnCloseReopenFy.setText("🔒 Close FY");
            btnCloseReopenFy.getStyleClass().removeAll("btn-secondary"); btnCloseReopenFy.getStyleClass().add("btn-warning");
        }
    }

    // ── P&L Tab ────────────────────────────────────────────────────────────────

    private void updatePnlTab(YearEndDAO.ProfitAndLossStatement pl) {
        pnlContent.getChildren().clear();
        if (pl == null) {
            pnlContent.getChildren().add(new Label("No P&L data available for the selected period."));
            lblPnlPeriod.setText("No data.");
            return;
        }

        lblPnlPeriod.setText(pl.financialYearLabel() + (pl.financialYearLabel().contains("Estimated") ? " — Live estimate (FY not closed)" : " — Audited figures"));

        // Trading Account section
        pnlContent.getChildren().add(sectionHeader("TRADING ACCOUNT — " + pl.financialYearLabel()));
        GridPane trading = twoColGrid();
        addRow(trading, 0, "Opening Stock",                pl.openingStockValue(),  "Net Sales",     pl.totalSales().subtract(pl.salesReturns()));
        addRow(trading, 1, "+ Net Purchases",              pl.totalPurchases().subtract(pl.purchaseReturns()), "Sales Returns", pl.salesReturns());
        addRow(trading, 2, "- Closing Stock",              pl.closingStockValue(),   "",               null);
        addRow(trading, 3, "Cost of Goods Sold",           pl.costOfGoodsSold(),     "",               null);
        addRowBold(trading, 4, "GROSS PROFIT",              pl.grossProfit(), "GROSS PROFIT",   pl.grossProfit());
        pnlContent.getChildren().add(trading);

        // P&L Section
        pnlContent.getChildren().add(sectionHeader("PROFIT & LOSS ACCOUNT"));
        GridPane pl2 = twoColGrid();
        int r = 0;
        addRow(pl2, r++, "Gross Profit b/d", pl.grossProfit(), "Other Income", null);
        addRow(pl2, r++, "", null,            "  Interest Income", pl.interestIncome());
        addRow(pl2, r++, "", null,            "  Other Income",    pl.otherIncome());
        addRow(pl2, r++, "", null,            "Total Other Income", pl.totalOtherIncome());
        addRow(pl2, r++, "OPERATING EXPENSES", null, "", null);
        if (pl.salariesAndWages().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Salaries & Wages",     pl.salariesAndWages(),     "", null);
        if (pl.rentExpense().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Rent",                  pl.rentExpense(),           "", null);
        if (pl.utilitiesExpense().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Utilities",              pl.utilitiesExpense(),      "", null);
        if (pl.freightAndCarriage().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Freight & Carriage",    pl.freightAndCarriage(),    "", null);
        if (pl.repairsAndMaintenance().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Repairs & Maintenance", pl.repairsAndMaintenance(), "", null);
        if (pl.advertisingExpense().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Advertising",           pl.advertisingExpense(),    "", null);
        if (pl.bankCharges().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Bank Charges",          pl.bankCharges(),           "", null);
        if (pl.discountAllowed().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Discount Allowed",      pl.discountAllowed(),       "", null);
        if (pl.roundOffExpense().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Round-off",             pl.roundOffExpense(),       "", null);
        if (pl.pettyExpenses().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Petty Expenses",        pl.pettyExpenses(),         "", null);
        if (pl.otherExpenses().compareTo(BigDecimal.ZERO) > 0)
            addRow(pl2, r++, "  Other Expenses",        pl.otherExpenses(),         "", null);
        addRow(pl2, r++, "Total Op. Expenses",          pl.totalOperatingExpenses(), "", null);
        addRowBold(pl2, r, "Net Profit Before Tax",       pl.netProfitBeforeTax(), "Net Profit Before Tax", pl.netProfitBeforeTax());
        pnlContent.getChildren().add(pl2);

        // Tax provision note
        Label taxNote = new Label("* Income Tax Provision to be provided by the CA after tax computation. NPBT shown above excludes tax.");
        taxNote.setStyle("-fx-text-fill: #6c757d; -fx-font-size: 11px; -fx-font-style: italic; -fx-padding: 8 0 0 0;");
        pnlContent.getChildren().add(taxNote);
    }

    private Label sectionHeader(String text) {
        Label l = new Label(text);
        l.setStyle("-fx-font-weight: 900; -fx-font-size: 14px; -fx-padding: 16 0 4 0; -fx-text-fill: #212529; " +
                   "-fx-border-width: 0 0 2 0; -fx-border-color: #dee2e6;");
        l.setMaxWidth(Double.MAX_VALUE);
        return l;
    }

    private GridPane twoColGrid() {
        GridPane g = new GridPane();
        g.setHgap(20); g.setVgap(4);
        g.setPadding(new javafx.geometry.Insets(8, 0, 8, 0));
        ColumnConstraints c1 = new ColumnConstraints(); c1.setPercentWidth(30);
        ColumnConstraints c2 = new ColumnConstraints(); c2.setPercentWidth(20);
        ColumnConstraints c3 = new ColumnConstraints(); c3.setPercentWidth(30);
        ColumnConstraints c4 = new ColumnConstraints(); c4.setPercentWidth(20);
        g.getColumnConstraints().addAll(c1, c2, c3, c4);
        return g;
    }

    private void addRow(GridPane g, int row, String lLabel, BigDecimal lVal, String rLabel, BigDecimal rVal) {
        if (!lLabel.isEmpty()) g.add(new Label(lLabel), 0, row);
        if (lVal != null) { Label v = new Label("₹ " + fmt(lVal)); v.setStyle("-fx-alignment: CENTER_RIGHT;"); g.add(v, 1, row); }
        if (!rLabel.isEmpty()) g.add(new Label(rLabel), 2, row);
        if (rVal != null) { Label v = new Label("₹ " + fmt(rVal)); v.setStyle("-fx-alignment: CENTER_RIGHT;"); g.add(v, 3, row); }
    }

    private void addRowBold(GridPane g, int row, String lLabel, BigDecimal lVal, String rLabel, BigDecimal rVal) {
        String bold = "-fx-font-weight: 900; -fx-text-fill: #212529; -fx-border-width: 1 0 0 0; -fx-border-color: #dee2e6; -fx-padding: 4 0 0 0;";
        Label ll = new Label(lLabel); ll.setStyle(bold); g.add(ll, 0, row);
        if (lVal != null) { Label v = new Label("₹ " + fmt(lVal)); v.setStyle(bold + " -fx-alignment: CENTER_RIGHT;"); g.add(v, 1, row); }
        if (!rLabel.isEmpty()) { Label rl = new Label(rLabel); rl.setStyle(bold); g.add(rl, 2, row); }
        if (rVal != null) { Label v = new Label("₹ " + fmt(rVal)); v.setStyle(bold + " -fx-alignment: CENTER_RIGHT;"); g.add(v, 3, row); }
    }

    // ── FXML Action Handlers ───────────────────────────────────────────────────

    @FXML private void handleRefresh(ActionEvent e) { currentTrialBalance = null; loadData(); }

    @FXML private void handlePrintPnl(ActionEvent e) {
        if (currentPnl == null) {
            AlertUtil.showWarning("P&L", "No P&L data loaded. Select a period first.");
            return;
        }

        String reportText = buildPnlStatementText(currentPnl);

        Stage previewStage = new Stage();
        previewStage.setTitle("Trading & Profit and Loss Account — " + currentPnl.financialYearLabel());
        previewStage.initModality(javafx.stage.Modality.WINDOW_MODAL);
        previewStage.initOwner(UiUtil.getActiveWindow());

        TextArea textArea = new TextArea(reportText);
        textArea.setEditable(false);
        textArea.setStyle("-fx-font-family: 'Courier New', monospace; -fx-font-size: 13px; -fx-text-fill: #1a202c;");
        VBox.setVgrow(textArea, Priority.ALWAYS);

        Button btnPrint = new Button("🖨️ Print to Printer");
        btnPrint.getStyleClass().add("btn-primary");
        btnPrint.setOnAction(ev -> PrinterUtil.printMessage(reportText, ok -> {
            if (ok) previewStage.close();
        }));

        Button btnSaveTxt = new Button("💾 Save Text (.txt)");
        btnSaveTxt.getStyleClass().add("btn-secondary");
        btnSaveTxt.setOnAction(ev -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Save P&L Statement");
            fc.setInitialFileName("PnL_Statement_" + (currentPeriod != null ? currentPeriod : "export") + ".txt");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("Text Files", "*.txt"));
            File f = fc.showSaveDialog(previewStage);
            if (f != null) {
                try (java.io.PrintWriter pw = new java.io.PrintWriter(f, java.nio.charset.StandardCharsets.UTF_8)) {
                    pw.write(reportText);
                    AlertUtil.showInfo("Saved", "P&L Statement saved to " + f.getName());
                } catch (Exception ex) {
                    AlertUtil.showError("Save Failed", ex.getMessage());
                }
            }
        });

        Button btnSaveCsv = new Button("📊 Export CSV");
        btnSaveCsv.getStyleClass().add("btn-secondary");
        btnSaveCsv.setOnAction(ev -> {
            FileChooser fc = new FileChooser();
            fc.setTitle("Export P&L CSV");
            fc.setInitialFileName("PnL_Statement_" + (currentPeriod != null ? currentPeriod : "export") + ".csv");
            fc.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
            File f = fc.showSaveDialog(previewStage);
            if (f != null) {
                try (java.io.PrintWriter pw = new java.io.PrintWriter(f, java.nio.charset.StandardCharsets.UTF_8)) {
                    pw.write(CaDashboardExporter.generatePnlCsv(currentPnl));
                    AlertUtil.showInfo("Exported", "P&L CSV saved to " + f.getName());
                } catch (Exception ex) {
                    AlertUtil.showError("Export Failed", ex.getMessage());
                }
            }
        });

        Button btnClose = new Button("Close");
        btnClose.getStyleClass().add("btn-secondary");
        btnClose.setOnAction(ev -> previewStage.close());

        HBox buttonBar = new HBox(12, btnPrint, btnSaveTxt, btnSaveCsv, new Region(), btnClose);
        HBox.setHgrow(buttonBar.getChildren().get(3), Priority.ALWAYS);
        buttonBar.setAlignment(javafx.geometry.Pos.CENTER_LEFT);
        buttonBar.setStyle("-fx-padding: 10 15; -fx-background-color: #f8fafc; -fx-border-width: 1 0 0 0; -fx-border-color: #e2e8f0;");

        VBox root = new VBox(10, textArea, buttonBar);
        root.setPadding(new javafx.geometry.Insets(12));
        root.setStyle("-fx-background-color: #f1f5f9;");

        Scene scene = new Scene(root, 780, 620);
        previewStage.setScene(scene);
        previewStage.show();
    }

    private String buildPnlStatementText(YearEndDAO.ProfitAndLossStatement pl) {
        StringBuilder sb = new StringBuilder();
        String line1 = "═".repeat(68);
        String line2 = "─".repeat(68);

        sb.append(line1).append("\n");
        sb.append(String.format("    TRADING & PROFIT AND LOSS ACCOUNT — %s%n", pl.financialYearLabel()));
        sb.append(String.format("    For the period: %s  to  %s%n", pl.fyStart(), pl.fyEnd()));
        sb.append(line1).append("\n\n");

        // TRADING ACCOUNT
        sb.append("  ── TRADING ACCOUNT ────────────────────────────────────────────────\n\n");
        sb.append(String.format("  Opening Stock                             Rs. %14s%n", fmt(pl.openingStockValue())));
        sb.append(String.format("  (+) Gross Purchases                       Rs. %14s%n", fmt(pl.totalPurchases())));
        sb.append(String.format("  (-) Purchase Returns                      Rs. %14s%n", fmt(pl.purchaseReturns())));
        sb.append(String.format("  (-) Closing Stock                         Rs. %14s%n", fmt(pl.closingStockValue())));
        sb.append(line2).append("\n");
        sb.append(String.format("  Cost of Goods Sold (COGS)                 Rs. %14s%n%n", fmt(pl.costOfGoodsSold())));
        sb.append(String.format("  Sales Revenue                             Rs. %14s%n", fmt(pl.totalSales())));
        sb.append(String.format("  (-) Sales Returns                         Rs. %14s%n", fmt(pl.salesReturns())));
        sb.append(line2).append("\n");
        sb.append(String.format("  Net Sales                                 Rs. %14s%n", fmt(pl.totalSales().subtract(pl.salesReturns()))));
        sb.append(line1).append("\n");
        String gpLabel = pl.grossProfit().compareTo(BigDecimal.ZERO) >= 0 ? "GROSS PROFIT" : "GROSS LOSS";
        sb.append(String.format("  %-40s  Rs. %14s%n", gpLabel, fmt(pl.grossProfit().abs())));
        sb.append(line1).append("\n\n");

        // PROFIT & LOSS ACCOUNT
        sb.append("  ── PROFIT & LOSS ACCOUNT ──────────────────────────────────────────\n\n");
        sb.append(String.format("  %-40s  Rs. %14s%n", gpLabel + " b/d", fmt(pl.grossProfit().abs())));
        sb.append("\n  Operating Expenses:\n");
        if (pl.salariesAndWages().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Salaries & Wages                        Rs. %14s%n", fmt(pl.salariesAndWages())));
        if (pl.rentExpense().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Rent Expense                            Rs. %14s%n", fmt(pl.rentExpense())));
        if (pl.utilitiesExpense().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Utilities                               Rs. %14s%n", fmt(pl.utilitiesExpense())));
        if (pl.freightAndCarriage().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Freight & Carriage                      Rs. %14s%n", fmt(pl.freightAndCarriage())));
        if (pl.repairsAndMaintenance().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Repairs & Maintenance                   Rs. %14s%n", fmt(pl.repairsAndMaintenance())));
        if (pl.advertisingExpense().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Advertising                             Rs. %14s%n", fmt(pl.advertisingExpense())));
        if (pl.bankCharges().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Bank Charges                            Rs. %14s%n", fmt(pl.bankCharges())));
        if (pl.discountAllowed().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Discount Allowed                        Rs. %14s%n", fmt(pl.discountAllowed())));
        if (pl.roundOffExpense().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Round-off                               Rs. %14s%n", fmt(pl.roundOffExpense())));
        if (pl.pettyExpenses().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Petty Expenses                          Rs. %14s%n", fmt(pl.pettyExpenses())));
        if (pl.otherExpenses().compareTo(BigDecimal.ZERO) > 0)
            sb.append(String.format("    Other Expenses                          Rs. %14s%n", fmt(pl.otherExpenses())));
        sb.append(line2).append("\n");
        sb.append(String.format("  Total Operating Expenses                  Rs. %14s%n%n", fmt(pl.totalOperatingExpenses())));

        if (pl.totalOtherIncome().compareTo(BigDecimal.ZERO) > 0) {
            sb.append("  Other Income:\n");
            if (pl.interestIncome().compareTo(BigDecimal.ZERO) > 0)
                sb.append(String.format("    Interest Income                         Rs. %14s%n", fmt(pl.interestIncome())));
            if (pl.otherIncome().compareTo(BigDecimal.ZERO) > 0)
                sb.append(String.format("    Miscellaneous Income                    Rs. %14s%n", fmt(pl.otherIncome())));
            sb.append(line2).append("\n");
            sb.append(String.format("  Total Other Income                        Rs. %14s%n%n", fmt(pl.totalOtherIncome())));
        }

        sb.append(line1).append("\n");
        String npbtLabel = pl.netProfitBeforeTax().compareTo(BigDecimal.ZERO) >= 0
                ? "NET PROFIT BEFORE TAX" : "NET LOSS BEFORE TAX";
        sb.append(String.format("  %-40s  Rs. %14s%n", npbtLabel, fmt(pl.netProfitBeforeTax().abs())));
        if (pl.incomeTaxProvision().compareTo(BigDecimal.ZERO) > 0) {
            sb.append(String.format("  (-) Income Tax Provision                  Rs. %14s%n", fmt(pl.incomeTaxProvision())));
            sb.append(line2).append("\n");
            sb.append(String.format("  NET PROFIT AFTER TAX                      Rs. %14s%n", fmt(pl.netProfitAfterTax().abs())));
        }
        sb.append(line1).append("\n");
        sb.append("\n  Note: Tax provision must be finalized by your CA before filing ITR.\n");
        return sb.toString();
    }

    @FXML private void handleExportTb(ActionEvent e) {
        if (currentTrialBalance == null || currentTrialBalance.isEmpty()) {
            AlertUtil.showWarning("Trial Balance", "No data. Click on the Trial Balance tab first.");
            return;
        }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export Trial Balance");
        chooser.setInitialFileName("Trial_Balance_" + (currentPeriod != null ? currentPeriod : "export") + ".csv");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));
        File f = chooser.showSaveDialog(UiUtil.getActiveWindow());
        if (f == null) return;

        try (java.io.PrintWriter pw = new java.io.PrintWriter(f, java.nio.charset.StandardCharsets.UTF_8)) {
            pw.write(CaDashboardExporter.generateTrialBalanceCsv(currentTrialBalance));
            AlertUtil.showInfo("Export Done", "Trial Balance saved to " + f.getName());
        } catch (Exception ex) {
            AlertUtil.showError("Export Failed", "Error writing file: " + ex.getMessage());
        }
    }

    @FXML private void handleGlVoucherFilter(ActionEvent e) {
        String sel = glVoucherTypeFilter.getValue();
        loadGlVouchers("All Types".equals(sel) ? null : sel);
    }

    @FXML private void handleCloseReopen(ActionEvent e) {
        if (currentStart == null) { AlertUtil.showWarning("FY", "Select a period first."); return; }
        LocalDate fyStart = currentStart.getMonthValue() >= 4
                ? LocalDate.of(currentStart.getYear(), 4, 1)
                : LocalDate.of(currentStart.getYear() - 1, 4, 1);
        LocalDate fyEnd = LocalDate.of(fyStart.getYear() + 1, 3, 31);
        String fyLabel = fyStart.getYear() + "-" + fyEnd.getYear();

        boolean isClosed = currentClosureId >= 0;
        String action = isClosed ? "REOPEN" : "CLOSE";
        String msg = isClosed
            ? "This will REOPEN financial year " + fyLabel + " (" + fyStart + " to " + fyEnd + ").\n\nOpening balance GL vouchers and B/F entries will be deleted.\n\nProceed?"
            : "This will CLOSE financial year " + fyLabel + " (" + fyStart + " to " + fyEnd + ").\n\nGL closing + opening balance vouchers will be posted.\n\nProceed?";

        String confirmTitle = "Confirm FY " + action;
        String confirmDetail = isClosed
            ? "Reopening FY: " + fyLabel
            : "Closing FY: " + fyLabel;
        if (!AlertUtil.showConfirm(confirmTitle, confirmDetail, msg)) return;

        Task<String> task = new Task<>() {
                @Override protected String call() throws Exception {
                    if (isClosed) {
                        yearEndDAO.reopenFinancialYear(currentClosureId, "Reopened from CA Dashboard");
                        return "Financial year reopened successfully.";
                    } else {
                        YearEndDAO.YearEndResult result = yearEndDAO.closeFinancialYear(fyStart, fyEnd);
                        return "Financial year closed. Summary: " + result.itemCount() + " items, ₹ " + fmt(result.totalCostValue()) + " stock value.";
                    }
                }
            };
            task.setOnSucceeded(ev -> { AlertUtil.showInfo("FY " + action, task.getValue()); currentTrialBalance = null; loadData(); });
            task.setOnFailed(ev -> AlertUtil.showError("Error", "Could not " + action.toLowerCase() + " FY: " + task.getException().getMessage()));
            new Thread(task).start();
    }

    @FXML private void handleExport(ActionEvent e) {
        if (currentSummary == null) { AlertUtil.showWarning("Export", "No data. Load a period first."); return; }
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export CA Pack");
        chooser.setInitialFileName("CA_Pack_" + currentPeriod + ".zip");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("ZIP Files", "*.zip"));
        File f = chooser.showSaveDialog(UiUtil.getActiveWindow());
        if (f == null) return;

        ExportStatusPopup.Handle handle = ExportStatusPopup.showProgress("Exporting CA Pack", "Building ZIP...");
        AppExecutor.execute(() -> {
            try {
                CaDashboardExporter.exportToZip(f, currentPeriod, currentSummary, currentGstSummary,
                        currentPnl, currentTrialBalance);
                Platform.runLater(() -> handle.success("Export Done", "Saved to " + f.getName()));
            } catch (Exception ex) {
                Platform.runLater(() -> handle.error("Export Failed", ex.getMessage()));
            }
        });
    }

    @FXML private void openSalesRegister()   { navigateToModule("#reportsNavBtn"); }
    @FXML private void openPurchaseRegister(){ navigateToModule("#reportsNavBtn"); }
    @FXML private void runHealthCheck()      { loadData(); }
    @FXML private void openGstr1()           { navigateToModule("#gstFilingNavBtn"); }
    @FXML private void openGstr3b()          { navigateToModule("#gstFilingNavBtn"); }
    @FXML private void run2bRecon()          { navigateToModule("#gstFilingNavBtn"); }

    private void navigateToModule(String buttonId) {
        try {
            javafx.scene.Node btn = tblGstSummary.getScene().lookup(buttonId);
            if (btn instanceof Button b) { b.fire(); return; }
        } catch (Exception ignored) {}
        AlertUtil.showError("Navigation Error", "Module not accessible from here.");
    }

    // ── Utilities ──────────────────────────────────────────────────────────────

    private String fmt(BigDecimal v) {
        if (v == null) return "0.00";
        return INR.format(v);
    }
}
