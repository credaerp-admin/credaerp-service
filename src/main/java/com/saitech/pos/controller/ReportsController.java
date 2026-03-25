package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.*;
import java.math.RoundingMode;
import com.saitech.pos.util.PrinterUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.UiUtil;
import com.saitech.pos.util.print.ReportPrintDocument;
import com.saitech.pos.util.print.ReportPrintLayout;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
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
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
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

    private static final int ROWS_PER_PAGE = 20;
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

    private LocalDateTime startDateTime;
    private LocalDateTime endDateTime;

    private record ReportMeta(String title, String description, String hint, String workspace, String complianceMode, String complianceNote) {}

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
        applyThisMonthPreset();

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
        if (filteredData == null || filteredData.isEmpty()) {
            reportsTable.setItems(FXCollections.observableArrayList());
            return reportsTable;
        }

        int fromIndex = pageIndex * ROWS_PER_PAGE;
        int toIndex = Math.min(fromIndex + ROWS_PER_PAGE, filteredData.size());
        
        currentData = FXCollections.observableArrayList(filteredData.subList(fromIndex, toIndex));
        reportsTable.setItems(currentData);
        
        // Ensure at least 10 records are visible (approx 45px per row + header)
        double minTableHeight = 500.0;
        double height = (currentData.size() * 42.0) + 50.0;
        reportsTable.setPrefHeight(Math.max(height, minTableHeight));
        reportsTable.setMinHeight(minTableHeight);
        reportsTable.setMaxHeight(890.0); // Allow up to 20 rows (20 * 42 + 50)
        
        return reportsTable;
    }

    private void setupSearchFilter() {
        if (searchField == null) return;
        searchField.textProperty().addListener((observable, oldValue, newValue) -> {
            if (masterData == null) return;
            
            if (newValue == null || newValue.isEmpty()) {
                refreshPagination(masterData);
                return;
            }

            String filter = newValue.toLowerCase();
            ObservableList<ObservableList<String>> filtered = FXCollections.observableArrayList();
            
            for (ObservableList<String> row : masterData) {
                boolean match = false;
                for (String cell : row) {
                    if (cell != null && cell.toLowerCase().contains(filter)) {
                        match = true;
                        break;
                    }
                }
                if (match) filtered.add(row);
            }
            refreshPagination(filtered);
        });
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
            CountDownLatch latch = new CountDownLatch(1);
            Platform.runLater(() -> {
                try {
                    switchReportView();
                } finally {
                    latch.countDown();
                }
            });
            try {
                latch.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                logger.warn("Interrupted while switching report view on FX thread", e);
            }
            return;
        }

        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) {
            btnDayBook.setSelected(true);
            selected = btnDayBook;
        }

        setReportTitleText(selected.getText());
        reportsTable.getColumns().clear();
        reportsTable.getItems().clear();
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

        if (startDate != null && endDate != null) {
            startDateTime = startDate.atStartOfDay();
            endDateTime = endDate.atTime(23, 59, 59);
        }

        // Re-create columns fresh before populating data to prevent column mismatch/hiding
        switchReportView();

        // selected already obtained above

        // UI Feedback
        setReportSummaryText("Generating report, please wait...");
        setUIBusy(true);

        javafx.concurrent.Task<Void> reportTask = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                if (selected == btnDayBook) generateDayBookReport();
                else if (selected == btnGst) generateGstReport();
                else if (selected == btnSales) generateSalesReport();
                else if (selected == btnExpiry) generateExpiryReport();
                else if (selected == btnHsn) generateHsnReport();
                else if (selected == btnPurchase) generatePurchaseReport();
                else if (selected == btnProfitLoss) generateProfitLossReport();
                else if (selected == btnMovement) generateMovementReport();
                else if (selected == btnDoctor) generateDoctorReport();
                else if (selected == btnH1) generateH1Report();
                else if (selected == btnNarcotics) generateNarcoticsReport();
                else if (selected == btnItemWise) generateItemWiseReport();
                else if (selected == btnStockValue) generateStockValueReport();
                else if (selected == btnGstr2) generateGstr2Report();
                else if (selected == btnTaxSummary) generateTaxSummaryReport();
                else if (selected == btnReturns) generateReturnsReport();
                else if (selected == btnCreditNotes) generateCreditNoteReport();
                else if (selected == btnReorder) generateReorderReport();
                return null;
            }

            @Override
            protected void succeeded() {
                setUIBusy(false);
                forceTableRefresh();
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

    private void generateDayBookReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<SaleInvoice> invoices = saleDAO.getInvoicesByDateRange(startDateTime, endDateTime);

        BigDecimal totalCash = BigDecimal.ZERO;
        BigDecimal totalCard = BigDecimal.ZERO;
        BigDecimal totalUpi = BigDecimal.ZERO;
        BigDecimal totalCredit = BigDecimal.ZERO;
        BigDecimal grandTotal = BigDecimal.ZERO;

        for (SaleInvoice inv : invoices) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm")) : "-");
            row.add(inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in");
            row.add(inv.getPaymentSummary());
            BigDecimal taxAmt = inv.getTaxAmount() != null ? inv.getTaxAmount() : BigDecimal.ZERO;
            BigDecimal netAmt = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;
            row.add(String.format("%.2f", taxAmt));
            row.add(String.format("%.2f", netAmt));
            data.add(row);

            grandTotal = grandTotal.add(netAmt);
            totalCash = totalCash.add(inv.getPayments() != null && !inv.getPayments().isEmpty()
                    ? inv.getPayments().stream()
                    .filter(payment -> "Cash".equalsIgnoreCase(payment.getPaymentMode()))
                    .map(payment -> payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : ("Cash".equalsIgnoreCase(inv.getPaymentMode()) ? inv.getNetAmount() : BigDecimal.ZERO));
            totalCard = totalCard.add(inv.getPayments() != null && !inv.getPayments().isEmpty()
                    ? inv.getPayments().stream()
                    .filter(payment -> "Card".equalsIgnoreCase(payment.getPaymentMode()))
                    .map(payment -> payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : ("Card".equalsIgnoreCase(inv.getPaymentMode()) ? inv.getNetAmount() : BigDecimal.ZERO));
            totalUpi = totalUpi.add(inv.getPayments() != null && !inv.getPayments().isEmpty()
                    ? inv.getPayments().stream()
                    .filter(payment -> "UPI".equalsIgnoreCase(payment.getPaymentMode()))
                    .map(payment -> payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : ("UPI".equalsIgnoreCase(inv.getPaymentMode()) ? inv.getNetAmount() : BigDecimal.ZERO));
            totalCredit = totalCredit.add(inv.getPayments() != null && !inv.getPayments().isEmpty()
                    ? inv.getPayments().stream()
                    .filter(payment -> "Credit".equalsIgnoreCase(payment.getPaymentMode()))
                    .map(payment -> payment.getAmount() != null ? payment.getAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    : ("Credit".equalsIgnoreCase(inv.getPaymentMode()) ? inv.getNetAmount() : BigDecimal.ZERO));
        }

        final BigDecimal fTotalCash = totalCash;
        final BigDecimal fTotalCard = totalCard;
        final BigDecimal fTotalUpi = totalUpi;
        final BigDecimal fTotalCredit = totalCredit;
        final BigDecimal fGrandTotal = grandTotal;
        final int invCount = invoices.size();

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Cash: Rs. %.2f | Card: Rs. %.2f | UPI: Rs. %.2f | Credit: Rs. %.2f | Total: Rs. %.2f | Invoices: %d",
                    fTotalCash, fTotalCard, fTotalUpi, fTotalCredit, fGrandTotal, invCount));
        });
    }

    private void generateGstReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> reports = taxReportDAO.getGSTR1Report(startDatePicker.getValue(), endDatePicker.getValue());

        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;

        for (Map<String, Object> report : reports) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) report.get("invoice_no"));
            row.add(((LocalDateTime) report.get("invoice_date")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add((String) report.get("gstin"));
            BigDecimal taxable = report.get("taxable_value") != null ? (BigDecimal) report.get("taxable_value") : BigDecimal.ZERO;
            BigDecimal rate = report.get("rate") != null ? (BigDecimal) report.get("rate") : BigDecimal.ZERO;
            BigDecimal cgst = report.get("cgst") != null ? (BigDecimal) report.get("cgst") : BigDecimal.ZERO;
            BigDecimal sgst = report.get("sgst") != null ? (BigDecimal) report.get("sgst") : BigDecimal.ZERO;
            BigDecimal totalTaxAmt = report.get("total_tax") != null ? (BigDecimal) report.get("total_tax") : BigDecimal.ZERO;

            row.add(String.format("%.2f", taxable));
            row.add(String.format("%.1f", rate));
            row.add(String.format("%.2f", cgst));
            row.add(String.format("%.2f", sgst));
            row.add("0.00"); // IGST
            
            BigDecimal invoiceValue = report.get("invoice_value") != null ? (BigDecimal) report.get("invoice_value") : taxable.add(totalTaxAmt);
            row.add(String.format("%.2f", invoiceValue));

            data.add(row);
            totalTaxable = totalTaxable.add(taxable);
            totalTax = totalTax.add(totalTaxAmt);
        }

        final BigDecimal fTotalTaxable = totalTaxable;
        final BigDecimal fTotalTax = totalTax;
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("GSTR-1 Format | Taxable: Rs. %.2f | Total Tax: Rs. %.2f (CGST + SGST)",
                    fTotalTaxable, fTotalTax));
        });
    }

    private void generateMovementReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();

        LocalDate startDate = startDatePicker.getValue();
        LocalDate endDate = endDatePicker.getValue();
        List<Map<String, Object>> items = analyticsDAO.getMovementAnalysis(startDate, endDate);

        int fastCount = 0, slowCount = 0, nonMovingCount = 0;

        for (Map<String, Object> item : items) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add((String) item.get("name"));
            row.add(String.valueOf(item.get("stock")));
            row.add(String.valueOf(item.get("qty_sold")));
            java.math.BigDecimal ads = item.get("ads") != null ? (java.math.BigDecimal) item.get("ads") : java.math.BigDecimal.ZERO;
            java.math.BigDecimal doc = item.get("doc") != null ? (java.math.BigDecimal) item.get("doc") : java.math.BigDecimal.ZERO;
            row.add(ads.toPlainString());
            row.add(doc.intValue() >= 999 ? "∞" : doc.toPlainString() + " days");

            String classification = (String) item.get("classification");
            row.add(classification);
            data.add(row);

            switch (classification) {
                case "FAST": fastCount++; break;
                case "SLOW": slowCount++; break;
                case "NON-MOVING": nonMovingCount++; break;
            }
        }

        final int fCount = fastCount;
        final int sCount = slowCount;
        final int nmCount = nonMovingCount;
        final int totalSize = items.size();

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format(
                    "Fast: %d | Slow: %d | Non-Moving: %d | Total Items: %d",
                    fCount, sCount, nmCount, totalSize));
        });
    }

    private void generateDoctorReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        LocalDate startDate = startDatePicker.getValue();
        LocalDate endDate = endDatePicker.getValue();
        List<Map<String, Object>> doctors = analyticsDAO.getDoctorPerformance(startDate, endDate);

        BigDecimal totalRevenue = BigDecimal.ZERO;
        for (Map<String, Object> doc : doctors) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(doc.get("doctor") != null ? doc.get("doctor").toString() : "Unknown");
            row.add(String.valueOf(doc.get("visits")));
            BigDecimal revenue = doc.get("revenue") != null ? (BigDecimal) doc.get("revenue") : BigDecimal.ZERO;
            BigDecimal apv = doc.get("apv") != null ? (BigDecimal) doc.get("apv") : BigDecimal.ZERO;
            row.add(String.format("%.2f", revenue));
            row.add(String.format("%.2f", apv));
            data.add(row);
            totalRevenue = totalRevenue.add(revenue);
        }

        final int docCount = doctors.size();
        final BigDecimal fTotalRevenue = totalRevenue;
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Doctors: %d | Total Revenue: Rs. %.2f", docCount, fTotalRevenue));
        });
    }

    private void generateH1Report() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> records = h1RegisterDAO.getH1Records(startDateTime, endDateTime);

        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(((LocalDateTime) rec.get("invoice_date")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add((String) rec.get("item_name"));
            row.add((String) rec.get("batch_no"));
            row.add((String) rec.get("customer_name"));
            row.add(rec.get("customer_phone") != null ? (String) rec.get("customer_phone") : "N/A");
            row.add(rec.get("customer_address") != null ? (String) rec.get("customer_address") : "-");
            row.add((String) rec.get("doctor_name"));
            row.add(String.valueOf(rec.get("quantity")));
            data.add(row);
        }

        final int recordCount = records.size();
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText("Schedule H1 Register: " + recordCount + " records found.");
        });
    }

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

    private void generateHsnReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<SaleInvoice> invoices = saleDAO.getInvoicesByDateRange(startDateTime, endDateTime);

        // Group by HSN code
        Map<String, HsnSummary> hsnMap = new HashMap<>();

        for (SaleInvoice inv : invoices) {
            for (SaleItem item : inv.getItems()) {
                String hsn = item.getHsnCode() != null ? item.getHsnCode() : "OTHERS";
                HsnSummary summary = hsnMap.getOrDefault(hsn, new HsnSummary());
                summary.hsn = hsn;
                summary.description = item.getItemName();
                summary.quantity += item.getQuantity();
                summary.taxableValue = summary.taxableValue.add(item.getTaxableValue() != null ? item.getTaxableValue() : BigDecimal.ZERO);
                summary.cgst = summary.cgst.add(item.getCgstAmount() != null ? item.getCgstAmount() : BigDecimal.ZERO);
                summary.sgst = summary.sgst.add(item.getSgstAmount() != null ? item.getSgstAmount() : BigDecimal.ZERO);
                summary.total = summary.total.add(item.getNetAmount() != null ? item.getNetAmount() : BigDecimal.ZERO);
                hsnMap.put(hsn, summary);
            }
        }

        BigDecimal totalTaxable = BigDecimal.ZERO;
        BigDecimal totalTax = BigDecimal.ZERO;

        for (HsnSummary summary : hsnMap.values()) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(summary.hsn);
            row.add(summary.description.length() > 30 ? summary.description.substring(0, 30) + "..." : summary.description);
            row.add(String.valueOf(summary.quantity));
            row.add(String.format("%.2f", summary.taxableValue));
            row.add(String.format("%.2f", summary.cgst));
            row.add(String.format("%.2f", summary.sgst));
            row.add("0.00"); // IGST
            row.add(String.format("%.2f", summary.total));
            data.add(row);

            totalTaxable = totalTaxable.add(summary.taxableValue);
            totalTax = totalTax.add(summary.cgst).add(summary.sgst);
        }

        final int hsnCount = hsnMap.size();
        final BigDecimal tTaxable = totalTaxable;
        final BigDecimal tTax = totalTax;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("HSN Codes: %d | Taxable: Rs. %.2f | Total Tax: Rs. %.2f",
                    hsnCount, tTaxable, tTax));
        });
    }

    private void generateReturnsReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> records = analyticsDAO.getReturnsRegister(startDatePicker.getValue(), endDatePicker.getValue());

        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(rec.get("no").toString());
            row.add(((LocalDateTime) rec.get("date")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add(rec.get("type").toString());
            row.add(String.format("%.2f", rec.get("taxable") != null ? (BigDecimal) rec.get("taxable") : BigDecimal.ZERO));
            row.add(String.format("%.2f", rec.get("tax") != null ? (BigDecimal) rec.get("tax") : BigDecimal.ZERO));
            row.add(String.format("%.2f", rec.get("round_off") != null ? (BigDecimal) rec.get("round_off") : BigDecimal.ZERO));
            row.add(String.format("%.2f", rec.get("net") != null ? (BigDecimal) rec.get("net") : BigDecimal.ZERO));
            row.add(rec.get("reason") != null ? rec.get("reason").toString() : "-");
            data.add(row);
        }

        final int recordCount = records.size();
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText("Returns Register: " + recordCount + " records found.");
        });
    }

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
            row.add(String.format("%.2f", amount));
            row.add(rec.get("status").toString());
            data.add(row);
            totalCredit = totalCredit.add(amount);
        }

        final int recordCount = records.size();
        final BigDecimal fTotal = totalCredit;
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Available Credit Notes: %d | Total Outstanding: Rs. %.2f", recordCount, fTotal));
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

    private void generateNarcoticsReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> records = h1RegisterDAO.getNarcoticsRecords(startDateTime, endDateTime);

        for (Map<String, Object> rec : records) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(((LocalDateTime) rec.get("dispensed_at")).format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add((String) rec.get("invoice_no"));
            row.add((String) rec.get("item_name"));
            row.add((String) rec.get("batch_no"));
            row.add(String.valueOf(rec.get("quantity")));
            row.add((String) rec.get("customer_name"));
            row.add(rec.get("customer_address") != null ? (String) rec.get("customer_address") : "-");
            row.add((String) rec.get("doctor_name"));
            row.add((String) rec.get("doctor_registration_no"));
            data.add(row);
        }

        final int recordCount = records.size();
        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText("Narcotics (Schedule X) Register: " + recordCount + " records found.");
        });
    }

    private void generateSalesReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<SaleInvoice> invoices = saleDAO.getInvoicesByDateRange(startDateTime, endDateTime);

        int totalItems = 0;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalAmount = BigDecimal.ZERO;

        for (SaleInvoice inv : invoices) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in");
            row.add(inv.getCustomerPhone() != null ? inv.getCustomerPhone() : "-");
            row.add(inv.getDoctorName() != null ? inv.getDoctorName() : "-");
            row.add(String.valueOf(inv.getItems().size()));
            BigDecimal totAmt = inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO;
            BigDecimal taxbAmt = inv.getTaxableAmount() != null ? inv.getTaxableAmount() : BigDecimal.ZERO;
            BigDecimal taxAmt = inv.getTaxAmount() != null ? inv.getTaxAmount() : BigDecimal.ZERO;
            BigDecimal discAmt = inv.getDiscountAmount() != null ? inv.getDiscountAmount() : BigDecimal.ZERO;
            BigDecimal netAmt = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;

            row.add(String.format("%.2f", totAmt));
            row.add(String.format("%.2f", taxbAmt));
            row.add(String.format("%.2f", taxAmt));
            row.add(String.format("%.2f", discAmt));
            row.add(String.format("%.2f", netAmt));
            row.add(inv.getPaymentSummary());
            row.add(inv.getCreatedByUsername() != null && !inv.getCreatedByUsername().isBlank()
                    ? inv.getCreatedByUsername()
                    : (inv.getCreatedBy() > 0 ? "User #" + inv.getCreatedBy() : "System"));
            data.add(row);

            totalItems += inv.getItems().size();
            totalDiscount = totalDiscount.add(discAmt);
            totalAmount = totalAmount.add(netAmt);
        }

        final int invCount = invoices.size();
        final int tItems = totalItems;
        final BigDecimal tDiscount = totalDiscount;
        final BigDecimal tAmount = totalAmount;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Invoices: %d | Items: %d | Discount: Rs. %.2f | Total: Rs. %.2f",
                    invCount, tItems, tDiscount, tAmount));
        });
    }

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
            row.add(String.format("%.2f", batch.getMrp()));

            BigDecimal value = batch.getMrp().multiply(new BigDecimal(batch.getQuantity()));
            row.add(String.format("%.2f", value));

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
            setReportSummaryText(String.format("Snapshot (next 90 days) | Expired: %d | Expiring Soon: %d | Value at Risk: Rs. %.2f",
                    expdCount, expgCount, tValue));
        });
    }

    private void generatePurchaseReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<PurchaseInvoice> invoices = purchaseDAO.getInvoicesByDateRange(startDateTime, endDateTime);

        BigDecimal totalAmount = BigDecimal.ZERO;
        int totalItems = 0;

        for (PurchaseInvoice inv : invoices) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo() != null ? inv.getInvoiceNo() : "-");
            row.add(inv.getVendorName() != null ? inv.getVendorName() : "Unknown");
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(String.valueOf(inv.getItems() != null ? inv.getItems().size() : 0));
            
            BigDecimal totalAmt = inv.getTotalAmount() != null ? inv.getTotalAmount() : BigDecimal.ZERO;
            BigDecimal taxAmt = inv.getTaxAmount() != null ? inv.getTaxAmount() : BigDecimal.ZERO;
            BigDecimal discAmt = inv.getDiscountAmount() != null ? inv.getDiscountAmount() : BigDecimal.ZERO;
            BigDecimal netAmt = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;
            
            row.add(String.format("%.2f", totalAmt));
            row.add(String.format("%.2f", totalAmt.subtract(taxAmt))); // Taxable
            row.add(String.format("%.2f", taxAmt));
            row.add(String.format("%.2f", discAmt));
            row.add(String.format("%.2f", netAmt));
            row.add(inv.getPaymentStatus() != null ? inv.getPaymentStatus() : "-");
            data.add(row);

            totalAmount = totalAmount.add(netAmt);
            totalItems += inv.getItems() != null ? inv.getItems().size() : 0;
        }

        final int invCount = invoices.size();
        final int tItems = totalItems;
        final BigDecimal tAmount = totalAmount;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Invoices: %d | Items: %d | Total Procurement: Rs. %.2f",
                    invCount, tItems, tAmount));
        });
    }

    private void generateProfitLossReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();

        // Get sales and purchases for the period
        List<SaleInvoice> sales = saleDAO.getInvoicesByDateRange(startDateTime, endDateTime);
        List<PurchaseInvoice> purchases = purchaseDAO.getInvoicesByDateRange(startDateTime, endDateTime);

        BigDecimal totalSales = BigDecimal.ZERO;
        BigDecimal totalPurchases = BigDecimal.ZERO;
        BigDecimal totalDiscount = BigDecimal.ZERO;
        BigDecimal totalProfit = BigDecimal.ZERO;

        // Calculate sales summary
        for (SaleInvoice inv : sales) {
            totalSales = totalSales.add(inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO);
            totalDiscount = totalDiscount.add(inv.getDiscountAmount() != null ? inv.getDiscountAmount() : BigDecimal.ZERO);

            // Calculate profit per invoice (simplified)
            BigDecimal invoiceProfit = BigDecimal.ZERO;
            for (SaleItem item : inv.getItems()) {
                if (item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal cost = item.getPurchaseRate().multiply(new BigDecimal(item.getQuantity()));
                    BigDecimal revenue = item.getTaxableValue() != null ? item.getTaxableValue() : BigDecimal.ZERO; // Use Tax-Exclusive for profit calculation
                    invoiceProfit = invoiceProfit.add(revenue.subtract(cost));
                }
            }
            totalProfit = totalProfit.add(invoiceProfit);

            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add("SALE");
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(inv.getCustomerName() != null ? inv.getCustomerName() : "Walk-in");
            row.add(String.format("%.2f", inv.getNetAmount()));
            // Calculate actual cost from purchase rates
            BigDecimal invoiceCost = BigDecimal.ZERO;
            for (SaleItem item : inv.getItems()) {
                if (item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) {
                    invoiceCost = invoiceCost.add(item.getPurchaseRate().multiply(new BigDecimal(item.getQuantity())));
                }
            }
            row.add(String.format("%.2f", invoiceCost));
            row.add(String.format("%.2f", invoiceProfit));
            data.add(row);
        }

        // Calculate purchase summary
        for (PurchaseInvoice inv : purchases) {
            BigDecimal netAmt = inv.getNetAmount() != null ? inv.getNetAmount() : BigDecimal.ZERO;
            totalPurchases = totalPurchases.add(netAmt);

            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add("PURCHASE");
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(inv.getVendorName());
            row.add(String.format("%.2f", BigDecimal.ZERO));
            row.add(String.format("%.2f", netAmt));
            row.add(String.format("%.2f", netAmt.negate()));
            data.add(row);
        }

        final BigDecimal fTotalSales = totalSales;
        final BigDecimal fTotalPurchases = totalPurchases;
        final BigDecimal fTotalProfit = totalProfit;
        final BigDecimal fTotalDiscount = totalDiscount;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Sales: Rs. %.2f | Procurement: Rs. %.2f | Gross Profit: Rs. %.2f | Discount: Rs. %.2f",
                    fTotalSales, fTotalPurchases, fTotalProfit, fTotalDiscount));
        });
    }

    private void generateTaxSummaryReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<Map<String, Object>> records = analyticsDAO.getTaxWiseSalesSummary(startDatePicker.getValue(), endDatePicker.getValue());
        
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
        addColumn("Description", 1, 200);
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
        if (searchField != null) searchField.setPromptText("Search within " + meta.title().toLowerCase(Locale.ROOT) + " results");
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
        }
        return new ReportMeta("Day Book", "Daily billing and payment collection summary for reconciliation, cashier closing, and variance checks.", "Open this during shift handover and daily closure.", "Operations workspace", "Business analytics", "Operational reports optimized for day-to-day pharmacy management.");
    }

    @FXML
    private void exportToExcel() {
        if (filteredData.isEmpty()) {
            showAlert("No Data", "Please generate a report first.");
            return;
        }

        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Export Report");
        fileChooser.setInitialFileName("report_" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd")) + ".csv");
        fileChooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV Files", "*.csv"));

        File file = fileChooser.showSaveDialog(reportsTable.getScene().getWindow());
        if (file == null) return;

        // Extract data currently on UI thread
        List<String> headers = new ArrayList<>();
        for (TableColumn<?, ?> col : reportsTable.getColumns()) {
            headers.add(col.getText());
        }
        
        List<List<String>> dataRows = new ArrayList<>();
        for (ObservableList<String> row : filteredData) {
            dataRows.add(new ArrayList<>(row));
        }

        javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                try (PrintWriter writer = new PrintWriter(file)) {
                    // Write headers with quotes for maximum compatibility
                    StringBuilder headerLine = new StringBuilder();
                    for (String header : headers) {
                        headerLine.append("\"").append(header.replace("\"", "\"\"")).append("\",");
                    }
                    if (headerLine.length() > 0) {
                        writer.println(headerLine.substring(0, headerLine.length() - 1));
                    }

                    // Write data
                    for (List<String> row : dataRows) {
                        StringBuilder line = new StringBuilder();
                        for (String cell : row) {
                            String value = cell != null ? cell.replace("\"", "\"\"") : "";
                            line.append("\"").append(value).append("\",");
                        }
                        if (line.length() > 0) {
                            writer.println(line.substring(0, line.length() - 1));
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
                showAlert("Export Failed", "Error: " + getException().getMessage());
            }
        };

        AppExecutor.runTask(exportTask);
    }

    @FXML
    private void printReport() {
        if (filteredData.isEmpty()) {
            showAlert("No Data", "Please generate a report first.");
            return;
        }

        setReportSummaryText("Preparing print preview...");
        
        javafx.concurrent.Task<CompanySettings> settingsTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() throws Exception {
                return companySettingsDAO.getSettings();
            }

            @Override
            protected void succeeded() {
                CompanySettings cs = getValue();
                showPrintDialog(cs);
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

    private void showPrintDialog(CompanySettings cs) {
        ReportPrintDocument reportDocument = buildReportPrintDocument();
        List<Node> pages = ReportPrintLayout.buildPages(reportDocument, cs);
        Node previewContent = ReportPrintLayout.buildPreview(pages);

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
            boolean printed = PrinterUtil.printReport(reportDocument);
            if (printed) {
                showAlert("Print", "Report sent to printer successfully.");
                stage.close();
            } else {
                showAlert("Print Not Completed", "Report printing was cancelled or could not be completed.");
            }
        });

        Button closeButton = new Button("Close");
        closeButton.getStyleClass().add("report-toolbar-button-secondary");
        closeButton.setPrefHeight(40);
        closeButton.setOnAction(e -> stage.close());

        HBox buttonBar = new HBox(20, printButton, closeButton);
        buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
        buttonBar.setPadding(new javafx.geometry.Insets(15));
        buttonBar.setStyle("-fx-background-color: #F5F8FA;");

        javafx.scene.layout.VBox root = new javafx.scene.layout.VBox(10, scrollPane, buttonBar);
        root.setStyle("-fx-background-color: #EEF3F7; -fx-padding: 10;");

        Scene scene = UiUtil.createStyledScene(getClass(), root);
        stage.setScene(scene);
        stage.showAndWait();
    }

    private ReportPrintDocument buildReportPrintDocument() {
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
        for (ObservableList<String> row : filteredData) {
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
        LocalDate start = startDatePicker != null ? startDatePicker.getValue() : null;
        LocalDate end = endDatePicker != null ? endDatePicker.getValue() : null;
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
            dialogPane.getStylesheets().add(getClass().getResource("/css/style.css").toExternalForm());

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

    private void generateItemWiseReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<SaleInvoice> invoices = saleDAO.getInvoicesByDateRange(startDateTime, endDateTime);

        // Group by item name
        Map<String, double[]> itemMap = new LinkedHashMap<>(); // name -> [qtySold, totalValue, totalTax, taxPercent]
        for (SaleInvoice inv : invoices) {
            for (SaleItem item : inv.getItems()) {
                String name = item.getItemName();
                if (name == null || name.isBlank()) {
                    name = "Unknown Item " + item.getItemId();
                }
                double[] vals = itemMap.getOrDefault(name, new double[]{0, 0, 0, 0});
                vals[0] += item.getQuantity();
                vals[1] += item.getNetAmount() != null ? item.getNetAmount().doubleValue() : 0.0;
                vals[2] += item.getTaxAmount() != null ? item.getTaxAmount().doubleValue() : 0.0;
                vals[3] = item.getTaxPercent() != null ? item.getTaxPercent().doubleValue() : 0.0;
                itemMap.put(name, vals);
            }
        }

        BigDecimal grandTotal = BigDecimal.ZERO;
        int totalQty = 0;

        for (Map.Entry<String, double[]> entry : itemMap.entrySet()) {
            double[] v = entry.getValue();
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(entry.getKey());
            row.add(String.valueOf((int) v[0]));
            row.add(String.format("%.2f", v[0] > 0 ? v[1] / v[0] : 0));
            row.add(String.format("%.2f", v[1]));
            row.add(String.format("%.1f", v[3]));
            row.add(String.format("%.2f", v[2]));
            data.add(row);
            grandTotal = grandTotal.add(BigDecimal.valueOf(v[1]));
            totalQty += (int) v[0];
        }

        final int mapSize = itemMap.size();
        final int totQty = totalQty;
        final BigDecimal gTotal = grandTotal;

        javafx.application.Platform.runLater(() -> {
            setReportData(data);
            setReportSummaryText(String.format("Items: %d | Total Qty: %d | Total Value: Rs. %.2f",
                    mapSize, totQty, gTotal));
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
            
            BigDecimal ratio = item.getRatio() != null ? item.getRatio() : BigDecimal.ONE;
            if (ratio.compareTo(BigDecimal.ZERO) == 0) ratio = BigDecimal.ONE;
            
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

    private void generateGstr2Report() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        List<PurchaseInvoice> invoices = purchaseDAO.getInvoicesByDateRange(startDateTime, endDateTime);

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
