package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TaxCalculationTest {

    private TaxReportDAO taxReportDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);

        taxReportDAO = new TaxReportDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetGSTSummaryReport_Splitting() throws SQLException {
        // Mock a 12% GST row
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getBigDecimal("gst_rate")).thenReturn(new BigDecimal("12.00"));
        when(mockResultSet.getBigDecimal("total_tax")).thenReturn(new BigDecimal("120.00"));
        when(mockResultSet.getBigDecimal("total_cgst")).thenReturn(new BigDecimal("60.00"));
        when(mockResultSet.getBigDecimal("total_sgst")).thenReturn(new BigDecimal("60.00"));
        when(mockResultSet.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("1000.00"));
        when(mockResultSet.getBigDecimal("total_value")).thenReturn(new BigDecimal("1120.00"));

        List<Map<String, Object>> reports = taxReportDAO.getGSTSummaryReport(LocalDate.now(), LocalDate.now());
        
        assertFalse(reports.isEmpty());
        Map<String, Object> summary = reports.get(0);
        
        // Split check: 120 total tax -> 60 CGST, 60 SGST
        assertEquals(new BigDecimal("12.00"), summary.get("rate"));
        assertEquals(new BigDecimal("60.00"), summary.get("cgst"));
        assertEquals(new BigDecimal("60.00"), summary.get("sgst"));
    }

    @Test
    void testGetGSTR1Report_Classification() throws SQLException {
        // First B2B call
        ResultSet mockB2bRs = mock(ResultSet.class);
        // Configure mockB2bRs to return TWO rows (representing UNION ALL results)
        // Note: rs.getString("doc_type") is used as the 'type' in mapGstResultSet
        when(mockB2bRs.next()).thenReturn(true, true, false);
        when(mockB2bRs.getString("invoice_no")).thenReturn("INV-B2B", "B2C-Others");
        when(mockB2bRs.getTimestamp("invoice_date")).thenReturn(Timestamp.valueOf(LocalDate.now().atStartOfDay()));
        when(mockB2bRs.getString("gstin")).thenReturn("29ABCDE1234F1Z5", "URD");
        when(mockB2bRs.getBigDecimal("rate")).thenReturn(new BigDecimal("12.00"), new BigDecimal("5.00"));
        when(mockB2bRs.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("100.00"), new BigDecimal("50.00"));
        when(mockB2bRs.getBigDecimal("total_tax")).thenReturn(new BigDecimal("12.00"), new BigDecimal("2.50"));
        when(mockB2bRs.getBigDecimal("total_cgst")).thenReturn(new BigDecimal("6.00"), new BigDecimal("1.25"));
        when(mockB2bRs.getBigDecimal("total_sgst")).thenReturn(new BigDecimal("6.00"), new BigDecimal("1.25"));
        when(mockB2bRs.getBigDecimal("total_invoice_value")).thenReturn(new BigDecimal("112.00"), new BigDecimal("52.50"));
        when(mockB2bRs.getString("doc_type")).thenReturn("B2B", "B2C");

        // Sequence executeQuery for Count, then data
        ResultSet mockCountRs = mock(ResultSet.class);
        when(mockCountRs.next()).thenReturn(true);
        when(mockCountRs.getInt(1)).thenReturn(2);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockCountRs, mockB2bRs);

        List<Map<String, Object>> records = taxReportDAO.getGSTR1Report(LocalDate.now(), LocalDate.now());
        
        assertEquals(2, records.size());
        assertEquals("B2B", records.get(0).get("type"));
        assertEquals("B2C", records.get(1).get("type"));
        assertEquals("29ABCDE1234F1Z5", records.get(0).get("gstin"));
        assertEquals("URD", records.get(1).get("gstin"));
    }
}
