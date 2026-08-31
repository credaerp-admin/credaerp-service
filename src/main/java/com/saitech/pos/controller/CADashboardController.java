package com.saitech.pos.controller;

import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.dto.DashboardSummary;
import com.saitech.pos.service.CADashboardService;
import com.saitech.pos.service.GstDiagnosticService;
import com.saitech.pos.util.AlertUtil;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.ExportStatusPopup;
import com.saitech.pos.util.TableFormatUtil;
import com.saitech.pos.util.GstPeriodUtil;
import com.saitech.pos.model.ColumnType;
import com.saitech.pos.util.UiUtil;
import javafx.application.Platform;
import javafx.stage.FileChooser;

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
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.Button;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.VBox;

import java.io.File;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.net.URL;
import java.time.LocalDate;
import java.time.Month;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.ResourceBundle;

public class CADashboardController implements Initializable {
    private static final org.slf4j.Logger logger = org.slf4j.LoggerFactory.getLogger(CADashboardController.class);

    private DashboardSummary currentSummary;
    private List<Map<String, Object>> currentGstSummary;
    private String currentPeriod;


    @FXML private ComboBox<String> periodSelector;
    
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
    @FXML private VBox insightsContainer;

    private CADashboardService dashboardService;
    private TaxReportDAO taxReportDAO;
    private GstDiagnosticService diagnosticService;

    @FXML private javafx.scene.layout.VBox rootPane;

    @Override
    public void initialize(URL url, ResourceBundle resourceBundle) {
        if (!com.saitech.pos.util.AuthorizationService.requirePermission(com.saitech.pos.util.Permission.CA_DASHBOARD, rootPane)) return;
        dashboardService = new CADashboardService();
        taxReportDAO = new TaxReportDAO();
        diagnosticService = new GstDiagnosticService(taxReportDAO);

        setupTable();
        setupSelectors();
        loadData();
    }

    private void setupTable() {
        TableFormatUtil.configureStandardTable(tblGstSummary);
        tblGstSummary.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY);
        
        colRate.setMaxWidth(1f * Integer.MAX_VALUE * 10);
        colTaxable.setMaxWidth(1f * Integer.MAX_VALUE * 20);
        colCgst.setMaxWidth(1f * Integer.MAX_VALUE * 15);
        colSgst.setMaxWidth(1f * Integer.MAX_VALUE * 15);
        colIgst.setMaxWidth(1f * Integer.MAX_VALUE * 15);
        colTotalTax.setMaxWidth(1f * Integer.MAX_VALUE * 25);

        colRate.setCellValueFactory(cd -> new SimpleStringProperty(String.valueOf(cd.getValue().get("rate")) + "%"));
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

    private void setupSelectors() {
        // Load filing scheme from company settings — same as GstFilingController
        String scheme = "MONTHLY";
        try {
            com.saitech.pos.model.CompanySettings cs = new com.saitech.pos.dao.CompanySettingsDAO().getSettings();
            if (cs != null && cs.getGstFilingScheme() != null) scheme = cs.getGstFilingScheme();
        } catch (Exception ignored) {}

        java.util.List<String> periods = com.saitech.pos.service.GstDueDateService.allowedPeriods(scheme);
        periodSelector.getItems().setAll(periods);

        periodSelector.setConverter(new javafx.util.StringConverter<String>() {
            @Override
            public String toString(String p) {
                if (p == null) return null;
                if (p.endsWith("-Q1")) return p.substring(0, 4) + " Apr-Jun (Q1)";
                if (p.endsWith("-Q2")) return p.substring(0, 4) + " Jul-Sep (Q2)";
                if (p.endsWith("-Q3")) return p.substring(0, 4) + " Oct-Dec (Q3)";
                if (p.endsWith("-Q4")) return p.substring(0, 4) + " Jan-Mar (Q4)";
                if (p.endsWith("-FY")) return "FY " + p.substring(0, 4) + "-" + (Integer.parseInt(p.substring(0, 4)) + 1);
                // Monthly: 2026-08 → "Aug 2026"
                try {
                    YearMonth ym = YearMonth.parse(p);
                    return ym.getMonth().getDisplayName(java.time.format.TextStyle.SHORT, java.util.Locale.ENGLISH) + " " + ym.getYear();
                } catch (Exception e) { return p; }
            }
            @Override public String fromString(String s) { return s; }
        });

        periodSelector.setValue(periods.get(0));
        periodSelector.setOnAction(e -> loadData());
    }

    @FXML
    private void handleRefresh(ActionEvent event) {
        loadData();
    }

    @FXML
    private void handleExport(ActionEvent event) {
        if (currentSummary == null || currentGstSummary == null) {
            AlertUtil.showWarning("Export", "No data available to export. Please load data first.");
            return;
        }

        FileChooser chooser = new FileChooser();
        chooser.setTitle("Export CA Dashboard Report");
        chooser.setInitialFileName("CA_Dashboard_" + currentPeriod + ".zip");
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("ZIP Files", "*.zip"),
                new FileChooser.ExtensionFilter("All Files", "*.*")
        );
        
        File selectedFile = chooser.showSaveDialog(UiUtil.getActiveWindow());
        if (selectedFile == null) {
            return;
        }

        try {
            ExportStatusPopup.Handle exportHandle = ExportStatusPopup.showProgress(
                    "Exporting CA Dashboard",
                    "Preparing your CA dashboard report..."
            );

            // Run export in background thread
            AppExecutor.execute(() -> {
                try {
                    com.saitech.pos.util.CaDashboardExporter.exportToZip(
                            selectedFile,
                            currentPeriod,
                            currentSummary,
                            currentGstSummary
                    );

                    Platform.runLater(() -> {
                        exportHandle.success(
                                "Export Successful",
                                "CA Dashboard exported to: " + selectedFile.getName()
                        );
                        logger.info("CA Dashboard exported to: " + selectedFile.getAbsolutePath());
                    });
                } catch (Exception e) {
                    logger.error("Export failed: " + e.getMessage(), e);
                    Platform.runLater(() -> {
                        exportHandle.error(
                                "Export Failed",
                                "Error: " + e.getMessage()
                        );
                    });
                }
            });
        } catch (Exception e) {
            logger.error("Failed to start export: " + e.getMessage(), e);
            AlertUtil.showError("Export Error", "Could not initiate export: " + e.getMessage());
        }
    }

    private void loadData() {
        String period = periodSelector.getValue();
        if (period == null) return;

        GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(period);
        LocalDate start = range.start();
        LocalDate end = range.end();

        Task<Void> task = new Task<>() {
            @Override
            protected Void call() {
                DashboardSummary summary = dashboardService.getSummary(start, end);
                List<Map<String, Object>> gstSummary = taxReportDAO.getGSTSummaryReport(start, end);
                List<Map<String, Object>> trendData = dashboardService.getTrendData(start, end);
                GstDiagnosticService.DiagnosticResult diagnostics = diagnosticService.runHealthCheck(start, end);
                
                Platform.runLater(() -> {
                    currentSummary = summary;
                    currentGstSummary = gstSummary;
                    currentPeriod = periodSelector.getValue();
                    
                    updateKpis(summary);
                    updateCharts(summary, trendData);
                    tblGstSummary.setItems(FXCollections.observableArrayList(gstSummary));
                    updateAlerts(diagnostics);
                    updateInsights(summary, diagnostics);
                });
                return null;
            }
        };
        new Thread(task).start();
    }

    private void updateKpis(DashboardSummary summary) {
        lblTotalSales.setText(String.format("Rs. %,.2f", summary.getTotalSales()));
        lblTotalPurchase.setText(String.format("Rs. %,.2f", summary.getTotalPurchase()));
        lblOutputTax.setText(String.format("Rs. %,.2f", summary.getOutputTax()));
        
        if (summary.getOpeningItc().compareTo(BigDecimal.ZERO) > 0) {
            lblItcAvailable.setText(String.format("Rs. %,.2f (inc. %,.2f c/f)", 
                summary.getItcAvailable().add(summary.getOpeningItc()), summary.getOpeningItc()));
        } else {
            lblItcAvailable.setText(String.format("Rs. %,.2f", summary.getItcAvailable()));
        }
        
        lblItcReversed.setText(String.format("Rs. %,.2f", summary.getItcReversed()));
        lblNetPayable.setText(String.format("Rs. %,.2f", summary.getNetPayable()));
    }

    private void updateCharts(DashboardSummary summary, List<Map<String, Object>> trendData) {
        // Trend Chart
        trendChart.getData().clear();
        XYChart.Series<String, Number> salesSeries = new XYChart.Series<>();
        salesSeries.setName("Net Sales");
        XYChart.Series<String, Number> purchaseSeries = new XYChart.Series<>();
        purchaseSeries.setName("Net Purchase");

        for (Map<String, Object> point : trendData) {
            String day = ((LocalDate) point.get("date")).getDayOfMonth() + "";
            salesSeries.getData().add(new XYChart.Data<>(day, (BigDecimal) point.get("sales")));
            purchaseSeries.getData().add(new XYChart.Data<>(day, (BigDecimal) point.get("purchase")));
        }
        trendChart.getData().addAll(salesSeries, purchaseSeries);

        // Tax Pie Chart
        taxPieChart.getData().clear();
        if (summary.getOutputTax().compareTo(BigDecimal.ZERO) > 0) {
            taxPieChart.getData().add(new PieChart.Data("CGST", summary.getCgstTotal().doubleValue()));
            taxPieChart.getData().add(new PieChart.Data("SGST", summary.getSgstTotal().doubleValue()));
            taxPieChart.getData().add(new PieChart.Data("IGST", summary.getIgstTotal().doubleValue()));
        }

        // ITC Bar Chart
        itcBarChart.getData().clear();
        XYChart.Series<String, Number> series = new XYChart.Series<>();
        series.setName("GST Overview");
        series.getData().add(new XYChart.Data<>("Output Tax", summary.getOutputTax().doubleValue()));
        
        BigDecimal totalItc = summary.getItcAvailable().add(summary.getOpeningItc());
        series.getData().add(new XYChart.Data<>("ITC Avail", totalItc.doubleValue()));
        
        series.getData().add(new XYChart.Data<>("Net Payable", summary.getNetPayable().doubleValue()));
        itcBarChart.getData().add(series);

        // Install tooltips
        UiUtil.installChartTooltips(taxPieChart);
        UiUtil.installChartTooltips(itcBarChart);
        UiUtil.installChartTooltips(trendChart);
    }

    private void updateAlerts(GstDiagnosticService.DiagnosticResult diagnostics) {
        alertsContainer.getChildren().clear();
        if (diagnostics.hasErrors() || diagnostics.getWarningCount() > 0) {
            for (Map<String, Object> issue : diagnostics.getIssues()) {
                Label lbl = new Label("• [" + issue.get("severity") + "] " + issue.get("message"));
                lbl.setStyle("-fx-text-fill: " + ("ERROR".equals(issue.get("severity")) ? "red" : "orange"));
                alertsContainer.getChildren().add(lbl);
            }
        } else {
            alertsContainer.getChildren().add(new Label("No issues detected. All clear!"));
        }
    }

    private void updateInsights(DashboardSummary summary, GstDiagnosticService.DiagnosticResult diagnostics) {
        insightsContainer.getChildren().clear();
        Label title = new Label("Smart Insights");
        title.getStyleClass().add("section-title");
        insightsContainer.getChildren().add(title);

        boolean insightAdded = false;

        if (summary.getArn() != null && !summary.getArn().trim().isEmpty()) {
            Label lbl = new Label("✅ Period is FILED. Authentic ARN: " + summary.getArn());
            lbl.setStyle("-fx-text-fill: #166534; -fx-font-weight: bold; -fx-background-color: #dcfce7; -fx-padding: 5; -fx-background-radius: 3;");
            insightsContainer.getChildren().add(lbl);
            insightAdded = true;
        }

        if (summary.getItcAvailable().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal reversalRatio = summary.getItcReversed().divide(summary.getItcAvailable(), 4, RoundingMode.HALF_UP);
            if (reversalRatio.compareTo(new BigDecimal("0.20")) > 0) {
                Label lbl = new Label("💡 High ITC reversal detected (" + reversalRatio.multiply(new BigDecimal("100")).setScale(1) + "% of Available).");
                insightsContainer.getChildren().add(lbl);
                insightAdded = true;
            }
        }

        if (summary.getOutputTax().compareTo(BigDecimal.ZERO) > 0) {
            BigDecimal igstRatio = summary.getIgstTotal().divide(summary.getOutputTax(), 4, RoundingMode.HALF_UP);
            if (igstRatio.compareTo(new BigDecimal("0.50")) > 0) {
                Label lbl = new Label("💡 High inter-state business. IGST is " + igstRatio.multiply(new BigDecimal("100")).setScale(1) + "% of total tax.");
                insightsContainer.getChildren().add(lbl);
                insightAdded = true;
            }
        }

        if (!insightAdded) {
            insightsContainer.getChildren().add(new Label("Everything looks normal for this period."));
        }
    }

    private void navigateToModule(String buttonId) {
        try {
            if (tblGstSummary != null && tblGstSummary.getScene() != null) {
                javafx.scene.Node navBtn = tblGstSummary.getScene().lookup(buttonId);
                if (navBtn instanceof Button) {
                    ((Button) navBtn).fire();
                    return;
                }
            }
            AlertUtil.showError("Navigation Error", "Module is not accessible from here.");
        } catch (Exception e) {
            AlertUtil.showError("Navigation Error", "Could not navigate to the requested module.");
        }
    }

    @FXML private void openSalesRegister() { navigateToModule("#reportsNavBtn"); }
    @FXML private void openPurchaseRegister() { navigateToModule("#reportsNavBtn"); }
    @FXML private void runHealthCheck() { loadData(); }
    @FXML private void openGstr1() { navigateToModule("#gstFilingNavBtn"); }
    @FXML private void openGstr3b() { navigateToModule("#gstFilingNavBtn"); }
    @FXML private void run2bRecon() { navigateToModule("#gstFilingNavBtn"); }
    @FXML private void lockPeriod() { navigateToModule("#gstFilingNavBtn"); }
}
