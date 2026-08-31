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
import com.saitech.pos.util.GstPeriodUtil;
import com.saitech.pos.util.GstPortalJsonValidator;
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
import java.util.LinkedHashMap;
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
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.ResourceBundle;
import java.util.Set;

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

    // Tab references — used by applySchemeTabVisibility()
    @FXML private Tab dashboardTab;
    @FXML private Tab correctionTab;
    @FXML private Tab gstr1Tab;
    @FXML private Tab iffTab;
    @FXML private Tab pmt06Tab;
    @FXML private Tab gstr3bTab;
    @FXML private Tab cmp08Tab;
    @FXML private Tab gstr4Tab;
    @FXML private Tab reconTab;
    @FXML private Tab validationTab;
    @FXML private Tab uploadHistoryTab;

    // Dashboard card labels — relabeled per scheme
    @FXML private Label dashCard1Title;
    @FXML private Label dashCard1Sub;
    @FXML private Label dashCard2Title;
    @FXML private Label dashCard2Sub;
    @FXML private Label dashCard3Title;
    @FXML private Label dashCard3Sub;
    @FXML private Label dashActionHint;

    // New tab tables
    @FXML private TableView<Map<String, Object>> iffTable;
    @FXML private TableView<Map<String, Object>> pmt06Table;
    @FXML private TableView<Map<String, Object>> cmp08Table;
    @FXML private TableView<Map<String, Object>> gstr4Table;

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
        applySchemeTabVisibility();
        Platform.runLater(this::setupDueDateBanner);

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
        // Load scheme from company settings — drives which periods are shown
        String scheme = "MONTHLY";
        try {
            com.saitech.pos.model.CompanySettings cs = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
            if (cs != null && cs.getGstFilingScheme() != null) scheme = cs.getGstFilingScheme();
        } catch (Exception ignored) {}

        List<String> periods = com.saitech.pos.service.GstDueDateService.allowedPeriods(scheme);

        periodSelector.setItems(FXCollections.observableArrayList(periods));

        periodSelector.setConverter(new javafx.util.StringConverter<String>() {
            @Override
            public String toString(String object) {
                if (object == null) return null;
                if (object.endsWith("-Q1")) return object + " (Apr-Jun)";
                if (object.endsWith("-Q2")) return object + " (Jul-Sep)";
                if (object.endsWith("-Q3")) return object + " (Oct-Dec)";
                if (object.endsWith("-Q4")) return object.substring(0, 4) + "-Q4 (Jan-Mar)";
                if (object.endsWith("-FY")) return "FY " + object.substring(0, 4) + "-" + (Integer.parseInt(object.substring(0, 4)) + 1);
                return object;
            }
            @Override
            public String fromString(String string) { return string; }
        });

        periodSelector.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (newVal != null) {
                updatePeriodDates(newVal);
                if (periodStart != null && periodEnd != null) {
                    loadPeriodData(newVal);
                }
            }
        });
        periodSelector.setValue(periods.get(0));
    }

    /**
     * Shows/hides tabs and relabels dashboard cards based on the company's GST filing scheme.
     * MONTHLY  → GSTR-1, GSTR-3B, Reconciliation visible; IFF/PMT-06/CMP-08/GSTR-4 hidden
     * QRMP     → GSTR-1(renamed), IFF, PMT-06, GSTR-3B visible; CMP-08/GSTR-4/Recon-partial hidden
     * COMPOSITION → CMP-08, GSTR-4 visible; GSTR-1/GSTR-3B/Reconciliation/IFF/PMT-06 hidden
     */
    private void applySchemeTabVisibility() {
        String scheme = "MONTHLY";
        try {
            com.saitech.pos.model.CompanySettings cs = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
            if (cs != null && cs.getGstFilingScheme() != null) scheme = cs.getGstFilingScheme().toUpperCase();
        } catch (Exception ignored) {}

        boolean isMonthly     = "MONTHLY".equals(scheme);
        boolean isQrmp        = "QRMP".equals(scheme);
        boolean isComposition = "COMPOSITION".equals(scheme);

        // Tabs visible for each scheme
        setTabVisible(gstr1Tab,         isMonthly || isQrmp);
        setTabVisible(iffTab,           isQrmp);
        setTabVisible(pmt06Tab,         isQrmp);
        setTabVisible(gstr3bTab,        isMonthly || isQrmp);
        setTabVisible(cmp08Tab,         isComposition);
        setTabVisible(gstr4Tab,         isComposition);
        setTabVisible(reconTab,         isMonthly || isQrmp);   // Composition has no ITC

        // Rename GSTR-1 tab for QRMP (also covers IFF quarterly)
        if (gstr1Tab != null) {
            gstr1Tab.setText(isQrmp ? "GSTR-1 / IFF (Quarterly)" : "GSTR-1 Details");
        }

        // Relabel dashboard cards per scheme
        if (isComposition) {
            setLabel(dashCard1Title, "Quarterly Turnover (CMP-08)");
            setLabel(dashCard1Sub,   "Total Sales");
            setLabel(dashCard2Title, "Tax Payable @ Composition Rate");
            setLabel(dashCard2Sub,   "Self-Assessed Tax");
            setLabel(dashCard3Title, "GSTR-4 Status (Annual)");
            setLabel(dashCard3Sub,   "Annual Return");
            setLabel(dashActionHint, "* Composition dealers pay tax from own funds. Cannot collect GST from customers.");
            if (adjustItcBtn != null) adjustItcBtn.setVisible(false); // No ITC for Composition
        } else if (isQrmp) {
            setLabel(dashCard1Title, "Quarterly Outward Supplies (GSTR-1/IFF)");
            setLabel(dashCard1Sub,   "Taxable");
            setLabel(dashCard2Title, "Monthly PMT-06 / ITC Available");
            setLabel(dashCard2Sub,   "ITC (GSTR-2B)");
            setLabel(dashCard3Title, "Quarterly Net Tax Payable (GSTR-3B)");
            setLabel(dashCard3Sub,   "Payable");
            setLabel(dashActionHint, "* File IFF by 13th for M1/M2. Pay PMT-06 by 25th. File GSTR-3B quarterly.");
        }
        // MONTHLY: defaults already set in FXML
    }

    /** Safely show or hide a tab from the tab pane. */
    private void setTabVisible(Tab tab, boolean visible) {
        if (tab == null || mainTabPane == null) return;
        if (visible && !mainTabPane.getTabs().contains(tab)) {
            mainTabPane.getTabs().add(tab);
        } else if (!visible) {
            mainTabPane.getTabs().remove(tab);
        }
    }

    /** Safely set a label's text if the label is not null. */
    private void setLabel(Label lbl, String text) {
        if (lbl != null) lbl.setText(text);
    }

    private List<Map<String, Object>> filterRows(List<Map<String, Object>> rows, String... sections) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (rows == null) return out;
        java.util.Set<String> allowed = new java.util.HashSet<>(java.util.Arrays.asList(sections));
        for (Map<String, Object> row : rows) {
            if (allowed.contains(String.valueOf(row.get("section")))) out.add(row);
        }
        return out;
    }

    private Map<String, Object> buildReturnPayload(String gstin, String snapshotPeriod, String returnType,
                                                   LocalDate start, LocalDate end, List<Map<String, Object>> rows) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("gstin", gstin);
        payload.put("return_type", returnType);
        payload.put("internal_period", periodSelector != null ? periodSelector.getValue() : snapshotPeriod);
        payload.put("snapshot_period", snapshotPeriod);
        payload.put("portal_period", GstPeriodUtil.toPortalPeriod(end));
        payload.put("period_start", start.toString());
        payload.put("period_end", end.toString());
        payload.put("generated_at", LocalDateTime.now().toString());
        payload.put("basis", "Books-derived CA review summary. Validate against GST portal/offline utility before statutory filing.");
        payload.put("rows", rows != null ? rows : List.of());
        return payload;
    }

    private Map<String, Object> buildGstr3bWorkpaperPayload(String gstin, String snapshotPeriod,
                                                            LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = taxReportDAO.getGstr3bReport(start, end,
                periodSelector != null ? periodSelector.getValue() : snapshotPeriod);
        Map<String, Object> payload = buildReturnPayload(gstin, snapshotPeriod, "GSTR3B_WORKPAPER", start, end, rows);
        payload.put("portal_action", "Open GST Portal > Services > Returns > Returns Dashboard > GSTR-3B, verify system-generated values, enter/confirm the table values from rows, make payment, then file with EVC/DSC.");
        payload.put("upload_file", "No direct upload file generated by ArogyaPOS for GSTR-3B; GST portal filing is dashboard-based/system-assisted.");
        return payload;
    }

    private Set<String> iffFurnishedMonthKeysForSelectedQuarter() {
        Set<String> furnished = new HashSet<>();
        String selected = periodSelector != null ? periodSelector.getValue() : null;
        if (!GstPeriodUtil.isQuarter(selected)) return furnished;
        List<String> months = GstPeriodUtil.monthKeys(selected);
        for (int i = 0; i < Math.min(2, months.size()); i++) {
            YearMonth ym = YearMonth.parse(months.get(i));
            String snapshotPeriod = GstPeriodUtil.toSnapshotPeriod(ym.atEndOfMonth());
            if (snapshotService.getLatestSnapshot(snapshotPeriod, "IFF").isPresent()) {
                furnished.add(months.get(i));
            }
        }
        return furnished;
    }

    private String buildFilingInstructions(String scheme, String period, String gstin, File gstr1File,
                                           File gstr3bFile, File pmt06File) {
        boolean qrmp = "QRMP".equalsIgnoreCase(scheme);
        StringBuilder sb = new StringBuilder();
        sb.append("ArogyaPOS GST Filing Pack").append(System.lineSeparator());
        sb.append("GSTIN: ").append(gstin).append(System.lineSeparator());
        sb.append("Scheme: ").append(qrmp ? "QRMP (Quarterly Return, Monthly Payment)" : "Monthly Regular").append(System.lineSeparator());
        sb.append("Period: ").append(period).append(System.lineSeparator());
        sb.append("Generated At: ").append(LocalDateTime.now()).append(System.lineSeparator());
        sb.append(System.lineSeparator());
        sb.append("Files in this folder").append(System.lineSeparator());
        sb.append("1) ").append(gstr1File.getName()).append(" — GST portal upload JSON for ")
                .append(qrmp ? "quarterly GSTR-1" : "monthly GSTR-1").append(".").append(System.lineSeparator());
        sb.append("2) ").append(gstr3bFile.getName()).append(" — GSTR-3B portal-entry workpaper. This is NOT an upload JSON.").append(System.lineSeparator());
        if (pmt06File != null) {
            sb.append("3) ").append(pmt06File.getName()).append(" — PMT-06 self-assessment challan workpaper for QRMP Month 1/2.").append(System.lineSeparator());
        }
        sb.append(System.lineSeparator());
        sb.append("GST portal steps").append(System.lineSeparator());
        if (qrmp) {
            sb.append("A) If using IFF for Month 1/2, upload the generated IFF JSON files before filing quarterly GSTR-1. ArogyaPOS excludes IFF-furnished B2B months from quarterly GSTR-1 to avoid duplication.").append(System.lineSeparator());
            sb.append("B) Pay PMT-06 for Month 1 and Month 2 on the GST portal using the PMT-06 workpaper.").append(System.lineSeparator());
            sb.append("C) Upload ").append(gstr1File.getName()).append(" in quarterly GSTR-1/IFF/GSTR-1 upload flow and file GSTR-1.").append(System.lineSeparator());
            sb.append("D) Download/import GSTR-2B from GST portal into ArogyaPOS and review reconciliation.").append(System.lineSeparator());
            sb.append("E) Open GSTR-3B for the quarter on GST portal, verify auto-populated values, use ")
                    .append(gstr3bFile.getName()).append(" to confirm/edit values, make payment, then file with EVC/DSC.").append(System.lineSeparator());
        } else {
            sb.append("A) Upload ").append(gstr1File.getName()).append(" in monthly GSTR-1 upload flow and file GSTR-1.").append(System.lineSeparator());
            sb.append("B) Download/import GSTR-2B from GST portal into ArogyaPOS and review reconciliation.").append(System.lineSeparator());
            sb.append("C) Open GSTR-3B for the month on GST portal, verify auto-populated values, use ")
                    .append(gstr3bFile.getName()).append(" to confirm/edit values, make payment, then file with EVC/DSC.").append(System.lineSeparator());
        }
        sb.append("F) Copy ARN/reference from GST portal back into ArogyaPOS using 'Log GST ARN', then Mark as Filed to lock the period.").append(System.lineSeparator());
        sb.append(System.lineSeparator());
        sb.append("Important: GSTR-3B is portal-dashboard filing/system-assisted. ArogyaPOS intentionally does not label its 3B workpaper as direct upload JSON.").append(System.lineSeparator());
        return sb.toString();
    }

    private List<Map<String, Object>> buildPmt06Rows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        List<String> months = GstPeriodUtil.isQuarter(periodSelector.getValue())
                ? GstPeriodUtil.monthKeys(periodSelector.getValue()).subList(0, 2)
                : List.of(YearMonth.from(periodStart).toString());

        for (String month : months) {
            YearMonth ym = YearMonth.parse(month);
            com.saitech.pos.dto.DashboardSummary summary = dashboardService.getSummary(ym.atDay(1), ym.atEndOfMonth());
            BigDecimal eligibleItc = summary.getItcAvailable().add(summary.getOpeningItc()).subtract(summary.getItcReversed());
            BigDecimal cashPayable = summary.getOutputTax().subtract(eligibleItc).max(BigDecimal.ZERO);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("tax_period", month);
            row.put("method", "SAM");
            row.put("outward_taxable", summary.getTotalSales());
            row.put("output_tax", summary.getOutputTax());
            row.put("eligible_itc_net", eligibleItc);
            row.put("cash_payable_pmt06", cashPayable);
            row.put("due_date", ym.plusMonths(1).atDay(25).toString());
            rows.add(row);
        }
        return rows;
    }

    private List<Map<String, Object>> buildCmp08Rows(LocalDate start, LocalDate end) {
        com.saitech.pos.dto.DashboardSummary summary = dashboardService.getSummary(start, end);
        BigDecimal rate = resolveCompositionRate();
        BigDecimal taxPayable = summary.getTotalSales().multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);

        Map<String, Object> row = new LinkedHashMap<>();
        row.put("period_start", start.toString());
        row.put("period_end", end.toString());
        row.put("outward_turnover", summary.getTotalSales());
        row.put("composition_rate_percent", rate);
        row.put("tax_payable_from_own_funds", taxPayable);
        row.put("itc_claim_allowed", "NO");
        row.put("customer_gst_collection_allowed", "NO");
        row.put("due_date", end.plusMonths(1).withDayOfMonth(18).toString());
        return List.of(row);
    }

    private List<Map<String, Object>> buildGstr4Rows() {
        List<Map<String, Object>> rows = new ArrayList<>();
        for (String quarter : annualQuarterKeys(periodSelector.getValue())) {
            GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(quarter);
            Map<String, Object> row = new LinkedHashMap<>(buildCmp08Rows(range.start(), range.end()).get(0));
            row.put("quarter", quarter);
            rows.add(row);
        }
        BigDecimal totalTurnover = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        for (Map<String, Object> row : rows) {
            totalTurnover = totalTurnover.add((BigDecimal) row.getOrDefault("outward_turnover", BigDecimal.ZERO));
            totalTax = totalTax.add((BigDecimal) row.getOrDefault("tax_payable_from_own_funds", BigDecimal.ZERO));
        }
        Map<String, Object> total = new LinkedHashMap<>();
        total.put("quarter", "ANNUAL_TOTAL");
        total.put("period_start", periodStart.toString());
        total.put("period_end", periodEnd.toString());
        total.put("outward_turnover", totalTurnover);
        total.put("composition_rate_percent", resolveCompositionRate());
        total.put("tax_payable_from_own_funds", totalTax);
        total.put("due_date", LocalDate.of(periodEnd.getYear(), 6, 30).toString());
        rows.add(total);
        return rows;
    }

    private List<String> annualQuarterKeys(String selectedPeriod) {
        int fyStart = periodStart != null ? periodStart.getYear() : LocalDate.now().getYear();
        if (selectedPeriod != null && selectedPeriod.endsWith("-FY")) {
            fyStart = Integer.parseInt(selectedPeriod.substring(0, 4));
        }
        return List.of(fyStart + "-Q1", fyStart + "-Q2", fyStart + "-Q3", fyStart + "-Q4");
    }

    private BigDecimal resolveCompositionRate() {
        try {
            CompanySettings settings = companySettingsDAO.getSettings();
            String vertical = settings != null && settings.getBusinessVertical() != null
                    ? settings.getBusinessVertical().toUpperCase() : "";
            if (vertical.contains("RESTAURANT")) return new BigDecimal("5.00");
            if (vertical.contains("SERVICE")) return new BigDecimal("6.00");
        } catch (Exception ignored) {}
        return new BigDecimal("1.00");
    }

    // -------------------------------------------------------------------------
    // Scheme-specific filing handlers
    // -------------------------------------------------------------------------

    @FXML
    private void handleGenerateIff() {
        if (!GstPeriodUtil.isQuarter(periodSelector.getValue())) {
            AlertUtil.showWarning("IFF", "Select a QRMP quarterly period. IFF applies only to Month 1 and Month 2 of a quarter.");
            return;
        }
        AppExecutor.execute(() -> {
            try {
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                List<Map<String, Object>> generated = new ArrayList<>();
                List<String> months = GstPeriodUtil.monthKeys(periodSelector.getValue());
                for (int i = 0; i < Math.min(2, months.size()); i++) {
                    YearMonth ym = YearMonth.parse(months.get(i));
                    List<Map<String, Object>> rows = taxReportDAO.getGSTR1Report(ym.atDay(1), ym.atEndOfMonth());
                    List<Map<String, Object>> b2bRows = filterRows(rows, "B2B");
                    String snapshotPeriod = GstPeriodUtil.toSnapshotPeriod(ym.atEndOfMonth());
                    String json = gstr1JsonBuilder.buildIffJson(gstin, snapshotPeriod, ym.atDay(1), ym.atEndOfMonth());
                    GstPortalJsonValidator.requireUploadReady("IFF", json);
                    exportService.exportJson(snapshotPeriod, "IFF", json);
                    snapshotService.saveSnapshot(new GstReturnSnapshot(0, 0, gstin,
                            snapshotPeriod, "IFF", json, "DRAFT", LocalDateTime.now()));
                    Map<String, Object> displayPayload = buildReturnPayload(gstin, snapshotPeriod,
                            "IFF", ym.atDay(1), ym.atEndOfMonth(), b2bRows);
                    generated.add(displayPayload);
                }
                Platform.runLater(() -> {
                    setupDynamicTable(iffTable, generated);
                    AlertUtil.showInfo("IFF Generated", "IFF B2B summaries generated/exported for Month 1 and Month 2 of the selected quarter.");
                });
            } catch (Exception e) {
                logger.error("Failed to generate IFF", e);
                Platform.runLater(() -> AlertUtil.showError("IFF Failed", e.getMessage()));
            }
        });
    }

    @FXML
    private void handleViewIffInvoices() {
        if (!GstPeriodUtil.isQuarter(periodSelector.getValue())) {
                AlertUtil.showWarning("IFF", "Select a QRMP quarterly period to view Month 1 and Month 2 B2B invoices.");
            return;
        }
        AppExecutor.execute(() -> {
            List<Map<String, Object>> data = new ArrayList<>();
            List<String> months = GstPeriodUtil.monthKeys(periodSelector.getValue());
            for (int i = 0; i < Math.min(2, months.size()); i++) {
                YearMonth ym = YearMonth.parse(months.get(i));
                data.addAll(filterRows(taxReportDAO.getGSTR1Report(ym.atDay(1), ym.atEndOfMonth()), "B2B", "B2BA"));
            }
            Platform.runLater(() -> setupDynamicTable(iffTable, data));
        });
    }

    @FXML
    private void handleCalculatePmt06() {
        if (periodStart == null || periodEnd == null) return;
        AppExecutor.execute(() -> Platform.runLater(() -> setupDynamicTable(pmt06Table, buildPmt06Rows())));
    }

    @FXML
    private void handleGeneratePmt06() {
        AppExecutor.execute(() -> {
            try {
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                List<Map<String, Object>> rows = buildPmt06Rows();
                Map<String, Object> payload = buildReturnPayload(gstin, getFp(), "PMT06_WORKPAPER", periodStart, periodEnd, rows);
                String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(payload);
                File file = exportService.exportJson(getFp(), "PMT06_WORKPAPER", json);
                snapshotService.saveSnapshot(new GstReturnSnapshot(0, 0, gstin, getFp(), "PMT06_WORKPAPER", json, "DRAFT", LocalDateTime.now()));
                Platform.runLater(() -> {
                    setupDynamicTable(pmt06Table, rows);
                    AlertUtil.showInfo("PMT-06 Workpaper Generated", "PMT-06 self-assessment workpaper exported to:\n" + file.getAbsolutePath()
                            + "\n\nPortal action: create/pay PMT-06 challan on the GST portal for the displayed month(s).");
                });
            } catch (Exception e) {
                logger.error("Failed to generate PMT-06", e);
                Platform.runLater(() -> AlertUtil.showError("PMT-06 Failed", e.getMessage()));
            }
        });
    }

    @FXML
    private void handleCalculateCmp08() {
        if (periodStart == null || periodEnd == null) return;
        AppExecutor.execute(() -> Platform.runLater(() -> setupDynamicTable(cmp08Table, buildCmp08Rows(periodStart, periodEnd))));
    }

    @FXML
    private void handleGenerateCmp08() {
        AppExecutor.execute(() -> {
            try {
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                List<Map<String, Object>> rows = buildCmp08Rows(periodStart, periodEnd);
                Map<String, Object> payload = buildReturnPayload(gstin, getFp(), "CMP08_WORKPAPER", periodStart, periodEnd, rows);
                String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(payload);
                File file = exportService.exportJson(getFp(), "CMP08_WORKPAPER", json);
                snapshotService.saveSnapshot(new GstReturnSnapshot(0, 0, gstin, getFp(), "CMP08_WORKPAPER", json, "DRAFT", LocalDateTime.now()));
                Platform.runLater(() -> {
                    setupDynamicTable(cmp08Table, rows);
                    AlertUtil.showInfo("CMP-08 Workpaper Generated", "CMP-08 quarterly self-assessed workpaper exported to:\n" + file.getAbsolutePath());
                });
            } catch (Exception e) {
                logger.error("Failed to generate CMP-08", e);
                Platform.runLater(() -> AlertUtil.showError("CMP-08 Failed", e.getMessage()));
            }
        });
    }

    @FXML
    private void handleGenerateGstr4() {
        AppExecutor.execute(() -> Platform.runLater(() -> setupDynamicTable(gstr4Table, buildGstr4Rows())));
    }

    @FXML
    private void handleExportGstr4() {
        AppExecutor.execute(() -> {
            try {
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                List<Map<String, Object>> rows = buildGstr4Rows();
                Map<String, Object> payload = buildReturnPayload(gstin, getFp(), "GSTR4_WORKPAPER", periodStart, periodEnd, rows);
                String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(payload);
                File file = exportService.exportJson(getFp(), "GSTR4_WORKPAPER", json);
                snapshotService.saveSnapshot(new GstReturnSnapshot(0, 0, gstin, getFp(), "GSTR4_WORKPAPER", json, "DRAFT", LocalDateTime.now()));
                Platform.runLater(() -> {
                    setupDynamicTable(gstr4Table, rows);
                    AlertUtil.showInfo("GSTR-4 Workpaper Exported", "GSTR-4 annual composition workpaper exported to:\n" + file.getAbsolutePath());
                });
            } catch (Exception e) {
                logger.error("Failed to export GSTR-4", e);
                Platform.runLater(() -> AlertUtil.showError("GSTR-4 Failed", e.getMessage()));
            }
        });
    }

    /** Shows an informational banner in the GST Filing screen listing upcoming due dates. */
    private void setupDueDateBanner() {
        try {
            com.saitech.pos.service.GstDueDateService svc = com.saitech.pos.service.GstDueDateService.getInstance();
            java.util.List<com.saitech.pos.service.GstDueDateService.DueDateAlert> alerts = svc.getUpcomingDueDates();
            if (alerts.isEmpty()) return;

            com.saitech.pos.service.GstDueDateService.FilingScheme scheme = svc.getCurrentScheme();
            javafx.scene.layout.VBox banner = new javafx.scene.layout.VBox(4);
            banner.setStyle("-fx-background-color: #fff8e1; -fx-padding: 10 14 10 14; -fx-background-radius: 8; -fx-border-color: #f9a825; -fx-border-radius: 8; -fx-border-width: 1;");

            javafx.scene.control.Label title = new javafx.scene.control.Label(
                "📅  GST Filing Due Dates — " + com.saitech.pos.service.GstDueDateService.schemeLabel(scheme.name()));
            title.setStyle("-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: #e65100;");
            banner.getChildren().add(title);

            java.time.format.DateTimeFormatter fmt = java.time.format.DateTimeFormatter.ofPattern("dd MMM yyyy");
            for (com.saitech.pos.service.GstDueDateService.DueDateAlert a : alerts) {
                String icon = a.isOverdue() ? "🔴" : a.isDueSoon() ? "🟡" : "🟢";
                String overdueNote = a.isOverdue() ? " ⚠️ OVERDUE" : a.isDueSoon() ? " — DUE SOON" : "";
                javafx.scene.control.Label row = new javafx.scene.control.Label(
                    icon + "  " + a.returnType() + " — Due: " + a.dueDate().format(fmt)
                    + "  |  " + a.description() + overdueNote);
                row.setStyle("-fx-font-size: 12px; -fx-text-fill: " + (a.isOverdue() ? "#c62828" : "#333") + ";");
                banner.getChildren().add(row);
            }

            if (rootPane != null) rootPane.getChildren().add(0, banner);
        } catch (Exception e) {
            logger.warn("Could not load GST due date banner: {}", e.getMessage());
        }
    }

    private void updatePeriodDates(String newVal) {
        GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(newVal);
        periodStart = range.start();
        periodEnd = range.end();
    }

    private String getFp() {
        if (periodEnd != null) {
            return GstPeriodUtil.toSnapshotPeriod(periodEnd);
        }
        return periodSelector.getValue().replace("-", "");
    }

    private String getFpLegacy() {
        if (periodEnd != null) {
            return GstPeriodUtil.toPortalPeriod(periodEnd);
        }
        String p = periodSelector.getValue();
        try {
            return GstPeriodUtil.toPortalPeriod(GstPeriodUtil.parseRange(p).end());
        } catch (RuntimeException ignored) {
            // Legacy monthly fallback for older stored values.
        }
        if (p != null && p.length() >= 7 && p.charAt(4) == '-') return p.substring(5, 7) + p.substring(0, 4);
        return p;
    }

    private String getNextPeriod(String current) {
        return GstPeriodUtil.nextPeriod(current);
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
            statusBadge.setStyle(statusBadgeStyle("#fee2e2", "#991b1b"));
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(true);
        } else if ("FILED".equals(gstr1Status)) {
            statusBadge.setText("FILED");
            statusBadge.setStyle(statusBadgeStyle("#dcfce7", "#166534"));
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(false);
        } else if ("EXPORTED".equals(gstr1Status)) {
            statusBadge.setText("READY");
            statusBadge.setStyle(statusBadgeStyle("#e0f2fe", "#075985"));
            markFiledBtn.setDisable(false);
            exportJsonBtn.setDisable(false);
            uploadToGstBtn.setDisable(false);
        } else if ("GENERATED".equals(gstr1Status)) {
            statusBadge.setText("GENERATED");
            statusBadge.setStyle(statusBadgeStyle("#fef9c3", "#854d0e"));
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(false);
            uploadToGstBtn.setDisable(false);
        } else {
            statusBadge.setText("DRAFT");
            statusBadge.setStyle(statusBadgeStyle("#f1f5f9", "#475569"));
            markFiledBtn.setDisable(true);
            exportJsonBtn.setDisable(true);
            uploadToGstBtn.setDisable(true);
        }
    }

    private String statusBadgeStyle(String background, String text) {
        return "-fx-padding: 5 11; "
                + "-fx-background-color: " + background + "; "
                + "-fx-text-fill: " + text + "; "
                + "-fx-background-radius: 999; "
                + "-fx-font-weight: 900; "
                + "-fx-font-size: 11.5px;";
    }

    private void loadDashboardSummary() {
        String period = periodSelector.getValue();
        if (period == null)
            return;

        AppExecutor.execute(() -> {
            try {
                GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(period);
                java.time.LocalDate start = range.start();
                java.time.LocalDate end = range.end();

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
            List<ValidationIssue> issues = validationService.runValidations(periodSelector.getValue(), periodStart, periodEnd);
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
                String scheme = settings != null && settings.getGstFilingScheme() != null
                        ? settings.getGstFilingScheme().toUpperCase() : "MONTHLY";

                if ("COMPOSITION".equals(scheme)) {
                    List<Map<String, Object>> rows = GstPeriodUtil.isFinancialYear(period)
                            ? buildGstr4Rows()
                            : buildCmp08Rows(periodStart, periodEnd);
                    String returnType = GstPeriodUtil.isFinancialYear(period) ? "GSTR4_WORKPAPER" : "CMP08_WORKPAPER";
                    Map<String, Object> payload = buildReturnPayload(gstin, fp, returnType, periodStart, periodEnd, rows);
                    String json = new ObjectMapper().writerWithDefaultPrettyPrinter().writeValueAsString(payload);
                    snapshotService.saveSnapshot(
                            new GstReturnSnapshot(0, 0, gstin, fp, returnType, json, "DRAFT", LocalDateTime.now()));
                    Platform.runLater(() -> {
                        gstFilingPeriodDAO.updateStatuses(period, "GENERATED", "GENERATED");
                        loadPeriodData(period);
                        if ("GSTR4_WORKPAPER".equals(returnType)) setupDynamicTable(gstr4Table, rows);
                        else setupDynamicTable(cmp08Table, rows);
                        AlertUtil.showInfo("Generated", returnType + " generated as a CA workpaper. It is not a GST portal upload JSON.");
                    });
                    return;
                }

                // Generate GSTR-1 JSON. Under QRMP, exclude Month 1/2 B2B invoices
                // already furnished through IFF to avoid duplicate quarterly upload.
                Set<String> iffFurnishedMonths = "QRMP".equals(scheme) ? iffFurnishedMonthKeysForSelectedQuarter() : Set.of();
                String gstr1Json = gstr1JsonBuilder.buildGstr1Json(gstin, fp, periodStart, periodEnd, iffFurnishedMonths);
                GstPortalJsonValidator.requireUploadReady("GSTR1", gstr1Json);
                snapshotService.saveSnapshot(
                        new GstReturnSnapshot(0, 0, gstin, fp, "GSTR1", gstr1Json, "DRAFT", LocalDateTime.now()));

                // Generate GSTR-3B portal-entry workpaper. GSTR-3B is filed from the
                // GST portal dashboard; do not present this as an upload JSON.
                String gstr3bJson = new ObjectMapper().writerWithDefaultPrettyPrinter()
                        .writeValueAsString(buildGstr3bWorkpaperPayload(gstin, fp, periodStart, periodEnd));
                snapshotService.saveSnapshot(
                        new GstReturnSnapshot(0, 0, gstin, fp, "GSTR3B_WORKPAPER", gstr3bJson, "DRAFT", LocalDateTime.now()));

                if ("QRMP".equals(scheme)) {
                    List<Map<String, Object>> pmt06Rows = buildPmt06Rows();
                    String pmt06Json = new ObjectMapper().writerWithDefaultPrettyPrinter()
                            .writeValueAsString(buildReturnPayload(gstin, fp, "PMT06_WORKPAPER", periodStart, periodEnd, pmt06Rows));
                    snapshotService.saveSnapshot(
                            new GstReturnSnapshot(0, 0, gstin, fp, "PMT06_WORKPAPER", pmt06Json, "DRAFT", LocalDateTime.now()));
                }

                Platform.runLater(() -> {
                    gstFilingPeriodDAO.updateStatuses(period, "GENERATED", "GENERATED");
                    loadPeriodData(period);
                    AlertUtil.showInfo("Generated",
                            ("QRMP".equals(scheme)
                                    ? "QRMP filing artifacts generated: GSTR-1 upload JSON, GSTR-3B workpaper, and PMT-06 workpaper. IFF-furnished Month 1/2 B2B invoices are excluded from quarterly GSTR-1."
                                    : "Monthly filing artifacts generated: GSTR-1 upload JSON and GSTR-3B portal-entry workpaper."));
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
                CompanySettings settings = companySettingsDAO.getSettings();
                String gstin = settings != null && settings.getGstin() != null ? settings.getGstin() : "YOUR_GSTIN";
                String scheme = settings != null && settings.getGstFilingScheme() != null
                        ? settings.getGstFilingScheme().toUpperCase() : "MONTHLY";

                if ("COMPOSITION".equals(scheme)) {
                    String type = GstPeriodUtil.isFinancialYear(period) ? "GSTR4_WORKPAPER" : "CMP08_WORKPAPER";
                    Optional<GstReturnSnapshot> snap = snapshotService.getLatestSnapshot(fp, type);
                    if (snap.isEmpty()) {
                        Platform.runLater(() -> AlertUtil.showWarning("Missing Data", "Please generate " + type + " first."));
                        return;
                    }
                    File file = exportService.exportJson(fp, type, snap.get().jsonData());
                    gstUploadDAO.saveLog(GstUploadLog.builder()
                            .gstin(gstin)
                            .period(fp)
                            .type(type + "_EXPORT")
                            .status("SUCCESS")
                            .referenceId("MANUAL EXPORT")
                            .createdAt(LocalDateTime.now())
                            .build());
                    Platform.runLater(() -> {
                        gstFilingPeriodDAO.touchPortalPackExported(period);
                        loadPeriodData(period);
                        AlertUtil.showInfo("Exported", type + " exported to:\n" + file.getAbsolutePath()
                                + "\n\nThis is a CA workpaper, not a GST portal upload JSON.");
                    });
                    return;
                }

                // Get snapshots
                Optional<GstReturnSnapshot> gstr1Snap = snapshotService.getLatestSnapshot(fp, "GSTR1");
                Optional<GstReturnSnapshot> gstr3bSnap = snapshotService.getLatestSnapshot(fp, "GSTR3B_WORKPAPER");

                if (gstr1Snap.isEmpty() || gstr3bSnap.isEmpty()) {
                    Platform.runLater(() -> AlertUtil.showWarning("Missing Data", "Please generate returns first."));
                    return;
                }

                // Export to structured local folders. Only GSTR-1 is a portal upload JSON.
                // GSTR-3B is a portal-entry workpaper.
                GstPortalJsonValidator.requireUploadReady("GSTR1", gstr1Snap.get().jsonData());
                File gstr1File = exportService.exportJson(fp, "GSTR1", gstr1Snap.get().jsonData());
                File gstr3bFile = exportService.exportJson(fp, "GSTR3B_WORKPAPER", gstr3bSnap.get().jsonData());

                Optional<GstReturnSnapshot> pmt06Snap = snapshotService.getLatestSnapshot(fp, "PMT06_WORKPAPER");
                File pmt06File = pmt06Snap.isPresent()
                        ? exportService.exportJson(fp, "PMT06_WORKPAPER", pmt06Snap.get().jsonData())
                        : null;
                File instructionsFile = exportService.exportText(fp, "filing_instructions.txt",
                        buildFilingInstructions(scheme, period, gstin, gstr1File, gstr3bFile, pmt06File));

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
                            "GST filing pack exported to:\n" + gstr1File.getParentFile().getAbsolutePath()
                                    + "\n\nUpload file: " + gstr1File.getName()
                                    + "\nPortal-entry sheet: " + gstr3bFile.getName()
                                    + (pmt06File != null ? "\nQRMP challan sheet: " + pmt06File.getName() : "")
                                    + "\nInstructions: " + instructionsFile.getName());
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
