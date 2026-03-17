package com.saitech.pos.controller;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import javafx.collections.ObservableList;
import javafx.scene.control.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.testfx.api.FxToolkit;

import java.lang.reflect.Field;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

public class ReportsControllerTest extends BaseControllerTest {

    @Mock private SaleDAO saleDAO;
    @Mock private PurchaseDAO purchaseDAO;
    @Mock private ItemDAO itemDAO;
    @Mock private AnalyticsDAO analyticsDAO;
    @Mock private TaxReportDAO taxReportDAO;
    @Mock private DashboardDAO dashboardDAO;
    @Mock private CompanySettingsDAO companySettingsDAO;

    @InjectMocks
    private ReportsController reportsController;

    private DatePicker startDatePicker;
    private DatePicker endDatePicker;
    private TableView<ObservableList<String>> reportsTable;
    private Label reportTitleLabel;
    private Label reportSummaryLabel;
    private ToggleButton btnSales;
    private ToggleButton btnDayBook;
    private ToggleButton btnItemWise;
    private ToggleButton btnStockValue;
    private ToggleButton btnGstr2;

    @BeforeEach
    public void setup() throws Exception {
        reportsController = loadFXML("/fxml/reports.fxml", null);
        
        startDatePicker = (DatePicker) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#startDatePicker");
        endDatePicker = (DatePicker) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#endDatePicker");
        reportsTable = (TableView<ObservableList<String>>) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#reportsTable");
        reportTitleLabel = (Label) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#reportTitleLabel");
        reportSummaryLabel = (Label) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#reportSummaryLabel");
        btnSales = (ToggleButton) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#btnSales");
        btnDayBook = (ToggleButton) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#btnDayBook");
        btnItemWise = (ToggleButton) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#btnItemWise");
        btnStockValue = (ToggleButton) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#btnStockValue");
        btnGstr2 = (ToggleButton) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#btnGstr2");

        // Inject mocks via reflection
        injectMock("saleDAO", saleDAO);
        injectMock("purchaseDAO", purchaseDAO);
        injectMock("itemDAO", itemDAO);
        injectMock("analyticsDAO", analyticsDAO);
        injectMock("taxReportDAO", taxReportDAO);
        injectMock("dashboardDAO", dashboardDAO);
        injectMock("companySettingsDAO", companySettingsDAO);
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

        when(saleDAO.getInvoicesByDateRange(any(), any())).thenReturn(Arrays.asList(inv));

        startDatePicker.setValue(LocalDate.now());
        endDatePicker.setValue(LocalDate.now());
        
        // Ensure DayBook is selected (it's default, but let's be explicit)
        reportsController.switchReportView(); 
        reportsController.generateReport();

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

        when(saleDAO.getInvoicesByDateRange(any(), any())).thenReturn(Arrays.asList(inv));

        btnSales.setSelected(true);
        reportsController.switchReportView();
        reportsController.generateReport();

        assertEquals(1, reportsTable.getItems().size());
        assertEquals("S-001", reportsTable.getItems().get(0).get(0));
        assertTrue(reportTitleLabel.getText().contains("Sales Register"));
        assertTrue(reportSummaryLabel.getText().contains("Total: Rs. 1000.00"));
    }

    @Test
    public void testGstReportGeneration() throws TimeoutException {
        Map<String, Object> record = new HashMap<>();
        record.put("invoice_no", "GST-001");
        record.put("invoice_date", LocalDateTime.now());
        record.put("gstin", "27AAAAA0000A1Z5");
        record.put("taxable_value", new BigDecimal("100.00"));
        record.put("rate", 18.0);
        record.put("cgst", new BigDecimal("9.00"));
        record.put("sgst", new BigDecimal("9.00"));
        record.put("total_tax", new BigDecimal("18.00"));

        when(taxReportDAO.getGSTR1Report(any(), any())).thenReturn(List.of(record));

        ToggleButton btnGst = (ToggleButton) FxToolkit.setupStage(stage -> {}).getScene().getRoot().lookup("#btnGst");
        btnGst.setSelected(true);
        reportsController.switchReportView();
        reportsController.generateReport();

        assertEquals(1, reportsTable.getItems().size());
        assertEquals("GST-001", reportsTable.getItems().get(0).get(0));
        assertTrue(reportSummaryLabel.getText().contains("Total Tax: Rs. 18.00"));
    }

    @Test
    public void testItemWiseSalesReportGeneration() {
        SaleInvoice inv = new SaleInvoice();
        SaleItem item = new SaleItem();
        item.setItemName("Paracetamol");
        item.setQuantity(20);
        item.setNetAmount(new BigDecimal("200.00"));
        item.setTaxAmount(new BigDecimal("24.00"));
        item.setTaxPercent(new BigDecimal("12"));
        inv.setItems(Collections.singletonList(item));

        when(saleDAO.getInvoicesByDateRange(any(), any())).thenReturn(List.of(inv));

        btnItemWise.setSelected(true);
        reportsController.switchReportView();
        reportsController.generateReport();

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

        when(itemDAO.getAllItems()).thenReturn(List.of(item));

        btnStockValue.setSelected(true);
        reportsController.switchReportView();
        reportsController.generateReport();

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
        inv.setNetAmount(new BigDecimal("1120.00"));
        inv.setTaxAmount(new BigDecimal("120.00"));

        when(purchaseDAO.getInvoicesByDateRange(any(), any())).thenReturn(List.of(inv));

        btnGstr2.setSelected(true);
        reportsController.switchReportView();
        reportsController.generateReport();

        // Taxable: 1120 - 120 = 1000
        assertTrue(reportSummaryLabel.getText().contains("Taxable: Rs. 1000.00"));
        assertTrue(reportSummaryLabel.getText().contains("Tax: Rs. 120.00"));
    }
}
