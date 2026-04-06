package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.AppExecutor;
import javafx.collections.ObservableList;
import javafx.scene.control.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.testfx.util.WaitForAsyncUtils;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

public class ReportsControllerTest extends BaseControllerTest {

    @Mock private SaleDAO saleDAO;
    @Mock private PurchaseDAO purchaseDAO;
    @Mock private ItemDAO itemDAO;
    @Mock private AnalyticsDAO analyticsDAO;
    @Mock private TaxReportDAO taxReportDAO;
    @Mock private ExtendedReportDAO extendedReportDAO;
    @Mock private CompanySettingsDAO companySettingsDAO;

    @InjectMocks
    private ReportsController reportsController;

    private DatePicker startDatePicker;
    private DatePicker endDatePicker;
    private TableView<ObservableList<String>> reportsTable;
    private Label reportTitleLabel;
    private Label reportSummaryLabel;
    private ToggleButton btnGst;
    private ToggleButton btnSales;
    private ToggleButton btnDayBook;
    private ToggleButton btnItemWise;
    private ToggleButton btnStockValue;
    private ToggleButton btnGstr2;
    private ComboBox<String> extendedReportSelector;

    @BeforeEach
    public void setup() throws Exception {
        AppExecutor.setTestExecutor(Runnable::run);

        // Create controller and inject mocks BEFORE loading FXML
        reportsController = new ReportsController();
        injectMock("saleDAO", saleDAO);
        injectMock("purchaseDAO", purchaseDAO);
        injectMock("itemDAO", itemDAO);
        injectMock("analyticsDAO", analyticsDAO);
        injectMock("taxReportDAO", taxReportDAO);
        injectMock("extendedReportDAO", extendedReportDAO);
        injectMock("companySettingsDAO", companySettingsDAO);

        // Load FXML with the pre-configured controller
        loadFXML("/fxml/reports.fxml", reportsController);

        startDatePicker = find("startDatePicker");
        endDatePicker = find("endDatePicker");
        reportsTable = find("reportsTable");
        reportTitleLabel = find("reportTitleLabel");
        reportSummaryLabel = find("toolbarReportSummaryLabel");
        btnGst = find("btnGst");
        btnSales = find("btnSales");
        btnDayBook = find("btnDayBook");
        btnItemWise = find("btnItemWise");
        btnStockValue = find("btnStockValue");
        btnGstr2 = find("btnGstr2");
        extendedReportSelector = find("extendedReportSelector");
    }

    private void generateAndAwait() {
        interact(reportsController::generateReport);
        try {
            WaitForAsyncUtils.waitFor(5, TimeUnit.SECONDS, () ->
                    reportSummaryLabel.getText() != null && !reportSummaryLabel.getText().contains("Generating report"));
        } catch (TimeoutException e) {
            fail("Timed out waiting for report generation to finish", e);
        }
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void selectReport(ToggleButton button) {
        interact(() -> {
            button.setSelected(true);
            reportsController.switchReportView();
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void setDateRange(LocalDate startDate, LocalDate endDate) {
        interact(() -> {
            startDatePicker.setValue(startDate);
            endDatePicker.setValue(endDate);
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void injectMock(String fieldName, Object mock) throws Exception {
        Field field = ReportsController.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(reportsController, mock);
    }

    @Test
    public void testDayBookReportGeneration() {
        SaleInvoice inv = new SaleInvoice();
        inv.setInvoiceNo("INV-001");
        inv.setInvoiceDate(LocalDateTime.now());
        inv.setNetAmount(new BigDecimal("500.00"));
        inv.setPaymentMode("Cash");
        inv.setTaxAmount(new BigDecimal("50.00"));

        Map<String, BigDecimal> totals = new HashMap<>();
        totals.put("total_cash", new BigDecimal("500.00"));
        totals.put("total_card", BigDecimal.ZERO);
        totals.put("total_upi", BigDecimal.ZERO);
        totals.put("total_credit", BigDecimal.ZERO);
        totals.put("total_net", new BigDecimal("500.00"));

        when(saleDAO.getInvoiceCount(any(), any(), any())).thenReturn(1);
        when(saleDAO.getInvoiceTotals(any(), any(), any())).thenReturn(totals);
        when(saleDAO.getInvoicesPage(any(), any(), any(), anyInt(), anyInt())).thenReturn(Arrays.asList(inv));

        setDateRange(LocalDate.now(), LocalDate.now());

        selectReport(btnDayBook);
        generateAndAwait();

        assertEquals(1, reportsTable.getItems().size());
        assertEquals("INV-001", reportsTable.getItems().get(0).get(0));
        assertTrue(reportSummaryLabel.getText().contains("Total: Rs. 500.00"));
    }

    @Test
    public void testSalesReportGeneration() {
        SaleInvoice inv = new SaleInvoice();
        inv.setInvoiceNo("S-001");
        inv.setCustomerName("Test Customer");
        inv.setNetAmount(new BigDecimal("1000.00"));
        inv.setDiscountAmount(new BigDecimal("100.00"));
        inv.setItems(new ArrayList<>()); // Required for items.size()
        inv.setPaymentMode("UPI");

        Map<String, BigDecimal> totals = new HashMap<>();
        totals.put("total_cash", BigDecimal.ZERO);
        totals.put("total_card", BigDecimal.ZERO);
        totals.put("total_upi", new BigDecimal("1000.00"));
        totals.put("total_credit", BigDecimal.ZERO);
        totals.put("total_net", new BigDecimal("1000.00"));

        when(saleDAO.getInvoiceCount(any(), any(), any())).thenReturn(1);
        when(saleDAO.getInvoiceTotals(any(), any(), any())).thenReturn(totals);
        when(saleDAO.getInvoicesPage(any(), any(), any(), anyInt(), anyInt())).thenReturn(Arrays.asList(inv));

        selectReport(btnSales);
        generateAndAwait();

        assertEquals(1, reportsTable.getItems().size());
        assertEquals("S-001", reportsTable.getItems().get(0).get(0));
        assertTrue(reportTitleLabel.getText().contains("Sales Register"));
        assertTrue(reportSummaryLabel.getText().contains("Total: Rs. 1000.00"));
    }

    @Test
    public void testGstReportGeneration() {
        Map<String, Object> record = new HashMap<>();
        record.put("invoice_no", "GST-001");
        record.put("invoice_date", LocalDateTime.now());
        record.put("gstin", "27AAAAA0000A1Z5");
        record.put("taxable_value", new BigDecimal("100.00"));
        record.put("rate", new BigDecimal("18.0"));
        record.put("cgst", new BigDecimal("9.00"));
        record.put("sgst", new BigDecimal("9.00"));
        record.put("total_tax", new BigDecimal("18.00"));

        when(taxReportDAO.getGSTR1ReportCount(any(), any())).thenReturn(1);
        when(taxReportDAO.getGSTR1ReportPage(any(), any(), anyInt(), anyInt())).thenReturn(List.of(record));

        selectReport(btnGst);
        generateAndAwait();

        assertEquals(1, reportsTable.getItems().size());
        assertEquals("GST-001", reportsTable.getItems().get(0).get(0));
        assertTrue(reportSummaryLabel.getText().contains("GSTR-1 Report | Records: 1"));
    }

    @Test
    public void testItemWiseSalesReportGeneration() {
        Map<String, Object> item = new HashMap<>();
        item.put("item_name", "Paracetamol");
        item.put("total_qty", new BigDecimal("20"));
        item.put("avg_rate", new BigDecimal("10.00"));
        item.put("total_net", new BigDecimal("200.00"));
        item.put("tax_percent", new BigDecimal("12"));
        item.put("total_tax", new BigDecimal("24.00"));

        when(saleDAO.getItemWiseSalesSummary(any(), any())).thenReturn(List.of(item));

        selectReport(btnItemWise);
        generateAndAwait();

        assertTrue(reportSummaryLabel.getText().contains("Total Qty: 20"));
        assertTrue(reportSummaryLabel.getText().contains("Total Value: Rs. 200.00"));
    }

    @Test
    public void testStockValueReportGeneration() {
        Item item = new Item();
        item.setName("Aspirin");
        item.setCurrentStock(100);
        item.setPurchaseRate(new BigDecimal("2.50"));
        item.setMrp(new BigDecimal("5.00"));

        when(itemDAO.getItemsForStockValuation()).thenReturn(List.of(item));

        selectReport(btnStockValue);
        generateAndAwait();

        // 100 * 2.50 = 250 (Cost), 100 * 5.00 = 500 (MRP)
        assertTrue(reportSummaryLabel.getText().contains("Cost Value: Rs. 250.00"));
        assertTrue(reportSummaryLabel.getText().contains("MRP Value: Rs. 500.00"));
    }

    @Test
    public void testGstr2ReportGeneration() {
        PurchaseInvoice inv = new PurchaseInvoice();
        inv.setInvoiceNo("PIT-999");
        inv.setVendorName("Sun Pharma");
        inv.setInvoiceDate(LocalDate.now());
        inv.setTotalAmount(new BigDecimal("1120.00")); // Ensure totalAmount is set
        inv.setNetAmount(new BigDecimal("1120.00"));
        inv.setTaxAmount(new BigDecimal("120.00"));

        when(purchaseDAO.getInvoicesByDateRange(any(), any())).thenReturn(List.of(inv));

        selectReport(btnGstr2);
        generateAndAwait();

        // Taxable: 1120 - 120 = 1000
        assertTrue(reportSummaryLabel.getText().contains("Taxable: Rs. 1000.00"));
        assertTrue(reportSummaryLabel.getText().contains("Tax: Rs. 120.00"));
    }

    @Test
    public void testExtendedSalesSummaryReportGeneration() {
        Map<String, Object> row = new HashMap<>();
        row.put("report_date", LocalDate.of(2026, 3, 1));
        row.put("invoice_count", 5);
        row.put("gross_amount", new BigDecimal("5000.00"));
        row.put("discount_amount", new BigDecimal("250.00"));
        row.put("taxable_amount", new BigDecimal("4750.00"));
        row.put("tax_amount", new BigDecimal("855.00"));
        row.put("net_amount", new BigDecimal("5605.00"));

        when(extendedReportDAO.getSalesSummary(any(), any())).thenReturn(List.of(row));

        interact(() -> extendedReportSelector.setValue("Sales Summary"));
        WaitForAsyncUtils.waitForFxEvents();
        setDateRange(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        generateAndAwait();

        assertEquals("01-03-2026", reportsTable.getItems().get(0).get(0));
        assertEquals("5", reportsTable.getItems().get(0).get(1));
        assertTrue(reportTitleLabel.getText().contains("Sales Summary"));
        assertTrue(reportSummaryLabel.getText().contains("Rows: 1"));
    }

    @Test
    public void testExtendedVendorwiseStockReportGeneration() {
        Map<String, Object> row = new HashMap<>();
        row.put("vendor_name", "Acme Pharma");
        row.put("item_name", "Paracetamol");
        row.put("batch_no", "B-21");
        row.put("expiry_date", LocalDate.of(2026, 12, 31));
        row.put("stock_qty", new BigDecimal("48"));
        row.put("purchase_rate", new BigDecimal("8.50"));
        row.put("mrp", new BigDecimal("12.00"));
        row.put("cost_value", new BigDecimal("408.00"));
        row.put("mrp_value", new BigDecimal("576.00"));

        when(extendedReportDAO.getVendorwiseStock()).thenReturn(List.of(row));

        interact(() -> extendedReportSelector.setValue("Vendorwise Stock"));
        WaitForAsyncUtils.waitForFxEvents();
        generateAndAwait();

        assertEquals("Acme Pharma", reportsTable.getItems().get(0).get(0));
        assertEquals("Paracetamol", reportsTable.getItems().get(0).get(1));
        assertTrue(reportTitleLabel.getText().contains("Vendorwise Stock"));
        assertTrue(reportSummaryLabel.getText().contains("Rows: 1"));
    }
}
