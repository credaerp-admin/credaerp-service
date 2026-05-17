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
        assertTrue(row.get(6).equals("WARNING") || row.get(6).equals("EXPIRED"));
    }

    @Test
    public void testGenerateGstr2Report() {
        Map<String, Object> record = new HashMap<>();
        record.put("status", "READY");
        record.put("source", "BOOKS");
        record.put("vendor_gstin", "27AAAAA0000A1Z5");
        record.put("vendor_name", "Vendor A");
        record.put("doc_num", "INV-001");
        record.put("doc_date", LocalDate.of(2023, 10, 1));
        record.put("taxable_value", new BigDecimal("1000.00"));
        record.put("tax_amount", new BigDecimal("180.00"));

        LocalDate start = LocalDate.of(2023, 10, 1);
        LocalDate end = LocalDate.of(2023, 10, 31);

        when(extendedReportDAO.getPurchaseReconciliationReport(start, end)).thenReturn(Collections.singletonList(record));

        ReportGenerationService.ReportResult result = service.generateGstr2Report(start, end);

        assertNotNull(result);
        assertEquals(1, result.data.size());
        List<String> row = result.data.get(0);
        assertEquals("READY", row.get(0));
        assertEquals("Vendor A", row.get(3));
        assertEquals("Rs. 1,000.00", row.get(6));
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
}
