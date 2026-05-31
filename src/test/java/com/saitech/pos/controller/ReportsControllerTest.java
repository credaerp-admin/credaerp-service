package com.saitech.pos.controller;

import com.saitech.pos.dao.CompanySettingsDAO;
import com.saitech.pos.dao.ExtendedReportDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.util.AppExecutor;
import javafx.collections.ObservableList;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.testfx.util.WaitForAsyncUtils;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

public class ReportsControllerTest extends BaseControllerTest {

    @Mock private SaleDAO saleDAO;
    @Mock private PurchaseDAO purchaseDAO;
    @Mock private TaxReportDAO taxReportDAO;
    @Mock private ExtendedReportDAO extendedReportDAO;
    @Mock private CompanySettingsDAO companySettingsDAO;

    @InjectMocks
    private ReportsController reportsController;

    private ComboBox<String> categorySelector;
    private ComboBox<Object> reportSelector;
    private DatePicker startDatePicker;
    private DatePicker endDatePicker;
    private TextField searchField;
    private TableView<ObservableList<String>> reportsTable;
    private Label activeReportValueLabel;
    private Label reportSummaryLabel;

    @org.junit.jupiter.api.AfterEach
    public void teardownReports() {
        AppExecutor.setTestExecutor(null);
    }

    @BeforeEach
    public void setup() throws Exception {
        AppExecutor.setTestExecutor(Runnable::run);

        reportsController = new ReportsController();
        loadFXML("/fxml/reports.fxml", reportsController);

        // ReportsController delegates ALL data access to an internal ReportGenerationService
        // which creates its own DAO instances. We must inject mocks into the service directly,
        // not just into the controller's own (unused) DAO fields.
        injectIntoService("saleDAO", saleDAO);
        injectIntoService("purchaseDAO", purchaseDAO);
        injectIntoService("taxReportDAO", taxReportDAO);
        injectIntoService("extendedReportDAO", extendedReportDAO);
        injectIntoService("companySettingsDAO", companySettingsDAO);

        categorySelector = find("categorySelector");
        reportSelector = find("reportSelector");
        startDatePicker = find("startDatePicker");
        endDatePicker = find("endDatePicker");
        searchField = find("searchField");
        reportsTable = find("reportsTable");
        activeReportValueLabel = find("activeReportValueLabel");
        reportSummaryLabel = find("reportSummaryLabel");
    }

    /** Injects a mock into the field of the same name on the service embedded in the controller. */
    private void injectIntoService(String fieldName, Object mock) throws Exception {
        // Get the reportGenerationService field from the controller
        Field serviceField = ReportsController.class.getDeclaredField("reportGenerationService");
        serviceField.setAccessible(true);
        Object service = serviceField.get(reportsController);
        // Inject mock into the service's DAO field
        Field daoField = service.getClass().getDeclaredField(fieldName);
        daoField.setAccessible(true);
        daoField.set(service, mock);
    }

    private void injectMock(String fieldName, Object mock) throws Exception {
        Field field = ReportsController.class.getDeclaredField(fieldName);
        field.setAccessible(true);
        field.set(reportsController, mock);
    }

    private void setDateRange(LocalDate startDate, LocalDate endDate) {
        interact(() -> {
            startDatePicker.setValue(startDate);
            endDatePicker.setValue(endDate);
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void selectReport(String category, String title) {
        interact(() -> {
            categorySelector.setValue(category);
            Object report = reportSelector.getItems().stream()
                    .filter(item -> item.toString().equals(title))
                    .findFirst()
                    .orElseThrow(() -> new AssertionError("Report not found: " + title));
            reportSelector.setValue(report);
        });
        WaitForAsyncUtils.waitForFxEvents();
    }

    private void generateAndAwaitRows(int expectedRows) {
        interact(reportsController::generateReport);
        // The report pipeline chains multiple nested Platform.runLater rounds:
        //   1) updateReportData → masterData/filteredData.setAll()
        //   2) Task.succeeded() (JavaFX Task state machine uses Platform.runLater internally)
        //   3) succeeded() → Platform.runLater(renderCurrentPage)
        //   4) For paginated reports: renderCurrentPage → loadReportPageFromServer → 2nd task
        //      → 2nd task's succeeded() → currentData.setAll()
        // Pump the FX event queue repeatedly to flush all nested runLater layers.
        for (int i = 0; i < 8; i++) {
            WaitForAsyncUtils.waitForFxEvents();
        }
        try {
            WaitForAsyncUtils.waitFor(10, TimeUnit.SECONDS, () ->
                    reportsTable.getItems() != null && reportsTable.getItems().size() >= expectedRows);
        } catch (TimeoutException e) {
            // One final pump in case there's a late runLater still in flight
            WaitForAsyncUtils.waitForFxEvents();
            fail("Timed out waiting for report rows (got "
                    + (reportsTable.getItems() == null ? "null" : reportsTable.getItems().size())
                    + ", expected >= " + expectedRows + ")", e);
        }
        WaitForAsyncUtils.waitForFxEvents();
    }

    @Test
    public void testReportCatalogIncludesRestoredExtendedReports() {
        interact(() -> categorySelector.setValue("Inventory"));
        WaitForAsyncUtils.waitForFxEvents();

        assertTrue(reportSelector.getItems().stream().anyMatch(item -> item.toString().equals("Vendorwise Stock")));
        assertTrue(reportSelector.getItems().stream().anyMatch(item -> item.toString().equals("Groupwise Stock Value")));

        interact(() -> categorySelector.setValue("Procurement"));
        WaitForAsyncUtils.waitForFxEvents();

        assertTrue(reportSelector.getItems().stream().anyMatch(item -> item.toString().equals("Vendor Ledger")));
        assertTrue(reportSelector.getItems().stream().anyMatch(item -> item.toString().equals("Item Wise Purchase")));
    }

    @Test
    public void testDayBookReportGeneration() {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-001");
        invoice.setInvoiceDate(LocalDateTime.of(2026, 4, 1, 10, 30));
        invoice.setCustomerName("Walk-in");
        invoice.setPaymentMode("Cash");
        invoice.setTaxAmount(new BigDecimal("50.00"));
        invoice.setNetAmount(new BigDecimal("500.00"));

        Map<String, BigDecimal> totals = new HashMap<>();
        totals.put("total_net", new BigDecimal("500.00"));

        when(saleDAO.getInvoiceCount(any(), any(), any())).thenReturn(1);
        when(saleDAO.getInvoicesPage(any(), any(), any(), anyInt(), anyInt())).thenReturn(List.of(invoice));

        setDateRange(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 1));
        selectReport("Sale", "Day Book");
        generateAndAwaitRows(1);

        assertEquals("INV-001", reportsTable.getItems().get(0).get(0));
        assertEquals("Day Book", activeReportValueLabel.getText());
        assertTrue(reportSummaryLabel.getText().contains("Records: 1"));
    }

    @Test
    public void testPaginatedReportsShowTenRowsPerPage() {
        List<SaleInvoice> firstPage = java.util.stream.IntStream.rangeClosed(1, 10)
                .mapToObj(index -> {
                    SaleInvoice invoice = new SaleInvoice();
                    invoice.setInvoiceNo("INV-" + index);
                    invoice.setInvoiceDate(LocalDateTime.of(2026, 4, 1, 9, 0).plusMinutes(index));
                    invoice.setCustomerName("Customer " + index);
                    invoice.setPaymentMode("Cash");
                    invoice.setTaxAmount(new BigDecimal("5.00"));
                    invoice.setNetAmount(new BigDecimal("50.00"));
                    return invoice;
                })
                .toList();

        Map<String, BigDecimal> totals = new HashMap<>();
        totals.put("total_net", new BigDecimal("550.00"));

        when(saleDAO.getInvoiceCount(any(), any(), any())).thenReturn(11);
        when(saleDAO.getInvoicesPage(any(), any(), any(), anyInt(), anyInt())).thenReturn(firstPage);

        setDateRange(LocalDate.of(2026, 4, 1), LocalDate.of(2026, 4, 1));
        selectReport("Sale", "Day Book");
        generateAndAwaitRows(10);

        assertEquals(10, reportsTable.getItems().size());
        assertTrue(reportSummaryLabel.getText().contains("Records: 11"));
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

        selectReport("Inventory", "Vendorwise Stock");
        generateAndAwaitRows(1);

        assertEquals("Acme Pharma", reportsTable.getItems().get(0).get(0));
        assertEquals("Paracetamol", reportsTable.getItems().get(0).get(1));
        assertEquals("Vendorwise Stock", activeReportValueLabel.getText());
        assertTrue(reportSummaryLabel.getText().contains("Records: 1"));
    }

    @Test
    public void testSearchFilterAppliesToExtendedReportResults() {
        Map<String, Object> first = new HashMap<>();
        first.put("report_date", LocalDate.of(2026, 3, 1));
        first.put("invoice_count", 2);
        first.put("gross_amount", new BigDecimal("2000.00"));
        first.put("discount_amount", new BigDecimal("100.00"));
        first.put("taxable_amount", new BigDecimal("1900.00"));
        first.put("tax_amount", new BigDecimal("342.00"));
        first.put("net_amount", new BigDecimal("2242.00"));

        Map<String, Object> second = new HashMap<>(first);
        second.put("report_date", LocalDate.of(2026, 3, 2));

        when(extendedReportDAO.getSalesSummary(any(), any())).thenReturn(List.of(first, second));

        setDateRange(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        selectReport("Sale", "Sales Summary");
        generateAndAwaitRows(2);

        interact(() -> searchField.setText("02-03-2026"));
        WaitForAsyncUtils.waitForFxEvents();

        assertEquals(1, reportsTable.getItems().size());
        assertEquals("02-03-2026", reportsTable.getItems().get(0).get(0));
    }
}
