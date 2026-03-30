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

class TaxReportDAOTest {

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

        taxReportDAO = new TaxReportDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetGSTSummaryReport() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getBigDecimal("gst_rate")).thenReturn(new BigDecimal("12.00"));
        when(mockResultSet.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("1000.00"));
        when(mockResultSet.getBigDecimal("total_tax")).thenReturn(new BigDecimal("120.00"));
        when(mockResultSet.getBigDecimal("total_cgst")).thenReturn(new BigDecimal("60.00"));
        when(mockResultSet.getBigDecimal("total_sgst")).thenReturn(new BigDecimal("60.00"));
        when(mockResultSet.getBigDecimal("total_value")).thenReturn(new BigDecimal("1120.00"));

        List<Map<String, Object>> results = taxReportDAO.getGSTSummaryReport(LocalDate.now().minusDays(30), LocalDate.now());

        assertFalse(results.isEmpty());
        Map<String, Object> row = results.get(0);
        assertEquals(new BigDecimal("12.00"), row.get("rate"));
        assertEquals(new BigDecimal("60.00"), row.get("cgst"));
    }

    @Test
    void testGetGSTR1Report() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, true, false);
        when(mockResultSet.getInt(1)).thenReturn(1);
        
        when(mockResultSet.getString("invoice_no")).thenReturn("SALE-001");
        when(mockResultSet.getTimestamp("invoice_date")).thenReturn(Timestamp.valueOf("2026-03-01 10:00:00"));
        when(mockResultSet.getString("gstin")).thenReturn("19ABCDE1234F1Z5");
        when(mockResultSet.getBigDecimal("rate")).thenReturn(new BigDecimal("18.00"));
        when(mockResultSet.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("2000.00"));
        when(mockResultSet.getBigDecimal("total_tax")).thenReturn(new BigDecimal("360.00"));

        List<Map<String, Object>> results = taxReportDAO.getGSTR1Report(LocalDate.now().minusDays(30), LocalDate.now());

        assertFalse(results.isEmpty());
        assertEquals("SALE-001", results.get(0).get("invoice_no"));
    }
}
