package com.saitech.pos.service;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.model.ReportColumn;
import com.saitech.pos.model.ColumnType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
public class ReportGenerationServiceTest {

    @Mock
    private ItemDAO itemDAO;

    @Mock
    private ExtendedReportDAO extendedReportDAO;

    @Mock
    private AnalyticsDAO analyticsDAO;

    @InjectMocks
    private ReportGenerationService service;

    @Test
    public void testGenerateExpiryReport() {
        ItemBatch batch = new ItemBatch();
        batch.setItemName("Paracetamol");
        batch.setNetContent("10 tabs");
        batch.setBatchNo("BN123");
        batch.setQuantity(50);
        batch.setExpiryDate(LocalDate.now().plusMonths(2));
        batch.setMrp(new BigDecimal("10.00"));

        when(itemDAO.getExpiringSoonBatches(anyInt())).thenReturn(Collections.singletonList(batch));

        ReportGenerationService.ReportResult result = service.generateExpiryReport();

        assertNotNull(result);
        assertEquals(1, result.data.size());
        List<String> row = result.data.get(0);
        assertEquals("Paracetamol", row.get(0));
        assertEquals("50", row.get(3));
        assertEquals("50.00", row.get(5).replace("Rs. ", "").trim());
        assertTrue(row.get(6).equals("WARNING") || row.get(6).equals("EXPIRED"));
    }

    @Test
    public void testGenerateGstr2Report() {
        Map<String, Object> record = new HashMap<>();
        record.put("status", "READY");
        record.put("source", "BOOKS");
        record.put("bucket", "MATCHED");
        record.put("books_invoice_no", "INV-001");
        record.put("supplier_invoice_no", "INV-001");
        record.put("vendor_gstin", "27AAAAA0000A1Z5");
        record.put("vendor_name", "Vendor A");
        record.put("invoice_date", LocalDate.of(2023, 10, 1));
        record.put("pos_state_code", "27");
        record.put("taxable_value", new BigDecimal("1000.00"));
        record.put("tax_amount", new BigDecimal("180.00"));
        record.put("total_amount", new BigDecimal("1180.00"));
        record.put("tax_diff", BigDecimal.ZERO);
        record.put("action_needed", "NONE");

        LocalDate start = LocalDate.of(2023, 10, 1);
        LocalDate end = LocalDate.of(2023, 10, 31);

        when(extendedReportDAO.getPurchaseReconciliationReport(start, end)).thenReturn(Collections.singletonList(record));

        ReportGenerationService.ReportResult result = service.generateGstr2Report(start, end);

        assertNotNull(result);
        assertEquals(1, result.data.size());
        List<String> row = result.data.get(0);
        assertEquals("READY", row.get(0));
        assertEquals("Vendor A", row.get(5));
        assertEquals("Rs. 1,000.00", row.get(8));
    }

    @Test
    public void testMapTaxSummaryToRows_MatchesKeys() {
        List<Map<String, Object>> mockTaxSummary = new ArrayList<>();
        Map<String, Object> row1 = new HashMap<>();
        row1.put("rate", new BigDecimal("12.00"));
        row1.put("taxable_value", new BigDecimal("1000.00"));
        row1.put("total_tax", new BigDecimal("120.00"));
        row1.put("total_value", new BigDecimal("1120.00"));
        mockTaxSummary.add(row1);

        List<List<String>> result = service.mapTaxSummaryToRows(mockTaxSummary);

        assertNotNull(result);
        assertEquals(1, result.size());
        List<String> mappedRow = result.get(0);
        assertEquals("12.00%", mappedRow.get(0));
        assertEquals("Rs. 1,000.00", mappedRow.get(1));
        assertEquals("Rs. 120.00", mappedRow.get(2));
        assertEquals("Rs. 1,120.00", mappedRow.get(3));
    }

    @Test
    public void testBalanceSheetMetadataSetup() {
        com.saitech.pos.model.ExtendedReportMeta meta = new com.saitech.pos.model.ExtendedReportMeta(
                "balanceSheet", "Balance Sheet", null, null, null, null, null, false, null);
        assertEquals("balanceSheet", meta.key());
        assertEquals("Balance Sheet", meta.title());
    }

    @Test
    public void testBrandWiseSalesReportIsLoadedAndMapped() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);
        Map<String, Object> record = new HashMap<>();
        record.put("brand_name", "Acme");
        record.put("total_bills", 3L);
        record.put("total_qty", new BigDecimal("7"));
        record.put("gross_amount", new BigDecimal("1000"));
        record.put("discount_amount", new BigDecimal("50"));
        record.put("total_taxable", new BigDecimal("805"));
        record.put("total_tax", new BigDecimal("145"));
        record.put("total_net", new BigDecimal("950"));
        when(extendedReportDAO.getBrandWiseSales(start, end)).thenReturn(List.of(record));

        ReportGenerationService.ReportResult result = service.generateExtendedReport(
                salesRollupMeta("brandSales"), start, end);

        assertEquals(1, result.data.size());
        assertEquals("Acme", result.data.get(0).get(0));
        org.mockito.Mockito.verify(extendedReportDAO).getBrandWiseSales(start, end);
    }

    @Test
    public void testCategoryWiseSalesReportIsLoadedAndMapped() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);
        Map<String, Object> record = new HashMap<>();
        record.put("category_name", "Allopathic");
        record.put("total_bills", 2L);
        record.put("total_qty", new BigDecimal("4"));
        record.put("gross_amount", new BigDecimal("500"));
        record.put("discount_amount", new BigDecimal("20"));
        record.put("total_taxable", new BigDecimal("407"));
        record.put("total_tax", new BigDecimal("73"));
        record.put("total_net", new BigDecimal("480"));
        when(extendedReportDAO.getCategoryWiseSales(start, end)).thenReturn(List.of(record));

        ReportGenerationService.ReportResult result = service.generateExtendedReport(
                salesRollupMeta("categorySales"), start, end);

        assertEquals(1, result.data.size());
        assertEquals("Allopathic", result.data.get(0).get(0));
        org.mockito.Mockito.verify(extendedReportDAO).getCategoryWiseSales(start, end);
    }

    private com.saitech.pos.model.ExtendedReportMeta salesRollupMeta(String key) {
        String nameKey = key.equals("brandSales") ? "brand_name" : "category_name";
        ReportColumn[] columns = new ReportColumn[]{
                new ReportColumn("Name", nameKey, 0.2, ColumnType.TEXT),
                new ReportColumn("Bills", "total_bills", 0.1, ColumnType.INTEGER),
                new ReportColumn("Qty", "total_qty", 0.1, ColumnType.QTY),
                new ReportColumn("Gross", "gross_amount", 0.1, ColumnType.AMOUNT),
                new ReportColumn("Discount", "discount_amount", 0.1, ColumnType.AMOUNT),
                new ReportColumn("Taxable", "total_taxable", 0.1, ColumnType.AMOUNT),
                new ReportColumn("Tax", "total_tax", 0.1, ColumnType.AMOUNT),
                new ReportColumn("Net", "total_net", 0.1, ColumnType.AMOUNT)
        };
        return new com.saitech.pos.model.ExtendedReportMeta(
                key, key, null, null, null, null, null, false, columns);
    }

    @Test
    public void testDoctorReportMapsAnalyticsColumnNames() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);
        Map<String, Object> record = new HashMap<>();
        record.put("doctor", "Dr. A");
        record.put("visit_count", 4);
        record.put("total_net", new BigDecimal("1200"));
        record.put("apv", new BigDecimal("300"));
        when(analyticsDAO.getDoctorPerformance(start, end)).thenReturn(List.of(record));

        ReportGenerationService.ReportResult result = service.generateDoctorReport(start, end);

        assertEquals(List.of("Dr. A", "4", "Rs. 1,200.00", "Rs. 300.00"), result.data.get(0));
    }

    @Test
    public void testAdvanceOrderFulfillmentReportIsLoaded() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 31);
        Map<String, Object> record = new HashMap<>();
        record.put("order_no", "AO-001");
        record.put("report_date", start);
        record.put("customer_name", "Customer");
        record.put("item_name", "Medicine");
        when(extendedReportDAO.getAdvanceOrderFulfillmentReport(start, end)).thenReturn(List.of(record));

        ReportGenerationService.ReportResult result = service.generateExtendedReport(
                new com.saitech.pos.model.ExtendedReportMeta(
                        "advanceOrderFulfillment", "Advance Order Fulfillment", null, null, null, null, null, false,
                        new ReportColumn[]{new ReportColumn("Order", "order_no", 0.2, ColumnType.TEXT)}),
                start, end);

        assertEquals(1, result.data.size());
        assertEquals("AO-001", result.data.get(0).get(0));
    }

    @Test
    public void testMovementAnalysisMapsInventoryFieldsAndStatus() {
        LocalDate start = LocalDate.of(2026, 1, 1);
        LocalDate end = LocalDate.of(2026, 1, 10);
        Map<String, Object> record = new HashMap<>();
        record.put("name", "Medicine");
        record.put("current_stock", new BigDecimal("20"));
        record.put("qty_sold", new BigDecimal("12"));
        record.put("avg_daily_sales", new BigDecimal("1.20"));
        record.put("status", "FAST MOVING");
        when(analyticsDAO.getMovementAnalysisPage(start, end, 0, 25)).thenReturn(List.of(record));

        ReportGenerationService.ReportResult result = service.generatePaginatedReportPage(
                "MOVEMENT_ANALYSIS", start, end, null, null, 0, 25);

        assertEquals(List.of("Medicine", "20", "12", "1", "FAST MOVING"), result.data.get(0));
    }

    @Test
    public void testGenerateCreditNoteReportWithDates() {
        LocalDate start = LocalDate.of(2026, 10, 1);
        LocalDate end = LocalDate.of(2026, 10, 31);
        Map<String, Object> record = new HashMap<>();
        record.put("return_no", "RET-20261017001");
        record.put("date", java.time.LocalDateTime.of(2026, 10, 17, 10, 30));
        record.put("customer", "John Doe");
        record.put("phone", "9876543210");
        record.put("total_amount", new BigDecimal("500.00"));
        record.put("amount", BigDecimal.ZERO);
        record.put("status", "Redeemed");

        when(analyticsDAO.getCreditNotes(start, end)).thenReturn(List.of(record));

        ReportGenerationService.ReportResult result = service.generateCreditNoteReport(start, end);

        assertNotNull(result);
        assertEquals(1, result.data.size());
        List<String> row = result.data.get(0);
        assertEquals("RET-20261017001", row.get(0));
        assertEquals("17-10-2026", row.get(1));
        assertEquals("John Doe", row.get(2));
        assertEquals("Rs. 500.00", row.get(3));
        assertEquals("Rs. 0.00", row.get(4));
        assertEquals("Redeemed", row.get(5));
    }

    @Test
    public void testPromotionSummaryAndSalesDiscountAuditExtendedReports() {
        LocalDate start = LocalDate.of(2026, 12, 1);
        LocalDate end = LocalDate.of(2026, 12, 7);

        Map<String, Object> promoRow = new HashMap<>();
        promoRow.put("offer_name", "Weekend BOGO");
        promoRow.put("offer_type", "BOGO");
        promoRow.put("bill_count", 5);
        promoRow.put("paid_qty", 10);
        promoRow.put("free_qty", 10);
        promoRow.put("free_stock_cost", new BigDecimal("2500.00"));
        promoRow.put("promo_savings", new BigDecimal("5000.00"));
        promoRow.put("net_revenue", new BigDecimal("5000.00"));
        when(extendedReportDAO.getPromotionPerformanceReport(start, end)).thenReturn(List.of(promoRow));

        ReportGenerationService.ReportResult promoRes = service.generateExtendedReport(
                new com.saitech.pos.model.ExtendedReportMeta(
                        "promotionSummary", "Promotions & Scheme Impact", null, null, null, null, null, false,
                        new ReportColumn[]{
                                new ReportColumn("Offer Name", "offer_name", 0.3, ColumnType.TEXT),
                                new ReportColumn("Free Cost (COGS)", "free_stock_cost", 0.3, ColumnType.AMOUNT),
                                new ReportColumn("Offer Savings", "promo_savings", 0.4, ColumnType.AMOUNT)
                        }),
                start, end);

        assertEquals(1, promoRes.data.size());
        assertEquals("Weekend BOGO", promoRes.data.get(0).get(0));
        assertEquals("Rs. 2,500.00", promoRes.data.get(0).get(1));
        assertEquals("Rs. 5,000.00", promoRes.data.get(0).get(2));

        Map<String, Object> discRow = new HashMap<>();
        discRow.put("report_date", start);
        discRow.put("invoice_no", "INV-101");
        discRow.put("customer_name", "Walk-in");
        discRow.put("item_name", "Cotton Shirt");
        discRow.put("offer_name", "Festive Flat 200");
        discRow.put("paid_qty", 1);
        discRow.put("free_qty", 0);
        discRow.put("scheme_pct", BigDecimal.ZERO);
        discRow.put("discount_amount", new BigDecimal("200.00"));
        discRow.put("net_amount", new BigDecimal("800.00"));
        when(extendedReportDAO.getSalesDiscountAndFreeReport(start, end)).thenReturn(List.of(discRow));

        ReportGenerationService.ReportResult discRes = service.generateExtendedReport(
                new com.saitech.pos.model.ExtendedReportMeta(
                        "salesDiscountAudit", "Outward Discounts & Freebies", null, null, null, null, null, false,
                        new ReportColumn[]{
                                new ReportColumn("Invoice No", "invoice_no", 0.4, ColumnType.TEXT),
                                new ReportColumn("Applied Offer", "offer_name", 0.6, ColumnType.TEXT)
                        }),
                start, end);

        assertEquals(1, discRes.data.size());
        assertEquals("INV-101", discRes.data.get(0).get(0));
        assertEquals("Festive Flat 200", discRes.data.get(0).get(1));
    }
}
