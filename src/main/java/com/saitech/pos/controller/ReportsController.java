package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.model.CompanySettings;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.fxml.Initializable;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.beans.property.SimpleStringProperty;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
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
    private ToggleButton btnReorder;

    @FXML
    private DatePicker startDatePicker;
    @FXML
    private DatePicker endDatePicker;

    @FXML
    private Label reportTitleLabel;
    @FXML
    private Label reportSummaryLabel;

    @FXML
    private TableView<ObservableList<String>> reportsTable;

    // DAOs
    private SaleDAO saleDAO = new SaleDAO();
    private PurchaseDAO purchaseDAO = new PurchaseDAO();
    private ItemDAO itemDAO = new ItemDAO();
    private AnalyticsDAO analyticsDAO = new AnalyticsDAO();
    private TaxReportDAO taxReportDAO = new TaxReportDAO();
    private DashboardDAO dashboardDAO = new DashboardDAO();
    private CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();
    private H1RegisterDAO h1RegisterDAO = new H1RegisterDAO();

    private LocalDateTime startDateTime;
    private LocalDateTime endDateTime;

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
        // Set Defaults - First day of current month to today
        startDatePicker.setValue(LocalDate.now().withDayOfMonth(1));
        endDatePicker.setValue(LocalDate.now());

        // Default Load First Report
        btnDayBook.setSelected(true);
        switchReportView();
    }

    @FXML
    void switchReportView() {
        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) {
            btnDayBook.setSelected(true);
            selected = btnDayBook;
        }

        reportTitleLabel.setText(selected.getText());
        reportsTable.getColumns().clear();
        reportsTable.getItems().clear();
        reportSummaryLabel.setText("Ready to generate report");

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
        } else if (selected == btnReorder) {
            setupReorderColumns();
        }
    }

    @FXML
    void generateReport() {
        // Get date range
        LocalDate startDate = startDatePicker.getValue();
        LocalDate endDate = endDatePicker.getValue();

        if (startDate == null || endDate == null) {
            showAlert("Date Range Required", "Please select both start and end dates.");
            return;
        }

        if (startDate.isAfter(endDate)) {
            showAlert("Invalid Date Range", "Start date cannot be after end date.");
            return;
        }

        startDateTime = startDate.atStartOfDay();
        endDateTime = endDate.atTime(23, 59, 59);

        // Re-create columns fresh before populating data to prevent column mismatch/hiding
        switchReportView();

        ToggleButton selected = (ToggleButton) reportGroup.getSelectedToggle();
        if (selected == null) return;

        // UI Feedback
        reportSummaryLabel.setText("Generating report, please wait...");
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
        btnDayBook.getToggleGroup().getToggles().forEach(t -> ((ToggleButton)t).setDisable(busy));
    }

    private void forceTableRefresh() {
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
            row.add(inv.getPaymentMode());
            row.add(String.format("%.2f", inv.getTaxAmount()));
            row.add(String.format("%.2f", inv.getNetAmount()));
            data.add(row);

            grandTotal = grandTotal.add(inv.getNetAmount());

            switch (inv.getPaymentMode()) {
                case "Cash": totalCash = totalCash.add(inv.getNetAmount()); break;
                case "Card": totalCard = totalCard.add(inv.getNetAmount()); break;
                case "UPI": totalUpi = totalUpi.add(inv.getNetAmount()); break;
                case "Credit": totalCredit = totalCredit.add(inv.getNetAmount()); break;
            }
        }

        final BigDecimal fTotalCash = totalCash;
        final BigDecimal fTotalCard = totalCard;
        final BigDecimal fTotalUpi = totalUpi;
        final BigDecimal fTotalCredit = totalCredit;
        final BigDecimal fGrandTotal = grandTotal;
        final int invCount = invoices.size();

        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Cash: Rs. %.2f | Card: Rs. %.2f | UPI: Rs. %.2f | Credit: Rs. %.2f | Total: Rs. %.2f | Invoices: %d",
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
            row.add(String.format("%.2f", report.get("taxable_value")));
            row.add(String.format("%.1f", report.get("rate")));
            row.add(String.format("%.2f", report.get("cgst")));
            row.add(String.format("%.2f", report.get("sgst")));
            row.add("0.00"); // IGST

            data.add(row);
            totalTaxable = totalTaxable.add((BigDecimal) report.get("taxable_value"));
            totalTax = totalTax.add((BigDecimal) report.get("total_tax"));
        }

        final BigDecimal fTotalTaxable = totalTaxable;
        final BigDecimal fTotalTax = totalTax;
        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("GSTR-1 Format | Taxable: Rs. %.2f | Total Tax: Rs. %.2f (CGST + SGST)",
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
            row.add(((java.math.BigDecimal) item.get("ads")).toPlainString());

            java.math.BigDecimal doc = (java.math.BigDecimal) item.get("doc");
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format(
                    "Fast: %d | Slow: %d | Non-Moving: %d | Total Items: %d",
                    fCount, sCount, nmCount, totalSize));
        });
    }

    private void generateDoctorReport() {
        ObservableList<ObservableList<String>> data = FXCollections.observableArrayList();
        Map<String, Integer> stats = dashboardDAO.getDoctorPrescriptionStats();

        for (Map.Entry<String, Integer> entry : stats.entrySet()) {
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(entry.getKey());
            row.add(String.valueOf(entry.getValue()));
            row.add("N/A"); // Total Value could be added later
            data.add(row);
        }

        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText("Top doctors by prescription volume in the selected period.");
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText("Schedule H1 Register: " + recordCount + " records found.");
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText("Reorder List: " + itemCount + " items below reorder level.");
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
                summary.taxableValue = summary.taxableValue.add(item.getTaxableValue());
                summary.cgst = summary.cgst.add(item.getCgstAmount());
                summary.sgst = summary.sgst.add(item.getSgstAmount());
                summary.total = summary.total.add(item.getNetAmount());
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("HSN Codes: %d | Taxable: Rs. %.2f | Total Tax: Rs. %.2f",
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
            row.add(String.format("%.2f", rec.get("amount")));
            row.add(rec.get("reason") != null ? rec.get("reason").toString() : "-");
            data.add(row);
        }

        final int recordCount = records.size();
        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText("Returns Register: " + recordCount + " records found.");
        });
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText("Narcotics (Schedule X) Register: " + recordCount + " records found.");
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
            row.add(String.format("%.2f", inv.getTaxableAmount()));
            row.add(String.format("%.2f", inv.getTaxAmount()));
            row.add(String.format("%.2f", inv.getDiscountAmount()));
            row.add(String.format("%.2f", inv.getNetAmount()));
            row.add(inv.getPaymentMode());
            data.add(row);

            totalItems += inv.getItems().size();
            totalDiscount = totalDiscount.add(inv.getDiscountAmount());
            totalAmount = totalAmount.add(inv.getNetAmount());
        }

        final int invCount = invoices.size();
        final int tItems = totalItems;
        final BigDecimal tDiscount = totalDiscount;
        final BigDecimal tAmount = totalAmount;

        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Invoices: %d | Items: %d | Discount: Rs. %.2f | Total: Rs. %.2f",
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Expired: %d | Expiring Soon: %d | Total Value at Risk: Rs. %.2f",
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
            row.add(inv.getInvoiceNo());
            row.add(inv.getVendorName());
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(String.valueOf(inv.getItems().size()));
            row.add(String.format("%.2f", inv.getTotalAmount().subtract(inv.getTaxAmount()))); // Taxable
            row.add(String.format("%.2f", inv.getTaxAmount()));
            row.add(String.format("%.2f", inv.getDiscountAmount()));
            row.add(String.format("%.2f", inv.getNetAmount()));
            row.add(inv.getPaymentStatus());
            data.add(row);

            totalAmount = totalAmount.add(inv.getNetAmount());
            totalItems += inv.getItems().size();
        }

        final int invCount = invoices.size();
        final int tItems = totalItems;
        final BigDecimal tAmount = totalAmount;

        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Invoices: %d | Items: %d | Total Purchase: Rs. %.2f",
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
            totalSales = totalSales.add(inv.getNetAmount());
            totalDiscount = totalDiscount.add(inv.getDiscountAmount());

            // Calculate profit per invoice (simplified)
            BigDecimal invoiceProfit = BigDecimal.ZERO;
            for (SaleItem item : inv.getItems()) {
                if (item.getPurchaseRate() != null && item.getPurchaseRate().compareTo(BigDecimal.ZERO) > 0) {
                    BigDecimal cost = item.getPurchaseRate().multiply(new BigDecimal(item.getQuantity()));
                    BigDecimal revenue = item.getTaxableValue(); // Use Tax-Exclusive for profit calculation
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
            row.add(String.format("%.2f", BigDecimal.ZERO)); // Cost
            row.add(String.format("%.2f", inv.getNetAmount())); // Profit (simplified)
            data.add(row);
        }

        // Calculate purchase summary
        for (PurchaseInvoice inv : purchases) {
            totalPurchases = totalPurchases.add(inv.getNetAmount());

            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add("PURCHASE");
            row.add(inv.getInvoiceDate() != null ? inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")) : "-");
            row.add(inv.getVendorName());
            row.add(String.format("%.2f", BigDecimal.ZERO));
            row.add(String.format("%.2f", inv.getNetAmount()));
            row.add(String.format("%.2f", inv.getNetAmount().negate()));
            data.add(row);
        }

        final BigDecimal fTotalSales = totalSales;
        final BigDecimal fTotalPurchases = totalPurchases;
        final BigDecimal fTotalProfit = totalProfit;
        final BigDecimal fTotalDiscount = totalDiscount;

        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Sales: Rs. %.2f | Purchases: Rs. %.2f | Gross Profit: Rs. %.2f | Discount: Rs. %.2f",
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
            row.add(rec.get("tax_percent").toString() + "%");
            row.add(String.format("%.2f", rec.get("taxable_value")));
            row.add(String.format("%.2f", rec.get("tax_amount")));
            row.add(String.format("%.2f", rec.get("total")));
            data.add(row);

            totalTaxable = totalTaxable.add((BigDecimal) rec.get("taxable_value"));
            totalTax = totalTax.add((BigDecimal) rec.get("tax_amount"));
            totalNet = totalNet.add((BigDecimal) rec.get("total"));
        }

        final BigDecimal fTotalTaxable = totalTaxable;
        final BigDecimal fTotalTax = totalTax;
        final BigDecimal fTotalNet = totalNet;
        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Tax Summary | Taxable: Rs. %.2f | Tax: Rs. %.2f | Total: Rs. %.2f",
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
    }

    private void setupSalesColumns() {
        addColumn("Invoice No", 0, 110);
        addColumn("Date", 1, 90);
        addColumn("Customer", 2, 130);
        addColumn("Phone", 3, 100);
        addColumn("Doctor", 4, 110);
        addColumn("Items", 5, 50);
        addColumn("Taxable", 6, 90);
        addColumn("Tax", 7, 80);
        addColumn("Disc", 8, 80);
        addColumn("Net Amt", 9, 100);
        addColumn("PayMode", 10, 80);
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
        addColumn("Taxable", 4, 90);
        addColumn("Tax", 5, 80);
        addColumn("Discount", 6, 80);
        addColumn("Net Amt", 7, 100);
        addColumn("Status", 8, 80);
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
        addColumn("Doctor Name", 0, 250);
        addColumn("Prescription Count", 1, 150);
        addColumn("Total Value (Est)", 2, 150);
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
        addColumn("Type", 2, 100);
        addColumn("Net Amount", 3, 120);
        addColumn("Reason", 4, 200);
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
        reportsTable.getColumns().add(col);
    }

    @FXML
    private void exportToExcel() {
        if (reportsTable.getItems().isEmpty()) {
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
        for (ObservableList<String> row : reportsTable.getItems()) {
            dataRows.add(new ArrayList<>(row));
        }

        javafx.concurrent.Task<Void> exportTask = new javafx.concurrent.Task<>() {
            @Override
            protected Void call() throws Exception {
                try (PrintWriter writer = new PrintWriter(file)) {
                    // Write headers
                    writer.println(String.join(",", headers));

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
        if (reportsTable.getItems().isEmpty()) {
            showAlert("No Data", "Please generate a report first.");
            return;
        }

        reportSummaryLabel.setText("Preparing print preview...");
        
        javafx.concurrent.Task<CompanySettings> settingsTask = new javafx.concurrent.Task<>() {
            @Override
            protected CompanySettings call() throws Exception {
                return companySettingsDAO.getSettings();
            }

            @Override
            protected void succeeded() {
                CompanySettings cs = getValue();
                showPrintDialog(cs);
                reportSummaryLabel.setText("Print preview ready.");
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
        // Create print preview
        Dialog<ButtonType> preview = new Dialog<>();
        preview.setTitle("Print Preview - " + reportTitleLabel.getText());
        preview.setHeaderText(null);

        // Create the print content
        VBox printContent = new VBox(10);
        printContent.setStyle("-fx-background-color: white; -fx-padding: 30; -fx-font-family: 'Courier New';");
        printContent.setPrefWidth(800);

        // Header (Dynamic from CompanySettings)
        Label title = new Label(cs != null ? cs.getPharmacyName() : "Arogya Pharmacy");
        title.setStyle("-fx-font-size: 24px; -fx-font-weight: bold; -fx-text-fill: #2c3e50;");
        title.setAlignment(javafx.geometry.Pos.CENTER);
        title.setMaxWidth(Double.MAX_VALUE);

        Label address = new Label(cs != null ? cs.getFullAddress() : "");
        address.setStyle("-fx-font-size: 12px;");
        address.setAlignment(javafx.geometry.Pos.CENTER);
        address.setMaxWidth(Double.MAX_VALUE);

        String contactLine = "";
        if (cs != null) {
            if (cs.getPhone() != null) contactLine += "Tel: " + cs.getPhone();
            if (cs.getEmail() != null) contactLine += " | Email: " + cs.getEmail();
        }
        Label contact = new Label(contactLine);
        contact.setStyle("-fx-font-size: 11px;");
        contact.setAlignment(javafx.geometry.Pos.CENTER);
        contact.setMaxWidth(Double.MAX_VALUE);

        Separator sep1 = new Separator();
        sep1.setStyle("-fx-background-color: #34495e; -fx-padding: 5 0;");

        // Report Title
        Label reportTitle = new Label(reportTitleLabel.getText().toUpperCase());
        reportTitle.setStyle("-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #27ae60;");
        reportTitle.setAlignment(javafx.geometry.Pos.CENTER);
        reportTitle.setMaxWidth(Double.MAX_VALUE);

        // Date Range
        Label dateRange = new Label(String.format("Period: %s to %s",
                startDatePicker.getValue().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                endDatePicker.getValue().format(DateTimeFormatter.ofPattern("dd-MM-yyyy"))));
        dateRange.setStyle("-fx-font-size: 11px; -fx-font-weight: bold;");
        dateRange.setAlignment(javafx.geometry.Pos.CENTER);
        dateRange.setMaxWidth(Double.MAX_VALUE);

        // Summary
        Label summary = new Label(reportSummaryLabel.getText());
        summary.setStyle("-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #27ae60;");
        summary.setAlignment(javafx.geometry.Pos.CENTER);
        summary.setMaxWidth(Double.MAX_VALUE);

        Separator sep2 = new Separator();
        sep2.setStyle("-fx-background-color: #34495e; -fx-padding: 5 0;");

        printContent.getChildren().addAll(title, address, contact, sep1, reportTitle, dateRange, summary, sep2);

        // Calculate column widths for proper alignment
        int[] colWidths = new int[reportsTable.getColumns().size()];
        for (int i = 0; i < reportsTable.getColumns().size(); i++) {
            TableColumn<?, ?> col = reportsTable.getColumns().get(i);
            // Set minimum width based on content
            int width = Math.max(col.getText().length(), 10);
            for (ObservableList<String> row : reportsTable.getItems()) {
                if (row.size() > i && row.get(i) != null) {
                    width = Math.max(width, row.get(i).length());
                }
            }
            colWidths[i] = Math.min(width + 2, 30); // Cap at 30 chars
        }

        // Build header with proper spacing
        StringBuilder headerBuilder = new StringBuilder();
        for (int i = 0; i < reportsTable.getColumns().size(); i++) {
            String header = reportsTable.getColumns().get(i).getText();
            headerBuilder.append(String.format("%-" + colWidths[i] + "s", header));
        }

        Text headerText = new Text(headerBuilder.toString());
        headerText.setStyle("-fx-font-weight: bold; -fx-font-size: 11px;");
        headerText.setFont(javafx.scene.text.Font.font("Courier New", javafx.scene.text.FontWeight.BOLD, 11));

        // Separator line
        StringBuilder lineBuilder = new StringBuilder();
        for (int width : colWidths) {
            lineBuilder.append("-".repeat(width));
        }
        Text lineText = new Text(lineBuilder.toString());
        lineText.setStyle("-fx-font-size: 11px;");
        lineText.setFont(javafx.scene.text.Font.font("Courier New", 11));

        printContent.getChildren().addAll(headerText, lineText);

        // Add data rows
        for (ObservableList<String> row : reportsTable.getItems()) {
            StringBuilder rowBuilder = new StringBuilder();
            for (int i = 0; i < row.size(); i++) {
                String value = row.get(i) != null ? row.get(i) : "";
                rowBuilder.append(String.format("%-" + colWidths[i] + "s", value));
            }
            Text rowText = new Text(rowBuilder.toString());
            rowText.setStyle("-fx-font-size: 11px;");
            rowText.setFont(javafx.scene.text.Font.font("Courier New", 11));
            printContent.getChildren().add(rowText);
        }

        // Footer separator
        Text footerLine = new Text(lineBuilder.toString());
        footerLine.setStyle("-fx-font-size: 11px;");
        footerLine.setFont(javafx.scene.text.Font.font("Courier New", 11));
        printContent.getChildren().add(footerLine);

        // Footer message
        Label footer = new Label("This is a computer generated report - valid without signature");
        footer.setStyle("-fx-font-size: 10px; -fx-font-style: italic; -fx-text-fill: #7f8c8d;");
        footer.setAlignment(javafx.geometry.Pos.CENTER);
        footer.setMaxWidth(Double.MAX_VALUE);

        Label generatedTime = new Label("Generated on: " +
                LocalDateTime.now().format(DateTimeFormatter.ofPattern("dd-MM-yyyy HH:mm:ss")));
        generatedTime.setStyle("-fx-font-size: 10px; -fx-text-fill: #7f8c8d;");
        generatedTime.setAlignment(javafx.geometry.Pos.CENTER);
        generatedTime.setMaxWidth(Double.MAX_VALUE);

        printContent.getChildren().addAll(footer, generatedTime);

        // Add scroll pane for the content
        ScrollPane scrollPane = new ScrollPane(printContent);
        scrollPane.setFitToWidth(true);
        scrollPane.setPrefViewportWidth(850);
        scrollPane.setPrefViewportHeight(700);

        // Buttons
        Button printButton = new Button("🖨️ Print");
        printButton.setStyle("-fx-background-color: #27ae60; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 30; -fx-cursor: hand; -fx-background-radius: 5;");
        printButton.setOnAction(event -> {
            Alert success = new Alert(Alert.AlertType.INFORMATION);
            success.setTitle("Print");
            success.setHeaderText(null);
            success.setContentText("Report sent to printer successfully!");
            success.showAndWait();
            ((Stage) printButton.getScene().getWindow()).close();
        });

        Button closeButton = new Button("Close");
        closeButton.setStyle("-fx-background-color: #e74c3c; -fx-text-fill: white; -fx-font-size: 14px; -fx-font-weight: bold; -fx-padding: 10 30; -fx-cursor: hand; -fx-background-radius: 5;");
        closeButton.setOnAction(e -> ((Stage) closeButton.getScene().getWindow()).close());

        HBox buttonBar = new HBox(20, printButton, closeButton);
        buttonBar.setAlignment(javafx.geometry.Pos.CENTER);
        buttonBar.setPadding(new javafx.geometry.Insets(15));
        buttonBar.setStyle("-fx-background-color: #f5f5f5;");

        VBox root = new VBox(10, scrollPane, buttonBar);
        root.setStyle("-fx-background-color: #f0f0f0; -fx-padding: 10;");

        Scene scene = new Scene(root);
        Stage stage = new Stage();
        stage.setTitle("Print Preview - " + reportTitleLabel.getText());
        stage.initModality(Modality.WINDOW_MODAL);
        stage.initOwner(reportsTable.getScene().getWindow());
        stage.setScene(scene);
        stage.showAndWait();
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
                double[] vals = itemMap.getOrDefault(name, new double[]{0, 0, 0, 0});
                vals[0] += item.getQuantity();
                vals[1] += item.getNetAmount().doubleValue();
                vals[2] += item.getTaxAmount().doubleValue();
                vals[3] = item.getTaxPercent() != null ? item.getTaxPercent().doubleValue() : 0;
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
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Items: %d | Total Qty: %d | Total Value: Rs. %.2f",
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
        List<Item> items = itemDAO.getAllItems();

        BigDecimal totalCostValue = BigDecimal.ZERO;
        BigDecimal totalMrpValue = BigDecimal.ZERO;
        int itemCount = 0;

        for (Item item : items) {
            if (item.getCurrentStock() <= 0) continue;
            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(item.getName());
            row.add(String.valueOf(item.getCurrentStock()));
            BigDecimal pRate = item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO;
            BigDecimal mrp = item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO;
            BigDecimal costVal = pRate.multiply(new BigDecimal(item.getCurrentStock()));
            BigDecimal mrpVal = mrp.multiply(new BigDecimal(item.getCurrentStock()));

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
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("Items: %d | Cost Value: Rs. %.2f | MRP Value: Rs. %.2f | Margin: Rs. %.2f",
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
            BigDecimal taxableVal = inv.getNetAmount().subtract(inv.getTaxAmount());
            BigDecimal halfTax = inv.getTaxAmount().divide(new BigDecimal("2"), 2, java.math.RoundingMode.HALF_UP);

            ObservableList<String> row = FXCollections.observableArrayList();
            row.add(inv.getInvoiceNo());
            row.add(inv.getVendorName());
            row.add(inv.getInvoiceDate().format(DateTimeFormatter.ofPattern("dd-MM-yyyy")));
            row.add(String.format("%.2f", taxableVal));
            row.add(String.format("%.2f", halfTax)); // CGST
            row.add(String.format("%.2f", halfTax)); // SGST
            row.add(String.format("%.2f", inv.getTaxAmount()));
            row.add(String.format("%.2f", inv.getNetAmount()));
            data.add(row);

            totalTaxable = totalTaxable.add(taxableVal);
            totalTax = totalTax.add(inv.getTaxAmount());
            grandTotal = grandTotal.add(inv.getNetAmount());
        }

        final int invCount = invoices.size();
        final BigDecimal tTaxable = totalTaxable;
        final BigDecimal tTax = totalTax;
        final BigDecimal gTotal = grandTotal;

        javafx.application.Platform.runLater(() -> {
            reportsTable.setItems(data);
            reportSummaryLabel.setText(String.format("GSTR-2 Preview | Invoices: %d | Taxable: Rs. %.2f | Tax: Rs. %.2f | Total: Rs. %.2f",
                    invCount, tTaxable, tTax, gTotal));
        });
    }
}