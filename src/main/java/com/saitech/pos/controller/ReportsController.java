package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.*;
import java.math.RoundingMode;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.print.ReportPrintDocument;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import java.util.stream.Collectors;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.control.TableCell;
import javafx.scene.layout.HBox;
import javafx.stage.FileChooser;
import javafx.stage.Modality;
import javafx.stage.Stage;

import java.io.File;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.net.URL;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ReportsController implements Initializable {
    private static final Logger logger = LoggerFactory.getLogger(ReportsController.class);

    @FXML
    private ToggleGroup reportGroup;
    @FXML
    private ToggleButton btnDayBook;
    @FXML
    private ToggleButton btnGst;
    @FXML
    private ToggleButton btnSales;
    @FXML
    private ToggleButton btnExpiry;
    @FXML
    private ToggleButton btnHsn;
    @FXML
    private ToggleButton btnPurchase;
    @FXML
    private ToggleButton btnProfitLoss;
    @FXML
    private ToggleButton btnMovement;
    @FXML
    private ToggleButton btnDoctor;
    @FXML
    private ToggleButton btnH1;
    @FXML
    private ToggleButton btnNarcotics;
    @FXML
    private ToggleButton btnItemWise;
    @FXML
    private ToggleButton btnStockValue;
    @FXML
    private ToggleButton btnGstr2;
    @FXML
    private ToggleButton btnTaxSummary;
    @FXML
    private ToggleButton btnReturns;
    @FXML
    private ToggleButton btnCreditNotes;
    @FXML
    private ToggleButton btnReorder;

    @FXML
    private DatePicker startDatePicker;
    @FXML
    private DatePicker endDatePicker;
    @FXML
    private Button generateReportBtn;

    @FXML
    private Label reportTitleLabel;
    @FXML
    private Label reportSummaryLabel;
    @FXML
    private Label reportDescriptionLabel;
    @FXML
    private Label reportContextLabel;
    @FXML
    private Label reportHintLabel;
    @FXML
    private Label activeReportValueLabel;
    @FXML
    private Label selectedPeriodValueLabel;
    @FXML
    private Label recordsValueLabel;
    @FXML
    private Label complianceValueLabel;
    @FXML
    private Label complianceNoteLabel;
    @FXML
    private Label reportSummaryMetaLabel;
    @FXML
    private Label workspaceBadgeLabel;
    @FXML
    private Label heroWorkspaceBadgeLabel;
    @FXML
    private Label detailReportTitleLabel;
    @FXML
    private Label detailReportDescriptionLabel;
    @FXML
    private Label activeReportContextLabel;
    @FXML
    private Label recordsCardValueLabel;
    @FXML
    private DatePicker toolbarStartDatePicker;
    @FXML
    private DatePicker toolbarEndDatePicker;
    @FXML
    private Button toolbarGenerateReportBtn;
    @FXML
    private Label toolbarReportSummaryLabel;

    @FXML
    private TextField searchField;

    @FXML
    private TableView<ObservableList<String>> reportsTable;

    @FXML
    private Pagination pagination;

    private static final int ROWS_PER_PAGE = 10; // Global rule: 10 records per page
    private ObservableList<ObservableList<String>> masterData = FXCollections.observableArrayList();
    private ObservableList<ObservableList<String>> filteredData = FXCollections.observableArrayList();
    private ObservableList<ObservableList<String>> currentData = FXCollections.observableArrayList();

    // DAOs
    private final SaleDAO saleDAO = new SaleDAO();
    private final PurchaseDAO purchaseDAO = new PurchaseDAO();
    private final ItemDAO itemDAO = new ItemDAO();
    private final AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private final TaxReportDAO taxReportDAO = new TaxReportDAO();

    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private final H1RegisterDAO h1RegisterDAO = new H1RegisterDAO();

    private LocalDate activeStartDate;
    private LocalDate activeEndDate;
    private LocalDateTime startDateTime;
    private LocalDateTime endDateTime;
    private boolean activeReportFiltersPinned;
    private int totalRecordsCount = 0;
    private Map<String, BigDecimal> reportTotals = new HashMap<>();
    private final AtomicLong serverPageRequestVersion = new AtomicLong();

    private boolean reportGenerated = false;

    private record ReportMeta(String title, String description, String hint, String workspace, String complianceMode, String complianceNote) {}
    private record ReportRange(LocalDate startDate, LocalDate endDate, LocalDateTime startDateTime, LocalDateTime endDateTime) {}
    private record PrintPreviewPayload(CompanySettings settings, ObservableList<ObservableList<String>> rows) {}

    // Helper class for HSN summary
    private static class HsnSummary {
        String hsn;
        String description;
        int quantity = 0;
        BigDecimal taxableValue = BigDecimal.ZERO;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        BigDecimal total = BigDecimal.ZERO;
    }

    @Override
    public void initialize(URL url, ResourceBundle rb) {
        bindMirroredDatePickers(startDatePicker, toolbarStartDatePicker);
        bindMirroredDatePickers(endDatePicker, toolbarEndDatePicker);
        startDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> updateSelectedPeriodLabel());
        endDatePicker.valueProperty().addListener((obs, oldVal, newVal) -> updateSelectedPeriodLabel());
        applyQuarterPreset();

        // Setup Pagination
        pagination.setPageFactory(this::createPage);

        // Colorful nav — assign unique accent colors to each report button
        applyNavColor(btnDayBook,    "#2563eb"); // Blue
        applyNavColor(btnSales,      "#059669"); // Emerald
        applyNavColor(btnPurchase,   "#d97706"); // Amber
        applyNavColor(btnStockValue, "#7c3aed"); // Violet
        applyNavColor(btnMovement,   "#0891b2"); // Cyan
        applyNavColor(btnReturns,    "#dc2626"); // Red
        applyNavColor(btnCreditNotes,"#db2777"); // Pink
        applyNavColor(btnReorder,    "#ea580c"); // Orange
        applyNavColor(btnItemWise,   "#4f46e5"); // Indigo
        applyNavColor(btnProfitLoss, "#16a34a"); // Green
        applyNavColor(btnDoctor,     "#0d9488"); // Teal
        applyNavColor(btnGst,       "#6d28d9"); // Purple
        applyNavColor(btnGstr2,     "#6d28d9"); // Purple
        applyNavColor(btnTaxSummary, "#2563eb"); // Blue
        applyNavColor(btnHsn,       "#0284c7"); // Sky
        applyNavColor(btnExpiry,    "#b91c1c"); // Dark Red
        applyNavColor(btnNarcotics, "#be123c"); // Rose
        applyNavColor(btnH1,        "#4338ca"); // Indigo-dark

        // Default Load First Report
        btnDayBook.setSelected(true);
        switchReportView();
        setupSearchFilter();
    }

    private void bindMirroredDatePickers(DatePicker primary, DatePicker mirror) {
        if (primary == null || mirror == null) {
            return;
        }

        primary.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!Objects.equals(mirror.getValue(), newVal)) {
                mirror.setValue(newVal);
            }
        });

        mirror.valueProperty().addListener((obs, oldVal, newVal) -> {
            if (!Objects.equals(primary.getValue(), newVal)) {
                primary.setValue(newVal);
            }
        });
    }

    private javafx.scene.Node createPage(int pageIndex) {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) return reportsTable;

        // Check if report is high-volume (Server-Side Paginated)
        if (isPaginatedReport(selected)) {
            if (reportGenerated) {
                loadReportPageFromServer(pageIndex);
            } else {
                reportsTable.setItems(FXCollections.observableArrayList());
                reportsTable.setPlaceholder(new Label("Click 'Generate Report' to view records for the selected period."));
            }
            return reportsTable;
        }

        if (filteredData == null || filteredData.isEmpty()) {
            reportsTable.setItems(FXCollections.observableArrayList());
            return reportsTable;
        }

        int fromIndex = pageIndex * ROWS_PER_PAGE;
        int toIndex = Math.min(fromIndex + ROWS_PER_PAGE, filteredData.size());
        
        currentData = FXCollections.observableArrayList(filteredData.subList(fromIndex, toIndex));
        reportsTable.setItems(currentData);
        
        // Ensure table height is reasonable
        updateTableHeight(currentData.size());
        
        return reportsTable;
    }

    private boolean isPaginatedReport(ToggleButton selected) {
        return selected == btnDayBook || selected == btnSales || selected == btnMovement || 
               selected == btnH1 || selected == btnNarcotics || selected == btnReturns || 
               selected == btnPurchase || selected == btnGst || selected == btnHsn || selected == btnProfitLoss;
    }

    private void updateTableHeight(int rowCount) {
        double minTableHeight = 500.0;
        double height = (rowCount * 42.0) + 50.0;
        reportsTable.setPrefHeight(Math.max(height, minTableHeight));
        reportsTable.setMinHeight(minTableHeight);
        reportsTable.setMaxHeight(890.0);
    }

    private void loadReportPageFromServer(int pageIndex) {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) {
            return;
        }
        int offset = pageIndex * ROWS_PER_PAGE;
        LocalDate startDate = resolveReportStartDate();
        LocalDate endDate = resolveReportEndDate();
        LocalDateTime reportStart = resolveReportStartDateTime();
        LocalDateTime reportEnd = resolveReportEndDateTime();
        long requestVersion = serverPageRequestVersion.incrementAndGet();

        reportsTable.setOpacity(0.5);

        javafx.concurrent.Task<ObservableList<ObservableList<String>>> pageTask = new javafx.concurrent.Task<>() {
            @Override
            protected ObservableList<ObservableList<String>> call() throws Exception {
                if (selected == btnDayBook) {
                    List<SaleInvoice> invoices = saleDAO.getInvoicesPage("", reportStart, reportEnd, offset, ROWS_PER_PAGE);
                    return mapInvoicesToReportData(invoices);
                } else if (selected == btnSales) {
                    List<SaleInvoice> invoices = saleDAO.getInvoicesPage("", reportStart, reportEnd, offset, ROWS_PER_PAGE);
                    return mapSalesInvoicesToReportData(invoices);
                } else if (selected == btnPurchase) {
                    List<PurchaseInvoice> invoices = purchaseDAO.getPurchaseInvoicesPage("", reportStart, reportEnd, offset, ROWS_PER_PAGE);
                    return mapPurchaseInvoicesToReportData(invoices);
                } else if (selected == btnMovement) {
                    List<Map<String, Object>> movement = analyticsDAO.getMovementAnalysisPage(startDate, endDate, offset, ROWS_PER_PAGE);
                    return mapMovementToReportData(movement);
                } else if (selected == btnH1) {
                    List<Map<String, Object>> records = h1RegisterDAO.getH1RecordsPage(reportStart, reportEnd, offset, ROWS_PER_PAGE);
                    return mapGenericMapToReportData(records, new String[]{"invoice_date", "item_name", "batch_no", "customer_name", "customer_phone", "customer_address", "doctor_name", "quantity"});
                } else if (selected == btnNarcotics) {
                    List<Map<String, Object>> records = h1RegisterDAO.getNarcoticsRecordsPage(reportStart, reportEnd, offset, ROWS_PER_PAGE);
                    return mapGenericMapToReportData(records, new String[]{"dispensed_at", "item_name", "batch_no", "quantity", "customer_name", "customer_address", "doctor_name", "doctor_registration_no", "prescription_date", "dispensed_by", "invoice_no"});
                } else if (selected == btnReturns) {
                    List<Map<String, Object>> records = analyticsDAO.getReturnsRegisterPage(startDate, endDate, offset, ROWS_PER_PAGE);
                    return mapGenericMapToReportData(records, new String[]{"no", "date", "type", "taxable", "tax", "round_off", "net", "reason"});
                } else if (selected == btnGst) {
                    List<Map<String, Object>> records = taxReportDAO.getGSTR1ReportPage(startDate, endDate, offset, ROWS_PER_PAGE);
                    return mapGstr1ToReportData(records);
                } else if (selected == btnHsn) {
                    List<Map<String, Object>> records = taxReportDAO.getHSNSummaryPage(startDate, endDate, offset, ROWS_PER_PAGE);
                    return mapHsnToReportData(records);
                } else if (selected == btnProfitLoss) {
                    List<Map<String, Object>> records = analyticsDAO.getProfitLossPage(reportStart, reportEnd, offset, ROWS_PER_PAGE);
                    return mapPlToReportData(records);
                }
                return FXCollections.observableArrayList();
            }

            @Override
            protected void succeeded() {
                if (requestVersion != serverPageRequestVersion.get()) {
                    return;
                }
                reportsTable.setOpacity(1.0);
                ObservableList<ObservableList<String>> data = getValue();
                if (data != null) {
                    masterData = FXCollections.observableArrayList(data);
                    applySearchFilter();
                }
            }

            @Override
            protected void failed() {
                if (requestVersion != serverPageRequestVersion.get()) {
                    return;
                }
                reportsTable.setOpacity(1.0);
                logger.error("Failed to load report page", getException());
            }
        };
        AppExecutor.runTask(pageTask);
    }

    private void setupSearchFilter() {
        if (searchField == null) return;
        searchField.textProperty().addListener((observable, oldValue, newValue) -> applySearchFilter());
    }

    private void refreshPagination(ObservableList<ObservableList<String>> data) {
        filteredData = data != null ? FXCollections.observableArrayList(data) : FXCollections.observableArrayList();

        int pageCount = (int) Math.ceil((double) filteredData.size() / ROWS_PER_PAGE);
        if (pageCount == 0) pageCount = 1;

        pagination.setPageCount(pageCount);
        pagination.setCurrentPageIndex(0);

        // Re-run page factory for index 0
        createPage(0);
        updateRecordMetrics(filteredData.size());
    }

    private void setReportData(ObservableList<ObservableList<String>> data) {
        masterData = data != null ? FXCollections.observableArrayList(data) : FXCollections.observableArrayList();
        refreshPagination(masterData);
    }

    private void applySearchFilter() {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null || masterData == null) {
            return;
        }

        ObservableList<ObservableList<String>> filtered = filterRows(masterData, getActiveSearchText());
        if (isPaginatedReport(selected)) {
            filteredData = FXCollections.observableArrayList(filtered);
            currentData = FXCollections.observableArrayList(filtered);
            reportsTable.setItems(currentData);
            updateTableHeight(currentData.size());
            updatePaginatedViewMetrics(currentData.size());
            return;
        }
        refreshPagination(filtered);
    }

    private ObservableList<ObservableList<String>> filterRows(ObservableList<ObservableList<String>> source, String rawFilter) {
        ObservableList<ObservableList<String>> baseRows = source != null ? source : FXCollections.observableArrayList();
        if (rawFilter == null || rawFilter.isBlank()) {
            return FXCollections.observableArrayList(baseRows);
        }

        String filter = rawFilter.toLowerCase(Locale.ROOT);
        ObservableList<ObservableList<String>> filtered = FXCollections.observableArrayList();
        for (ObservableList<String> row : baseRows) {
            boolean match = false;
            for (String cell : row) {
                if (cell != null && cell.toLowerCase(Locale.ROOT).contains(filter)) {
                    match = true;
                    break;
                }
            }
            if (match) {
                filtered.add(row);
            }
        }
        return filtered;
    }

    private String getActiveSearchText() {
        return searchField != null && searchField.getText() != null ? searchField.getText().trim() : "";
    }

    private boolean hasActiveSearchFilter() {
        return !getActiveSearchText().isBlank();
    }

    private void updatePaginatedViewMetrics(int visibleRows) {
        if (recordsValueLabel != null) {
            recordsValueLabel.setText(String.valueOf(totalRecordsCount));
        }
        if (recordsCardValueLabel != null) {
            recordsCardValueLabel.setText(String.valueOf(totalRecordsCount));
        }
        if (reportSummaryMetaLabel != null) {
            if (totalRecordsCount == 0) {
                reportSummaryMetaLabel.setText("Generate a report to view transactional records.");
            } else if (hasActiveSearchFilter()) {
                reportSummaryMetaLabel.setText(String.format(
                        "Filtered %d rows on page %d. Full report contains %d records.",
                        visibleRows,
                        pagination != null ? pagination.getCurrentPageIndex() + 1 : 1,
                        totalRecordsCount));
            } else {
                reportSummaryMetaLabel.setText(String.format(
                        "Showing page %d with %d rows from %d total records.",
                        pagination != null ? pagination.getCurrentPageIndex() + 1 : 1,
                        visibleRows,
                        totalRecordsCount));
            }
        }
    }

    private boolean isSnapshotReport(ToggleButton selected) {
        return selected == btnExpiry || selected == btnStockValue || selected == btnReorder;
    }

    private void setDatePickersEnabled(boolean enabled) {
        if (startDatePicker != null) startDatePicker.setDisable(!enabled);
        if (endDatePicker != null) endDatePicker.setDisable(!enabled);
        if (toolbarStartDatePicker != null) toolbarStartDatePicker.setDisable(!enabled);
        if (toolbarEndDatePicker != null) toolbarEndDatePicker.setDisable(!enabled);
    }

    @FXML
    void switchReportView() {
        if (!Platform.isFxApplicationThread()) {
            Platform.runLater(this::switchReportView);
            return;
        }

        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) {
            btnDayBook.setSelected(true);
            selected = btnDayBook;
        }
        serverPageRequestVersion.incrementAndGet();

        setReportTitleText(selected.getText());
        reportsTable.getColumns().clear();
        reportsTable.getItems().clear();
        reportGenerated = false;
        setReportData(FXCollections.observableArrayList());
        updateReportWorkspace(selected);

        // Snapshot reports don't use date range
        boolean snapshot = isSnapshotReport(selected);
        setDatePickersEnabled(!snapshot);
        if (snapshot) {
            setReportSummaryText("Snapshot report — date range not applicable. Click Generate to refresh.");
        } else {
            setReportSummaryText("Ready to generate report");
        }

        if (selected == btnDayBook) {
            setupDayBookColumns();
        } else if (selected == btnGst) {
            setupGstColumns();
        } else if (selected == btnSales) {
            setupSalesColumns();
        } else if (selected == btnExpiry) {
            setupExpiryColumns();
        } else if (selected == btnHsn) {
            setupHsnColumns();
        } else if (selected == btnPurchase) {
            setupPurchaseColumns();
        } else if (selected == btnProfitLoss) {
            setupProfitLossColumns();
        } else if (selected == btnMovement) {
            setupMovementColumns();
        } else if (selected == btnDoctor) {
            setupDoctorColumns();
        } else if (selected == btnH1) {
            setupH1Columns();
        } else if (selected == btnNarcotics) {
            setupNarcoticsColumns();
        } else if (selected == btnItemWise) {
            setupItemWiseColumns();
        } else if (selected == btnStockValue) {
            setupStockValueColumns();
        } else if (selected == btnGstr2) {
            setupGstr2Columns();
        } else if (selected == btnTaxSummary) {
            setupTaxSummaryColumns();
        } else if (selected == btnReturns) {
            setupReturnsColumns();
        } else if (selected == btnCreditNotes) {
            setupCreditNoteColumns();
        } else if (selected == btnReorder) {
            setupReorderColumns();
        }
    }

    @FXML
    void generateReport() {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) return;

        boolean snapshot = isSnapshotReport(selected);

        // Get date range (skip validation for snapshot reports)
        LocalDate startDate = startDatePicker.getValue();
        LocalDate endDate = endDatePicker.getValue();

        if (!snapshot) {
            if (startDate == null || endDate == null) {
                showAlert("Date Range Required", "Please select both start and end dates.");
                return;
            }

            if (startDate.isAfter(endDate)) {
                showAlert("Invalid Date Range", "Start date cannot be after end date.");
                return;
            }
        }

        pinActiveReportFilters(startDate, endDate);
        final LocalDate reportStartDate = startDate;
        final LocalDate reportEndDate = endDate;
        final LocalDateTime reportStartDateTime = startDateTime;
        final LocalDateTime reportEndDateTime = endDateTime;

        // Re-create columns fresh before populating data to prevent column mismatch/hiding
        reportGenerated = true;
        switchReportView();
        reportGenerated = true; // Set again after switchReportView resets it

        // selected already obtained above

        // UI Feedback
        setReportSummaryText("Generating report, please wait...");
        setUIBusy(true);

        javafx.concurrent.Task<Void> reportTask = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                if (isPaginatedReport(selected)) {
                    initializePaginatedReport(selected, reportStartDate, reportEndDate, reportStartDateTime, reportEndDateTime);
                } else {
                    if (selected == btnExpiry) generateExpiryReport();
                    else if (selected == btnDoctor) generateDoctorReport(reportStartDate, reportEndDate);
                    else if (selected == btnItemWise) generateItemWiseReport(reportStartDateTime, reportEndDateTime);
                    else if (selected == btnStockValue) generateStockValueReport();
                    else if (selected == btnGstr2) generateGstr2Report(reportStartDateTime, reportEndDateTime);
                    else if (selected == btnTaxSummary) generateTaxSummaryReport(reportStartDate, reportEndDate);
                    else if (selected == btnCreditNotes) generateCreditNoteReport();
                    else if (selected == btnReorder) generateReorderReport();
                }
                return null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                if (isPaginatedReport(selected)) {
                    refreshPaginationForServerSide();
                } else {
                    forceTableRefresh();
                }
            }

            private void initializePaginatedReport(ToggleButton sel, LocalDate startDate, LocalDate endDate,
                                                   LocalDateTime startDateTime, LocalDateTime endDateTime) {
                java.util.concurrent.Executor backgroundExecutor = AppExecutor::execute;
                if (sel == btnDayBook || sel == btnSales) {
                    java.util.concurrent.CompletableFuture<Integer> countFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> saleDAO.getInvoiceCount("", startDateTime, endDateTime),
                            backgroundExecutor);
                    java.util.concurrent.CompletableFuture<Map<String, BigDecimal>> totalsFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> saleDAO.getInvoiceTotals("", startDateTime, endDateTime),
                            backgroundExecutor);
                    totalRecordsCount = countFuture.join();
                    reportTotals = totalsFuture.join();
                    
                    Platform.runLater(() -> {
                        setReportSummaryText(String.format("Cash: Rs. %,.2f | Card: Rs. %,.2f | UPI: Rs. %,.2f | Credit: Rs. %,.2f | Total: Rs. %,.2f | Invoices: %d",
                            reportTotals.get("total_cash"), reportTotals.get("total_card"), 
                            reportTotals.get("total_upi"), reportTotals.get("total_credit"), 
                            reportTotals.get("total_net"), totalRecordsCount));
                    });
                } else if (sel == btnMovement) {
                    totalRecordsCount = analyticsDAO.getMovementAnalysisCount();
                    Platform.runLater(() -> setReportSummaryText("Total Items: " + totalRecordsCount));
                } else if (sel == btnH1) {
                    totalRecordsCount = h1RegisterDAO.getH1RecordsCount(startDateTime, endDateTime);
                    Platform.runLater(() -> setReportSummaryText("Schedule H1 Register: " + totalRecordsCount + " records found."));
                } else if (sel == btnNarcotics) {
                    totalRecordsCount = h1RegisterDAO.getNarcoticsRecordsCount(startDateTime, endDateTime);
                    Platform.runLater(() -> setReportSummaryText("Narcotics Register: " + totalRecordsCount + " records found."));
                } else if (sel == btnReturns) {
                    totalRecordsCount = analyticsDAO.getReturnsRegisterCount(startDate, endDate);
                    Platform.runLater(() -> setReportSummaryText("Returns Register: " + totalRecordsCount + " records found."));
                } else if (sel == btnPurchase) {
                    java.util.concurrent.CompletableFuture<Integer> countFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> purchaseDAO.getInvoiceCount("", startDateTime, endDateTime),
                            backgroundExecutor);
                    java.util.concurrent.CompletableFuture<Map<String, BigDecimal>> totalsFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> purchaseDAO.getPurchaseInvoiceTotals("", startDateTime, endDateTime),
                            backgroundExecutor);
                    totalRecordsCount = countFuture.join();
                    reportTotals = totalsFuture.join();
                    Platform.runLater(() -> setReportSummaryText(String.format(
                            "Procurement Register | Invoices: %d | Gross: Rs. %,.2f | Taxable: Rs. %,.2f | Net Total: Rs. %,.2f",
                            totalRecordsCount,
                            reportTotals.getOrDefault("total_gross", BigDecimal.ZERO),
                            reportTotals.getOrDefault("total_taxable", BigDecimal.ZERO),
                            reportTotals.getOrDefault("total_net", BigDecimal.ZERO))));
                } else if (sel == btnGst) {
                    totalRecordsCount = taxReportDAO.getGSTR1ReportCount(startDate, endDate);
                    Platform.runLater(() -> setReportSummaryText(String.format("GSTR-1 Report | Records: %d for period %s to %s", 
                        totalRecordsCount, startDate, endDate)));
                } else if (sel == btnHsn) {
                    totalRecordsCount = taxReportDAO.getHSNSummaryCount(startDate, endDate);
                    Platform.runLater(() -> setReportSummaryText(String.format("HSN Summary | Unique Codes: %d", totalRecordsCount)));
                } else if (sel == btnProfitLoss) {
                    java.util.concurrent.CompletableFuture<Integer> countFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> analyticsDAO.getProfitLossCount(startDateTime, endDateTime),
                            backgroundExecutor);
                    java.util.concurrent.CompletableFuture<Map<String, BigDecimal>> summaryFuture = java.util.concurrent.CompletableFuture.supplyAsync(
                            () -> analyticsDAO.getProfitLossSummary(startDateTime, endDateTime),
                            backgroundExecutor);
                    totalRecordsCount = countFuture.join();
                    Map<String, BigDecimal> summary = summaryFuture.join();
                    Platform.runLater(() -> setReportSummaryText(String.format("Sales: Rs. %,.2f | Procurement: Rs. %,.2f | Gross Profit: Rs. %,.2f | Discount: Rs. %,.2f",
                        summary.getOrDefault("totalSales", BigDecimal.ZERO), 
                        summary.getOrDefault("totalPurchases", BigDecimal.ZERO), 
                        summary.getOrDefault("grossProfit", BigDecimal.ZERO), 
                        summary.getOrDefault("totalDiscount", BigDecimal.ZERO))));
                }
            }

            private void refreshPaginationForServerSide() {
                currentData = FXCollections.observableArrayList();
                filteredData = FXCollections.observableArrayList();
                masterData = FXCollections.observableArrayList();
                if (reportsTable != null) {
                    reportsTable.setItems(currentData);
                }
                if (searchField != null) searchField.clear();

                int pageCount = (int) Math.ceil((double) totalRecordsCount / ROWS_PER_PAGE);
                if (pageCount == 0) pageCount = 1;

                pagination.setPageCount(pageCount);
                pagination.setCurrentPageIndex(0);
                loadReportPageFromServer(0);
                updateRecordMetrics(totalRecordsCount);
            }

            @Override
            protected void failed() {
                setUIBusy(false);
                logger.error("Report generation failed", getException());
                showAlert("Error", "Failed to generate report: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(reportTask);
    }

    private ObservableList<ObservableList<String>> mapInvoicesToReportData(List<SaleInvoice> invoices) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (SaleInvoice inv : invoices) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "-");
            row.add(inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in");
            row.add(inv.getPaymentSummary());
            row.add(String.format("Rs. %,.2f", inv.getTaxAmount() != null ? inv.getTaxAmount() : BigDecimal.ZERO));
            row.add(String.format("Rs. %,.2f", inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO));
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapSalesInvoicesToReportData(List<SaleInvoice> invoices) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (SaleInvoice inv : invoices) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in");
            row.add(inv.getCustomerPhone() != null ? inv.getCustomerPhone() : "-");
            row.add(inv.getDoctorName() != null ? inv.getDoctorName() : "-");
            int itemCount = inv.getItemCount() > 0
                    ? inv.getItemCount()
                    : (inv.getItems() != null ? inv.getItems().size() : 0);
            row.add(String.valueOf(itemCount));
            
            BigDecimal totAmt = inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO;
            BigDecimal taxbAmt = inv.getTaxableAmount() != null ? inv.getTaxableAmount() : BigDecimal.ZERO;
            BigDecimal taxAmt = inv.getTaxAmount() != null ? inv.getTaxAmount() : BigDecimal.ZERO;
            BigDecimal discAmt = inv.getDiscountAmount() != null ? inv.getDiscountAmount() : BigDecimal.ZERO;
            BigDecimal netAmt = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;

            row.add(String.format("Rs. %,.2f", totAmt));
            row.add(String.format("Rs. %,.2f", taxbAmt));
            row.add(String.format("Rs. %,.2f", taxAmt));
            row.add(String.format("Rs. %,.2f", discAmt));
            row.add(String.format("Rs. %,.2f", netAmt));
            row.add(inv.getPaymentSummary());
            row.add(inv.getCreatedByUsername() != null && !inv.getCreatedByUsername().isBlank()
                    ? inv.getCreatedByUsername()
                    : (inv.getCreatedBy() > 0 ? "User #" + inv.getCreatedBy() : "System"));
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapMovementToReportData(List<Map<String, Object>> items) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> item : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) item.get("name"));
            row.add(String.valueOf(item.get("stock")));
            row.add(String.valueOf(item.get("qty_sold")));
            row.add(item.get("ads") != null ? item.get("ads").toString() : "0.00");
            BigDecimal doc = (BigDecimal) item.get("doc");
            row.add(doc != null && doc.intValue() >= 999 ? "∞" : (doc != null ? doc.toPlainString() + " days" : "-"));
            row.add((String) item.get("classification"));
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapGenericMapToReportData(List<Map<String, Object>> records, String[] keys) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            for (String key : keys) {
                Object val = rec.get(key);
                if (val instanceof LocalDateTime) {
                    row.add(((LocalDateTime) val).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
                } else if (val instanceof BigDecimal) {
                    row.add(String.format("Rs. %,.2f", (BigDecimal) val));
                } else {
                    row.add(val != null ? val.toString() : "-");
                }
            }
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapGstr1ToReportData(List<Map<String, Object>> records) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(getStringValue(rec, "invoice_no", "-"));
            row.add(formatDateValue(rec.get("invoice_date"), "dd-MM-yyyy"));
            row.add(getStringValue(rec, "gstin", getStringValue(rec, "type", "-")));
            row.add(formatAmount(rec.get("taxable_value")));
            row.add(formatAmount(rec.get("rate")));
            row.add(formatAmount(firstValue(rec, "cgst", "total_cgst")));
            row.add(formatAmount(firstValue(rec, "sgst", "total_sgst")));
            row.add(formatAmount(rec.get("igst")));
            row.add(formatAmount(firstValue(rec, "invoice_value", "total_invoice_value")));
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapHsnToReportData(List<Map<String, Object>> records) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(getStringValue(rec, "hsn", "-"));
            row.add(getStringValue(rec, "description", "-"));
            row.add(formatQuantity(rec.get("quantity")));
            row.add(formatAmount(rec.get("taxable_value")));
            row.add(formatAmount(rec.get("cgst")));
            row.add(formatAmount(rec.get("sgst")));
            row.add(formatAmount(rec.get("igst")));
            row.add(formatAmount(rec.get("total")));
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapPlToReportData(List<Map<String, Object>> records) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(getStringValue(rec, "ref", "-"));
            row.add(getStringValue(rec, "type", "-"));
            row.add(formatDateValue(rec.get("date"), "dd-MM-yyyy HH:mm"));
            row.add(getStringValue(rec, "party", "-"));
            row.add(formatAmount(rec.get("revenue")));
            row.add(formatAmount(rec.get("cost")));
            row.add(formatAmount(rec.get("profit")));
            data.add(row);
        }
        return data;
    }

    private ObservableList<ObservableList<String>> mapPurchaseInvoicesToReportData(List<PurchaseInvoice> invoices) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        for (PurchaseInvoice inv : invoices) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo() != null ? inv.getInvoiceNo() : "-");
            row.add(inv.getVendorName() != null ? inv.getVendorName() : "Unknown");
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(String.valueOf(inv.getItemCount()));
            BigDecimal grossAmount = inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO;
            BigDecimal discountAmount = inv.getDiscountAmount() != null ? inv.getDiscountAmount() : BigDecimal.ZERO;
            BigDecimal taxableAmount = grossAmount.subtract(discountAmount);
            row.add(formatAmount(grossAmount));
            row.add(formatAmount(taxableAmount));
            row.add(formatAmount(inv.getTaxAmount()));
            row.add(formatAmount(discountAmount));
            row.add(formatAmount(inv.getNetAmount()));
            row.add(inv.getPaymentStatus() != null && !inv.getPaymentStatus().isBlank() ? inv.getPaymentStatus() : "-");
            data.add(row);
        }
        return data;
    }

    private void setUIBusy(boolean busy) {
        startDatePicker.setDisable(busy);
        endDatePicker.setDisable(busy);
        if (toolbarStartDatePicker != null) toolbarStartDatePicker.setDisable(busy);
        if (toolbarEndDatePicker != null) toolbarEndDatePicker.setDisable(busy);
        if (generateReportBtn != null) {
            generateReportBtn.setDisable(busy);
            generateReportBtn.setText(busy ? "Generating..." : "Generate Report");
        }
        if (toolbarGenerateReportBtn != null) {
            toolbarGenerateReportBtn.setDisable(busy);
            toolbarGenerateReportBtn.setText(busy ? "Generating..." : "GENERATE REPORT");
        }
        btnDayBook.getToggleGroup().getToggles().forEach(t -> ((ToggleButton)t).setDisable(busy));
    }

    private void forceTableRefresh() {
        if (searchField != null) searchField.clear();
        refreshPagination(masterData);

        // Force refresh to fix hidden columns bug
        javafx.application.Platform.runLater(() -> {
            reportsTable.requestLayout();
            if (!reportsTable.getColumns().isEmpty()) {
                reportsTable.getColumns().get(0).setVisible(false);
                reportsTable.getColumns().get(0).setVisible(true);
            }
        });
    }

    // Dead code removed: generateDayBookReport - now uses server-side pagination via initializePaginatedReport

    // Dead code removed: generateGstReport - now uses server-side pagination

    // Dead code removed: generateMovementReport - now uses server-side pagination

    private void generateDoctorReport(LocalDate startDate, LocalDate endDate) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> doctors = analyticsDAO.getDoctorPerformance(startDate, endDate);

        BigDecimal totalRevenue = BigDecimal.ZERO;
        for (Map<String, Object> doc : doctors) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(doc.get("doctor") != null ? doc.get("doctor").toString() : "Unknown");
            row.add(String.valueOf(doc.get("visits")));
            BigDecimal revenue = doc.get("revenue") != null ? (BigDecimal) doc.get("revenue") : BigDecimal.ZERO;
            BigDecimal apv = doc.get("apv") != null ? (BigDecimal) doc.get("apv") : BigDecimal.ZERO;
            row.add(String.format("Rs. %,.2f", revenue));
            row.add(String.format("Rs. %,.2f", apv));
            data.add(row);
            totalRevenue = totalRevenue.add(revenue);
        }

        final int docCount = doctors.size();
        final BigDecimal fTotalRevenue = totalRevenue;
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Doctors: %d | Total Revenue: Rs. %,.2f", docCount, fTotalRevenue));
        });
    }

    // Dead code removed: generateH1Report - now uses server-side pagination

    private void generateReorderReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> items = analyticsDAO.getReorderList();

        for (Map<String, Object> item : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) item.get("name"));
            row.add(item.get("manufacturer") != null ? (String) item.get("manufacturer") : "-");
            row.add(String.valueOf(item.get("stock")));
            row.add(String.valueOf(item.get("reorder_level")));
            data.add(row);
        }

        final int itemCount = items.size();
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText("Reorder List: " + itemCount + " items below reorder level.");
        });
    }

    // Dead code removed: generateHsnReport - now uses server-side pagination

    // Dead code removed: generateReturnsReport - now uses server-side pagination

    private void generateCreditNoteReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> records = analyticsDAO.getOutstandingCreditNotes();

        BigDecimal totalCredit = BigDecimal.ZERO;
        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(rec.get("return_no").toString());
            row.add(((LocalDateTime) rec.get("date")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add(rec.get("customer").toString());
            row.add(rec.get("phone") != null ? rec.get("phone").toString() : "-");
            BigDecimal amount = (BigDecimal) rec.get("amount");
            row.add(String.format("Rs. %,.2f", amount));
            row.add(rec.get("status").toString());
            data.add(row);
            totalCredit = totalCredit.add(amount);
        }

        final int recordCount = records.size();
        final BigDecimal fTotal = totalCredit;
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Available Credit Notes: %d | Total Outstanding: Rs. %,.2f", recordCount, fTotal));
        });
    }

    private void setupCreditNoteColumns() {
        addColumn("Return No", 0, 130);
        addColumn("Date", 1, 100);
        addColumn("Customer Name", 2, 200);
        addColumn("Phone", 3, 120);
        addColumn("Redeemable", 4, 120);
        addColumn("Status", 5, 100);
    }

    // Dead code removed: generateNarcoticsReport - now uses server-side pagination

    // Dead code removed: generateSalesReport - now uses server-side pagination

    private void generateExpiryReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(90); // Next 90 days

        BigDecimal totalValue = BigDecimal.ZERO;
        int expiringCount = 0;
        int expiredCount = 0;

        for (ItemBatch batch : batches) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(batch.getItemName());
            row.add(batch.getBatchNo());
            row.add(String.valueOf(batch.getQuantity()));
            row.add(batch.getExpiryDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add(String.format("Rs. %,.2f", batch.getMrp()));

            BigDecimal value = batch.getMrp().multiply(new BigDecimal(batch.getQuantity()));
            row.add(String.format("Rs. %,.2f", value));

            String status;
            if (batch.getExpiryDate().isBefore(LocalDate.now())) {
                status = "EXPIRED";
                expiredCount++;
            } else if (batch.getExpiryDate().isBefore(LocalDate.now().plusDays(30))) {
                status = "Critical";
                expiringCount++;
            } else {
                status = "Warning";
                expiringCount++;
            }
            row.add(status);

            data.add(row);
            totalValue = totalValue.add(value);
        }

        final int expdCount = expiredCount;
        final int expgCount = expiringCount;
        final BigDecimal tValue = totalValue;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Snapshot (next 90 days) | Expired: %d | Expiring Soon: %d | Value at Risk: Rs. %,.2f",
                    expdCount, expgCount, tValue));
        });
    }

    // Dead code removed: generatePurchaseReport - now uses server-side pagination

    // Dead code removed: generateProfitLossReport - now uses server-side pagination

    private void generateTaxSummaryReport(LocalDate startDate, LocalDate endDate) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> records = analyticsDAO.getTaxWiseSalesSummary(startDate, endDate);
        
        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal totalNet = BigDecimal.ZERO;

        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            BigDecimal taxable = rec.get("taxable_value") != null ? (BigDecimal) rec.get("taxable_value") : BigDecimal.ZERO;
            BigDecimal taxAmt = rec.get("tax_amount") != null ? (BigDecimal) rec.get("tax_amount") : BigDecimal.ZERO;
            BigDecimal totalAmt = rec.get("total") != null ? (BigDecimal) rec.get("total") : BigDecimal.ZERO;

            row.add(rec.get("tax_percent").toString() + "%");
            row.add(String.format("%.2f", taxable));
            row.add(String.format("%.2f", taxAmt));
            row.add(String.format("%.2f", totalAmt));
            data.add(row);

            totalTaxable = totalTaxable.add(taxable);
            totalTax = totalTax.add(taxAmt);
            totalNet = totalNet.add(totalAmt);
        }

        final BigDecimal fTotalTaxable = totalTaxable;
        final BigDecimal fTotalTax = totalTax;
        final BigDecimal fTotalNet = totalNet;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Tax Summary | Taxable: Rs. %.2f | Tax: Rs. %.2f | Total: Rs. %.2f",
                    fTotalTaxable, fTotalTax, fTotalNet));
        });
    }

    // Column Setup Methods
    private void setupDayBookColumns() {
        addColumn("Invoice No", 0, 120);
        addColumn("Date/Time", 1, 140);
        addColumn("Customer", 2, 150);
        addColumn("Payment Mode", 3, 100);
        addColumn("Tax (Rs. )", 4, 90);
        addColumn("Total (Rs. )", 5, 100);
    }

    private void setupGstColumns() {
        addColumn("Invoice No", 0, 120);
        addColumn("Date", 1, 100);
        addColumn("GSTIN/Type", 2, 120);
        addColumn("Taxable Val", 3, 100);
        addColumn("Rate (%)", 4, 80);
        addColumn("CGST (Rs. )", 5, 100);
        addColumn("SGST (Rs. )", 6, 100);
        addColumn("IGST (Rs. )", 7, 100);
        addColumn("Invoice Value", 8, 110);
    }

    private void setupSalesColumns() {
        addColumn("Invoice No", 0, 110);
        addColumn("Date", 1, 90);
        addColumn("Customer", 2, 130);
        addColumn("Phone", 3, 100);
        addColumn("Doctor", 4, 110);
        addColumn("Items", 5, 50);
        addColumn("Gross Amt", 6, 90);
        addColumn("Taxable", 7, 90);
        addColumn("Tax", 8, 80);
        addColumn("Disc", 9, 80);
        addColumn("Net Amt", 10, 100);
        addColumn("PayMode", 11, 80);
        addColumn("User", 12, 80);
    }

    private void setupExpiryColumns() {
        addColumn("Medicine Name", 0, 200);
        addColumn("Batch No", 1, 100);
        addColumn("Qty", 2, 60);
        addColumn("Expiry Date", 3, 100);
        addColumn("MRP", 4, 80);
        addColumn("Value", 5, 100);
        addColumn("Status", 6, 80);
    }

    private void setupHsnColumns() {
        addColumn("HSN Code", 0, 100);
        addColumn("Description", 1, 320);
        addColumn("Qty Sold", 2, 70);
        addColumn("Taxable Val", 3, 100);
        addColumn("CGST", 4, 90);
        addColumn("SGST", 5, 90);
        addColumn("IGST", 6, 90);
        addColumn("Total", 7, 100);
    }

    private void setupPurchaseColumns() {
        addColumn("Invoice No", 0, 110);
        addColumn("Vendor", 1, 130);
        addColumn("Date", 2, 90);
        addColumn("Items", 3, 50);
        addColumn("Gross Amt", 4, 90);
        addColumn("Taxable", 5, 90);
        addColumn("Tax", 6, 80);
        addColumn("Discount", 7, 80);
        addColumn("Net Amt", 8, 100);
        addColumn("Status", 9, 80);
    }

    private void setupProfitLossColumns() {
        addColumn("Reference", 0, 120);
        addColumn("Type", 1, 80);
        addColumn("Date", 2, 100);
        addColumn("Party", 3, 150);
        addColumn("Sales", 4, 100);
        addColumn("Cost", 5, 100);
        addColumn("Profit/Loss", 6, 100);
    }

    private void setupMovementColumns() {
        addColumn("Medicine Name", 0, 200);
        addColumn("Current Stock", 1, 100);
        addColumn("Qty Sold", 2, 80);
        addColumn("Avg Daily Sales", 3, 110);
        addColumn("Days of Cover", 4, 100);
        addColumn("Status", 5, 100);
    }

    private void setupDoctorColumns() {
        addColumn("Doctor Name", 0, 200);
        addColumn("Prescriptions", 1, 100);
        addColumn("Revenue (Rs.)", 2, 120);
        addColumn("Avg Value (Rs.)", 3, 120);
    }

    private void setupH1Columns() {
        addColumn("Date", 0, 90);
        addColumn("Item Name", 1, 180);
        addColumn("Batch", 2, 90);
        addColumn("Patient", 3, 130);
        addColumn("Contact", 4, 100);
        addColumn("Address", 5, 150);
        addColumn("Doctor", 6, 130);
        addColumn("Qty", 7, 50);
    }

    private void setupNarcoticsColumns() {
        addColumn("Date", 0, 90);
        addColumn("Inv No", 1, 110);
        addColumn("Item Name", 2, 180);
        addColumn("Batch", 3, 90);
        addColumn("Qty", 4, 50);
        addColumn("Patient", 5, 130);
        addColumn("Address", 6, 150);
        addColumn("Doctor", 7, 130);
        addColumn("Reg No", 8, 100);
    }

    private void setupTaxSummaryColumns() {
        addColumn("GST Slab", 0, 100);
        addColumn("Taxable Val", 1, 150);
        addColumn("Tax Amount", 2, 150);
        addColumn("Total Value", 3, 150);
    }

    private void setupReturnsColumns() {
        addColumn("Return No", 0, 130);
        addColumn("Date", 1, 100);
        addColumn("Type", 2, 80);
        addColumn("Taxable", 3, 100);
        addColumn("Tax", 4, 80);
        addColumn("Round Off", 5, 80);
        addColumn("Net Amount", 6, 120);
        addColumn("Reason", 7, 200);
    }

    private void setupReorderColumns() {
        addColumn("Item Name", 0, 250);
        addColumn("Manufacturer", 1, 150);
        addColumn("Stock", 2, 100);
        addColumn("Min Level", 3, 100);
    }

    private void addColumn(String title, int index, int width) {
        TableColumn<ObservableList<String>, String> col = new TableColumn<>(title);
        col.setPrefWidth(width);
        col.setMinWidth(width);
        col.setResizable(true);
        col.setCellValueFactory(param -> {
            ObservableList<String> rowData = param.getValue();
            if (rowData != null && rowData.size() > index) {
                return new SimpleStringProperty(rowData.get(index));
            }
            return new SimpleStringProperty("");
        });
        if (isBadgeColumn(title)) {
            col.setCellFactory(column -> new TableCell<>() {
                @Override
                protected void updateItem(String item, boolean empty) {
                    super.updateItem(item, empty);
                    if (empty || item == null || item.isBlank()) {
                        setText(null);
                        setGraphic(null);
                        setStyle("");
                        return;
                    }
                    setText(item);
                    setGraphic(null);
                    setStyle(resolveBadgeStyle(item));
                }
            });
        }
        reportsTable.getColumns().add(col);
    }

    private boolean isBadgeColumn(String title) {
        return "Status".equalsIgnoreCase(title)
                || "Type".equalsIgnoreCase(title)
                || "Payment Mode".equalsIgnoreCase(title)
                || "PayMode".equalsIgnoreCase(title)
                || "Risk".equalsIgnoreCase(title)
                || "Classification".equalsIgnoreCase(title);
    }

    private String resolveBadgeStyle(String value) {
        String normalized = value.trim().toUpperCase(Locale.ROOT);
        String bg = "#eff6ff";
        String fg = "#1d4ed8";

        if (normalized.contains("EXPIRED") || normalized.contains("NON-MOVING") || normalized.contains("LOSS") || normalized.contains("OUT OF STOCK")) {
            bg = "#fef2f2";
            fg = "#b91c1c";
        } else if (normalized.contains("WARNING") || normalized.contains("CREDIT") || normalized.contains("PURCHASE") || normalized.contains("HIGH")) {
            bg = "#fff7ed";
            fg = "#c2410c";
        } else if (normalized.contains("CRITICAL") || normalized.contains("NARCOTIC")) {
            bg = "#fff1f2";
            fg = "#be123c";
        } else if (normalized.contains("FAST") || normalized.contains("CASH") || normalized.contains("SALE") || normalized.contains("LOW")) {
            bg = "#ecfdf5";
            fg = "#047857";
        } else if (normalized.contains("UPI") || normalized.contains("CARD") || normalized.contains("MEDIUM")) {
            bg = "#eff6ff";
            fg = "#1d4ed8";
        }

        return String.format("-fx-background-color: %s; -fx-text-fill: %s; -fx-background-radius: 999; -fx-padding: 6 12; -fx-font-weight: 700; -fx-alignment: CENTER;", bg, fg);
    }

    @FXML
    private void applyTodayPreset() {
        startDatePicker.setValue(LocalDate.now());
        endDatePicker.setValue(LocalDate.now());
        updateSelectedPeriodLabel();
    }

    @FXML
    private void applyThisMonthPreset() {
        startDatePicker.setValue(LocalDate.now().withDayOfMonth(1));
        endDatePicker.setValue(LocalDate.now());
        updateSelectedPeriodLabel();
    }

    @FXML
    private void applyQuarterPreset() {
        LocalDate today = LocalDate.now();
        int quarterStartMonth = ((today.getMonthValue() - 1) / 3) * 3 + 1;
        startDatePicker.setValue(LocalDate.of(today.getYear(), quarterStartMonth, 1));
        endDatePicker.setValue(today);
        updateSelectedPeriodLabel();
    }

    private void updateSelectedPeriodLabel() {
        if (selectedPeriodValueLabel == null || startDatePicker.getValue() == null || endDatePicker.getValue() == null) {
            return;
        }
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd MMM yyyy");
        selectedPeriodValueLabel.setText(startDatePicker.getValue().format(formatter) + " - " + endDatePicker.getValue().format(formatter));
    }

    private void setReportTitleText(String title) {
        if (reportTitleLabel != null) reportTitleLabel.setText(title);
        if (detailReportTitleLabel != null) detailReportTitleLabel.setText(title);
        if (activeReportValueLabel != null) activeReportValueLabel.setText(title);
    }

    private void setReportDescriptionText(String description) {
        if (reportDescriptionLabel != null) reportDescriptionLabel.setText(description);
        if (detailReportDescriptionLabel != null) detailReportDescriptionLabel.setText(description);
    }

    private void setReportContextText(String workspace, boolean compliance) {
        if (reportContextLabel != null) {
            reportContextLabel.setText(workspace);
            setBadgeVariant(reportContextLabel, compliance);
        }
        if (activeReportContextLabel != null) {
            activeReportContextLabel.setText(workspace);
        }
        if (workspaceBadgeLabel != null) {
            workspaceBadgeLabel.setText(workspace);
            setBadgeVariant(workspaceBadgeLabel, compliance);
        }
        if (heroWorkspaceBadgeLabel != null) {
            heroWorkspaceBadgeLabel.setText(workspace);
            setBadgeVariant(heroWorkspaceBadgeLabel, compliance);
        }
    }

    private void setReportSummaryText(String summary) {
        if (reportSummaryLabel != null) reportSummaryLabel.setText(summary);
        if (toolbarReportSummaryLabel != null) toolbarReportSummaryLabel.setText(summary);
    }

    private void updateRecordMetrics(int count) {
        if (recordsValueLabel != null) {
            recordsValueLabel.setText(String.valueOf(count));
        }
        if (recordsCardValueLabel != null) {
            recordsCardValueLabel.setText(String.valueOf(count));
        }
        if (reportSummaryMetaLabel != null) {
            reportSummaryMetaLabel.setText(count == 0
                    ? "Generate a report to view transactional records."
                    : "Showing " + count + " records for the selected period.");
        }
    }

    private void updateReportWorkspace(ToggleButton selected) {
        ReportMeta meta = getMeta(selected);
        setReportTitleText(meta.title());
        setReportDescriptionText(meta.description());
        if (reportHintLabel != null) reportHintLabel.setText(meta.hint());
        setReportContextText(meta.workspace(), meta.workspace().contains("Compliance"));
        if (complianceValueLabel != null) complianceValueLabel.setText(meta.complianceMode());
        if (complianceNoteLabel != null) complianceNoteLabel.setText(meta.complianceNote());
        if (searchField != null) {
            String prompt = isPaginatedReport(selected)
                    ? "Filter current page of " + meta.title().toLowerCase(Locale.ROOT)
                    : "Search within " + meta.title().toLowerCase(Locale.ROOT) + " results";
            searchField.setPromptText(prompt);
        }
        updateSelectedPeriodLabel();
    }

    private void setBadgeVariant(Label label, boolean compliance) {
        label.getStyleClass().removeAll("report-badge-neutral", "report-badge-compliance");
        label.getStyleClass().add(compliance ? "report-badge-compliance" : "report-badge-neutral");
    }

    private ReportMeta getMeta(ToggleButton selected) {
        if (selected == btnGst) {
            return new ReportMeta("GSTR-1", "Tax invoice wise outward supply summary for filing, review, and GST return reconciliation.", "Best used before GSTR-1 submission and monthly accountant review.", "Compliance workspace", "Statutory filing", "Designed for tax review, filing support, and discrepancy checks.");
        } else if (selected == btnGstr2) {
            return new ReportMeta("GSTR-2", "Input tax and purchase-side register to cross-check inward supply records and vendor compliance.", "Use this when validating purchase credits against vendor invoices.", "Compliance workspace", "Input tax review", "Optimized for purchase reconciliation and vendor-side tax verification.");
        } else if (selected == btnTaxSummary) {
            return new ReportMeta("Tax Summary", "Consolidated GST slab level tax view for finance review and quick accounting validation.", "Useful for tax slab balancing before export to accounting teams.", "Compliance workspace", "Tax control", "Focused on slab-wise auditability and monthly tax sanity checks.");
        } else if (selected == btnHsn) {
            return new ReportMeta("HSN Summary", "HSN-wise taxable value and tax breakup for statutory disclosures and auditor review.", "Review this before statutory filing and annual compliance audits.", "Compliance workspace", "HSN disclosure", "Built for code-wise tax classification and statutory reporting.");
        } else if (selected == btnExpiry) {
            return new ReportMeta("Expiry Monitoring", "Batch-level expiry risk report to prevent dead stock, regulatory exposure, and patient safety issues.", "Prioritize expired and near-expiry batches during daily stock rounds.", "Compliance workspace", "Safety control", "Supports operational compliance and controlled stock handling.");
        } else if (selected == btnNarcotics) {
            return new ReportMeta("Narcotics Register", "Controlled-drug dispensing register with patient, batch, prescriber, and invoice references.", "Keep this ready for inspector visits and controlled substance audits.", "Compliance workspace", "Controlled substances", "High-scrutiny statutory register for Schedule X style tracking.");
        } else if (selected == btnH1) {
            return new ReportMeta("Schedule H1 Register", "Prescription-linked Schedule H1 sales history with patient and doctor references.", "Review before inspections and for mandatory medicine sale recordkeeping.", "Compliance workspace", "Prescription audit", "Supports Schedule H1 documentation and traceability.");
        } else if (selected == btnSales) {
            return new ReportMeta("Sales Register", "Invoice-level sales ledger for customer service, cashier review, and revenue analysis.", "Use this for daily sales review, dispute handling, and payment checks.", "Operations workspace", "Business analytics", "Operational sales visibility for branch and counter teams.");
        } else if (selected == btnPurchase) {
            return new ReportMeta("Procurement Register", "Vendor invoice summary for stock intake review, payable checks, and procurement analysis.", "Useful for GRN verification, vendor follow-up, and procurement audits.", "Operations workspace", "Business analytics", "Focused on procurement control and vendor reconciliation.");
        } else if (selected == btnStockValue) {
            return new ReportMeta("Stock Valuation", "Cost and MRP-based inventory valuation for working-capital and stock health review.", "Helps owners and managers understand locked inventory value.", "Operations workspace", "Inventory analytics", "Supports inventory planning and valuation control.");
        } else if (selected == btnMovement) {
            return new ReportMeta("Movement Analysis", "Fast, slow, and non-moving analysis to improve cash flow and reduce dead inventory.", "Review weekly to tighten buying decisions and shelf rotation.", "Operations workspace", "Inventory analytics", "Operational insight for replenishment and assortment planning.");
        } else if (selected == btnReturns) {
            return new ReportMeta("Returns Register", "Unified view of sales and purchase returns for disputes, stock correction, and audit traceability.", "Use during month-end reconciliation to validate reversals and credits.", "Operations workspace", "Returns control", "Helps reconcile reverse flows with accounting and inventory.");
        } else if (selected == btnReorder) {
            return new ReportMeta("Reorder Alerts", "Low-stock monitoring report to prevent stock-outs on high-demand medicines.", "Review every morning before raising purchase orders.", "Operations workspace", "Inventory planning", "Built for proactive procurement and service-level control.");
        } else if (selected == btnItemWise) {
            return new ReportMeta("Item Performance", "Item-wise sales and tax performance view to identify winners, laggards, and pricing patterns.", "Use for assortment decisions and category level optimization.", "Operations workspace", "Merchandising insight", "Highlights SKU contribution and movement quality.");
        } else if (selected == btnDoctor) {
            return new ReportMeta("Doctor Insights", "Prescription trend view showing doctor-linked sales contribution and prescribing volume.", "Useful for relationship tracking and clinical demand trends.", "Operations workspace", "Channel insight", "Supports pharmacy relationship intelligence and demand understanding.");
        } else if (selected == btnProfitLoss) {
            return new ReportMeta("Profit & Loss", "Period profitability snapshot based on sales, purchases, discounts, and estimated margin view.", "Best used for owner review and margin health discussions.", "Operations workspace", "Financial insight", "Supports commercial review rather than statutory accounting.");
        } else if (selected == btnCreditNotes) {
            return new ReportMeta("Credit Notes", "Customer credit notes issued against sales returns, tracking pending liabilities.", "Track outstanding credit obligations.", "Operations workspace", "Returns control", "Tracks customer credit liabilities.");
        }
        return new ReportMeta("Day Book", "Daily billing and payment collection summary for reconciliation, cashier closing, and variance checks.", "Open this during shift handover and daily closure.", "Operations workspace", "Business analytics", "Operational reports optimized for day-to-day pharmacy management.");
    }

    @FXML
    private void exportToExcel() {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) return;

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Report");
        fileChooser.setInitialFileName("report_" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + ".csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(reportsTable.getScene().getWindow());
        if (file == null) return;

        List<String> headers = new ArrayList<>();
        for (TableColumn<?, ?> col : reportsTable.getColumns()) {
            headers.add(col.getText());
        }
        final boolean searchActive = hasActiveSearchFilter();
        final ObservableList<ObservableList<String>> visibleRows = FXCollections.observableArrayList(getPrintableRows());
        final ReportRange reportRange = captureReportRange();

        javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                try (PrintWriter writer = new PrintWriter(file)) {
                    // Header
                    writer.println(headers.stream()
                        .map(h -> "\"" + h.replace("\"", "\"\"") + "\"")
                        .collect(Collectors.joining(",")));

                    if (isPaginatedReport(selected) && !searchActive) {
                        // Buffered Export for paginated reports
                        int totalPages = (int) Math.ceil((double) totalRecordsCount / ROWS_PER_PAGE);
                        for (int p = 0; p < totalPages; p++) {
                            updateMessage("Exporting page " + (p + 1) + " of " + totalPages);
                            List<ObservableList<String>> pageData = fetchPageDataForExport(selected, p, reportRange);
                            for (List<String> row : pageData) {
                                writer.println(row.stream()
                                    .map(c -> "\"" + (c != null ? c.replace("\"", "\"\"") : "") + "\"")
                                    .collect(Collectors.joining(",")));
                            }
                        }
                    } else {
                        for (ObservableList<String> row : visibleRows) {
                            writer.println(row.stream()
                                .map(c -> "\"" + (c != null ? c.replace("\"", "\"\"") : "") + "\"")
                                .collect(Collectors.joining(",")));
                        }
                    }
                }
                return null;
            }

            @Override
            protected void succeeded() {
                showAlert("Export Successful", "Report exported to: " + file.getName());
            }

            @Override
            protected void failed() {
                logger.error("Report export failed", getException());
                showAlert("Export Failed", "Error during export: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(exportTask);
    }

    private ReportRange captureReportRange() {
        return new ReportRange(
                resolveReportStartDate(),
                resolveReportEndDate(),
                resolveReportStartDateTime(),
                resolveReportEndDateTime());
    }

    private List<ObservableList<String>> fetchPageDataForExport(ToggleButton selected, int pageIdx, ReportRange reportRange) {
        int offset = pageIdx * ROWS_PER_PAGE;
        if (selected == btnDayBook) {
            return mapInvoicesToReportData(saleDAO.getInvoicesPage("", reportRange.startDateTime(), reportRange.endDateTime(), offset, ROWS_PER_PAGE));
        } else if (selected == btnSales) {
            return mapSalesInvoicesToReportData(saleDAO.getInvoicesPage("", reportRange.startDateTime(), reportRange.endDateTime(), offset, ROWS_PER_PAGE));
        } else if (selected == btnPurchase) {
            return mapPurchaseInvoicesToReportData(purchaseDAO.getPurchaseInvoicesPage("", reportRange.startDateTime(), reportRange.endDateTime(), offset, ROWS_PER_PAGE));
        } else if (selected == btnMovement) {
            return mapMovementToReportData(analyticsDAO.getMovementAnalysisPage(reportRange.startDate(), reportRange.endDate(), offset, ROWS_PER_PAGE));
        } else if (selected == btnH1) {
            return mapGenericMapToReportData(h1RegisterDAO.getH1RecordsPage(reportRange.startDateTime(), reportRange.endDateTime(), offset, ROWS_PER_PAGE),
                new String[]{"invoice_date", "item_name", "batch_no", "customer_name", "customer_phone", "customer_address", "doctor_name", "quantity"});
        } else if (selected == btnNarcotics) {
            return mapGenericMapToReportData(h1RegisterDAO.getNarcoticsRecordsPage(reportRange.startDateTime(), reportRange.endDateTime(), offset, ROWS_PER_PAGE),
                new String[]{"dispensed_at", "item_name", "batch_no", "quantity", "customer_name", "customer_address", "doctor_name", "doctor_registration_no", "prescription_date", "dispensed_by", "invoice_no"});
        } else if (selected == btnReturns) {
            return mapGenericMapToReportData(analyticsDAO.getReturnsRegisterPage(reportRange.startDate(), reportRange.endDate(), offset, ROWS_PER_PAGE),
                new String[]{"no", "date", "type", "taxable", "tax", "round_off", "net", "reason"});
        } else if (selected == btnGst) {
            return mapGstr1ToReportData(taxReportDAO.getGSTR1ReportPage(reportRange.startDate(), reportRange.endDate(), offset, ROWS_PER_PAGE));
        } else if (selected == btnHsn) {
            return mapHsnToReportData(taxReportDAO.getHSNSummaryPage(reportRange.startDate(), reportRange.endDate(), offset, ROWS_PER_PAGE));
        } else if (selected == btnProfitLoss) {
            return mapPlToReportData(analyticsDAO.getProfitLossPage(reportRange.startDateTime(), reportRange.endDateTime(), offset, ROWS_PER_PAGE));
        }
        return new ArrayList<>();
    }

    @FXML
    private void printReport() {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        ObservableList<ObservableList<String>> printableRows = FXCollections.observableArrayList(getPrintableRows());
        if (printableRows.isEmpty()) {
            showAlert("No Data", "Please generate a report first.");
            return;
        }

        setReportSummaryText("Preparing print preview...");
        final boolean searchActive = hasActiveSearchFilter();
        final ReportRange reportRange = captureReportRange();
        
        javafx.concurrent.Task<PrintPreviewPayload> settingsTask = new javafx.concurrent.Task<>() {
            @Override
            protected PrintPreviewPayload call() throws Exception {
                ObservableList<ObservableList<String>> rowsForPreview = printableRows;
                if (selected != null && isPaginatedReport(selected) && !searchActive) {
                    rowsForPreview = FXCollections.observableArrayList();
                    int totalPages = (int) Math.ceil((double) totalRecordsCount / ROWS_PER_PAGE);
                    for (int p = 0; p < totalPages; p++) {
                        rowsForPreview.addAll(fetchPageDataForExport(selected, p, reportRange));
                    }
                }
                return new PrintPreviewPayload(companySettingsDAO.getSettings(), rowsForPreview);
            }

            @Override
            protected void succeeded() {
                PrintPreviewPayload payload = getValue();
                showPrintDialog(payload.settings(), payload.rows());
                setReportSummaryText("Print preview ready.");
            }

            @Override
            protected void failed() {
                logger.error("Failed to load company settings for print", getException());
                showAlert("Error", "Could not load pharmacy details for printing.");
            }
        };
        AppExecutor.runTask(settingsTask);
    }

    private void showPrintDialog(CompanySettings cs, ObservableList<ObservableList<String>> printableRows) {
        ReportPrintDocument reportDocument = buildReportPrintDocument(printableRows);
        Node previewContent = PrinterUtil.createReportContent(reportDocument);

        ScrollPane scrollPane = new ScrollPane(previewContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportWidth(850);
        scrollPane.setPrefViewportHeight(700);
        scrollPane.setStyle("-fx-background: #EEF3F7; -fx-background-color: #EEF3F7;");

        Stage stage = new Stage();
        stage.setTitle("Print Preview - " + reportTitleLabel.getText());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.initOwner(reportsTable.getScene().getWindow());

        Button printButton = new Button("Print");
        printButton.getStyleClass().add("report-toolbar-button");
        printButton.setPrefHeight(40);
        printButton.setOnAction(event -> {
            printButton.setDisable(true);
            printButton.setText("Printing...");
            PrinterUtil.printReport(reportDocument, printed -> {
                if (printed) {
                    showAlert("Print", "Report sent to printer successfully.");
                    stage.close();
                } else {
                    showAlert("Print Not Completed", "Report printing was cancelled or could not be completed.");
                    printButton.setDisable(false);
                    printButton.setText("Print");
                }
            });
        });

        Button savePdfButton = new Button("Save PDF");
        savePdfButton.getStyleClass().add("report-toolbar-button");
        savePdfButton.setPrefHeight(40);
        savePdfButton.setOnAction(event -> {
            savePdfButton.setDisable(true);
            savePdfButton.setText("Saving...");
            PrinterUtil.exportReportToPdf(reportDocument, exported -> {
                savePdfButton.setDisable(false);
                savePdfButton.setText("Save PDF");
                if (!exported) {
                    showAlert("PDF Not Saved", "Report PDF export was cancelled or could not be completed.");
                }
            });
        });

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("report-toolbar-button-secondary");
        closeButton.setPrefHeight(40);
        closeButton.setOnAction(e -> stage.close());

        HBox buttonBar = new HBox(20, printButton, savePdfButton, closeButton);
        buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
        buttonBar.setPadding(new javafx.geometry.Insets(15));
        buttonBar.setStyle("-fx-background-color: #F5F8FA;");

        javafx.scene.layout.VBox root = new javafx.scene.layout.VBox(10, scrollPane, buttonBar);
        root.setStyle("-fx-background-color: #EEF3F7; -fx-padding: 10;");

        Scene scene = UiUtil.createStyledScene(getClass(), root);
        stage.setScene(scene);
        stage.showAndWait();
    }

    private ReportPrintDocument buildReportPrintDocument(ObservableList<ObservableList<String>> printableRows) {
        String generatedBy = SessionManager.getCurrentUser() != null
                ? SessionManager.getCurrentUser().getUsername()
                : "System";
        String activeFilter = searchField != null ? searchField.getText() : null;
        String workspace = activeReportContextLabel != null && activeReportContextLabel.getText() != null && !activeReportContextLabel.getText().isBlank()
                ? activeReportContextLabel.getText()
                : (workspaceBadgeLabel != null ? workspaceBadgeLabel.getText() : "Operations workspace");

        List<String> headers = new ArrayList<>();
        for (TableColumn<?, ?> col : reportsTable.getColumns()) {
            if (col.isVisible()) {
                headers.add(col.getText());
            }
        }

        List<List<String>> rows = new ArrayList<>();
        for (ObservableList<String> row : printableRows) {
            rows.add(new ArrayList<>(row));
        }

        return new ReportPrintDocument(
                reportTitleLabel != null ? reportTitleLabel.getText() : "Operational Report",
                reportDescriptionLabel != null ? reportDescriptionLabel.getText() : null,
                workspace,
                complianceValueLabel != null ? complianceValueLabel.getText() : null,
                complianceNoteLabel != null ? complianceNoteLabel.getText() : null,
                buildReportPeriodLabel(),
                reportSummaryLabel != null ? reportSummaryLabel.getText() : null,
                generatedBy,
                LocalDateTime.now(),
                activeFilter,
                headers,
                rows);
    }

    private String buildReportPeriodLabel() {
        LocalDate start = resolveReportStartDate();
        LocalDate end = resolveReportEndDate();
        if (start == null && end == null) {
            return "All dates";
        }
        if (start == null) {
            return "Until " + end.format(DateTimeFormatter.ofPattern("dd MMM yyyy"));
        }
        if (end == null) {
            return "From " + start.format(DateTimeFormatter.ofPattern("dd MMM yyyy"));
        }
        return String.format("%s to %s",
                start.format(DateTimeFormatter.ofPattern("dd MMM yyyy")),
                end.format(DateTimeFormatter.ofPattern("dd MMM yyyy")));
    }

    private void showAlert(String title, String content) {
        javafx.application.Platform.runLater(() -> {
            Alert alert = new Alert(Alert.AlertType.INFORMATION);
            alert.setTitle(title);
            alert.setHeaderText(null);
            alert.setContentText(content);

            // Style the alert
            DialogPane dialogPane = alert.getDialogPane();
            dialogPane.setStyle("-fx-background-color: white; -fx-padding: 20;");
            java.net.URL cssUrl = getClass().getResource("/css/style.css");
            if (cssUrl != null) {
                dialogPane.getStylesheets().add(cssUrl.toExternalForm());
            }

            alert.showAndWait();
        });
    }

    // ===================== NEW REPORTS =====================

    private void setupItemWiseColumns() {
        addColumn("Item Name", 0, 200);
        addColumn("Qty Sold", 1, 80);
        addColumn("Avg Rate", 2, 100);
        addColumn("Total Value", 3, 120);
        addColumn("GST %", 4, 70);
        addColumn("GST Amt", 5, 100);
    }

    private void generateItemWiseReport(LocalDateTime reportStartDateTime, LocalDateTime reportEndDateTime) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> summary = saleDAO.getItemWiseSalesSummary(reportStartDateTime, reportEndDateTime);

        BigDecimal grandTotal = BigDecimal.ZERO;
        BigDecimal totalQty = BigDecimal.ZERO;

        for (Map<String, Object> item : summary) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) item.get("item_name"));
            BigDecimal qty = (BigDecimal) item.get("total_qty");
            row.add(formatQuantity(qty));
            row.add(formatAmount(item.get("avg_rate")));
            BigDecimal net = (BigDecimal) item.get("total_net");
            row.add(formatAmount(net));
            row.add(formatAmount(item.get("tax_percent")));
            row.add(formatAmount(item.get("total_tax")));
            data.add(row);

            grandTotal = grandTotal.add(net);
            totalQty = totalQty.add(qty);
        }

        final BigDecimal finalGrandTotal = grandTotal;
        final BigDecimal finalTotalQty = totalQty;
        Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Items: %d | Total Qty: %s | Total Value: Rs. %.2f",
                    data.size(), formatQuantity(finalTotalQty), finalGrandTotal));
        });
    }

    private void setupStockValueColumns() {
        addColumn("Item Name", 0, 200);
        addColumn("Current Stock", 1, 100);
        addColumn("Purchase Rate", 2, 100);
        addColumn("Stock Value (Cost)", 3, 130);
        addColumn("MRP", 4, 80);
        addColumn("Stock Value (MRP)", 5, 130);
    }

    private void generateStockValueReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Item> items = itemDAO.getItemsForStockValuation();

        BigDecimal totalCostValue = BigDecimal.ZERO;
        BigDecimal totalMrpValue = BigDecimal.ZERO;
        int itemCount = 0;

        for (Item item : items) {
            if (item.getCurrentStock() <= 0) continue;
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(item.getName());
            row.add(String.valueOf(item.getCurrentStock()));
            
            BigDecimal ratio = item.getUnitRatio();
            
            BigDecimal pRate = item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO;
            BigDecimal mrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
            
            // Valuation = (Pieces / Ratio) * PackRate
            BigDecimal costVal = pRate.multiply(new BigDecimal(item.getCurrentStock())).divide(ratio, 2, RoundingMode.HALF_UP);
            BigDecimal mrpVal = mrp.multiply(new BigDecimal(item.getCurrentStock())).divide(ratio, 2, RoundingMode.HALF_UP);

            row.add(String.format("%.2f", pRate));
            row.add(String.format("%.2f", costVal));
            row.add(String.format("%.2f", mrp));
            row.add(String.format("%.2f", mrpVal));
            data.add(row);

            totalCostValue = totalCostValue.add(costVal);
            totalMrpValue = totalMrpValue.add(mrpVal);
            itemCount++;
        }

        final int iCount = itemCount;
        final BigDecimal tCostValue = totalCostValue;
        final BigDecimal tMrpValue = totalMrpValue;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Items: %d | Cost Value: Rs. %.2f | MRP Value: Rs. %.2f | Margin: Rs. %.2f",
                    iCount, tCostValue, tMrpValue, tMrpValue.subtract(tCostValue)));
        });
    }

    private void setupGstr2Columns() {
        addColumn("Invoice No", 0, 120);
        addColumn("Vendor", 1, 150);
        addColumn("Date", 2, 100);
        addColumn("Taxable Val", 3, 100);
        addColumn("CGST", 4, 90);
        addColumn("SGST", 5, 90);
        addColumn("Total Tax", 6, 90);
        addColumn("Invoice Total", 7, 110);
    }

    private void generateGstr2Report(LocalDateTime reportStartDateTime, LocalDateTime reportEndDateTime) {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<PurchaseInvoice> invoices = purchaseDAO.getInvoicesByDateRange(reportStartDateTime, reportEndDateTime);

        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;
        BigDecimal grandTotal = BigDecimal.ZERO;

        for (PurchaseInvoice inv : invoices) {
            BigDecimal netAmt = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;
            BigDecimal totalAmt = inv.getTotalAmount() != null ? inv.getTotalAmount() : netAmt;
            BigDecimal taxAmt = inv.getTaxAmount() != null ? inv.getTaxAmount() : BigDecimal.ZERO;
            BigDecimal taxableVal = totalAmt.subtract(taxAmt);
            BigDecimal halfTax = taxAmt.divide(new BigDecimal("2"), 2, java.math.RoundingMode.HALF_UP);

            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo() != null ? inv.getInvoiceNo() : "-");
            row.add(inv.getVendorName() != null ? inv.getVendorName() : "Unknown");
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(String.format("%.2f", taxableVal));
            row.add(String.format("%.2f", halfTax)); // CGST
            row.add(String.format("%.2f", halfTax)); // SGST
            row.add(String.format("%.2f", taxAmt));
            row.add(String.format("%.2f", netAmt));
            data.add(row);

            totalTaxable = totalTaxable.add(taxableVal);
            totalTax = totalTax.add(taxAmt);
            grandTotal = grandTotal.add(netAmt);
        }

        final int invCount = invoices.size();
        final BigDecimal tTaxable = totalTaxable;
        final BigDecimal tTax = totalTax;
        final BigDecimal gTotal = grandTotal;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("GSTR-2 Preview | Invoices: %d | Taxable: Rs. %.2f | Tax: Rs. %.2f | Total: Rs. %.2f",
                    invCount, tTaxable, tTax, gTotal));
        });
    }

    private void pinActiveReportFilters(LocalDate startDate, LocalDate endDate) {
        activeReportFiltersPinned = true;
        activeStartDate = startDate;
        activeEndDate = endDate;
        startDateTime = startDate != null ? startDate.atStartOfDay() : null;
        endDateTime = endDate != null ? endDate.atTime(23, 59, 59) : null;
    }

    private LocalDate resolveReportStartDate() {
        if (activeReportFiltersPinned) {
            return activeStartDate;
        }
        return startDatePicker != null ? startDatePicker.getValue() : null;
    }

    private LocalDate resolveReportEndDate() {
        if (activeReportFiltersPinned) {
            return activeEndDate;
        }
        return endDatePicker != null ? endDatePicker.getValue() : null;
    }

    private LocalDateTime resolveReportStartDateTime() {
        if (activeReportFiltersPinned) {
            return startDateTime;
        }
        LocalDate startDate = startDatePicker != null ? startDatePicker.getValue() : null;
        return startDate != null ? startDate.atStartOfDay() : null;
    }

    private LocalDateTime resolveReportEndDateTime() {
        if (activeReportFiltersPinned) {
            return endDateTime;
        }
        LocalDate endDate = endDatePicker != null ? endDatePicker.getValue() : null;
        return endDate != null ? endDate.atTime(23, 59, 59) : null;
    }

    private ObservableList<ObservableList<String>> getPrintableRows() {
        if (filteredData != null && !filteredData.isEmpty()) {
            return filteredData;
        }
        if (currentData != null && !currentData.isEmpty()) {
            return currentData;
        }
        return reportsTable != null && reportsTable.getItems() != null
                ? FXCollections.observableArrayList(reportsTable.getItems())
                : FXCollections.observableArrayList();
    }

    private Object firstValue(Map<String, Object> record, String... keys) {
        for (String key : keys) {
            Object value = record.get(key);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    private String getStringValue(Map<String, Object> record, String key, String fallback) {
        Object value = record.get(key);
        if (value == null) {
            return fallback;
        }
        String text = value.toString();
        return text.isBlank() ? fallback : text;
    }

    private String formatAmount(Object value) {
        BigDecimal amount;
        if (value instanceof BigDecimal bigDecimal) {
            amount = bigDecimal;
        } else if (value instanceof Number number) {
            amount = BigDecimal.valueOf(number.doubleValue());
        } else if (value instanceof String text && !text.isBlank()) {
            try {
                amount = new BigDecimal(text);
            } catch (NumberFormatException e) {
                return text;
            }
        } else {
            amount = BigDecimal.ZERO;
        }
        return String.format("Rs. %,.2f", amount);
    }

    private String formatQuantity(Object value) {
        BigDecimal quantity;
        if (value instanceof BigDecimal bigDecimal) {
            quantity = bigDecimal;
        } else if (value instanceof Number number) {
            quantity = BigDecimal.valueOf(number.doubleValue());
        } else if (value instanceof String text && !text.isBlank()) {
            try {
                quantity = new BigDecimal(text);
            } catch (NumberFormatException e) {
                return text;
            }
        } else {
            quantity = BigDecimal.ZERO;
        }
        return quantity.stripTrailingZeros().toPlainString();
    }

    private String formatDateValue(Object value, String pattern) {
        if (value instanceof LocalDateTime localDateTime) {
            return localDateTime.format(DateTimeFormatter.ofPattern(pattern));
        }
        if (value instanceof Timestamp timestamp) {
            return timestamp.toLocalDateTime().format(DateTimeFormatter.ofPattern(pattern));
        }
        if (value instanceof LocalDate localDate) {
            return localDate.format(DateTimeFormatter.ofPattern(pattern));
        }
        return "-";
    }

    private void applyNavColor(ToggleButton btn, String color) {
        if (btn == null) return;
        String fullText = btn.getText();
        if (fullText != null && fullText.contains(" ")) {
            int firstSpace = fullText.indexOf(' ');
            String emoji = fullText.substring(0, firstSpace);
            String label = fullText.substring(firstSpace + 1);
            
            btn.setText(label);
            
            javafx.scene.text.Text icon = new javafx.scene.text.Text(emoji);
            icon.setStyle("-fx-fill: " + color + "; -fx-font-family: 'Segoe UI Emoji', 'Apple Color Emoji', sans-serif;");
            
            btn.setGraphic(icon);
            btn.setGraphicTextGap(10);
            btn.setStyle(""); // Ensure button text uses default CSS color
        } else {
            btn.setStyle("-fx-text-fill: " + color + ";");
        }
    }
}
