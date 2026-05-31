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
        PreparedStatement mockSettingsStmt = mock(PreparedStatement.class);
        when(mockSettingsStmt.executeQuery()).thenAnswer(inv -> {
            ResultSet rs = mock(ResultSet.class);
            when(rs.next()).thenReturn(true, false);
            when(rs.getString("state_code")).thenReturn("19");
            return rs;
        });

        PreparedStatement mockCountStmt = mock(PreparedStatement.class);
        when(mockCountStmt.executeQuery()).thenAnswer(inv -> {
            ResultSet rs = mock(ResultSet.class);
            when(rs.next()).thenReturn(true, false);
            when(rs.getInt(1)).thenReturn(1);
            return rs;
        });

        PreparedStatement mockDataStmt = mock(PreparedStatement.class);
        when(mockDataStmt.executeQuery()).thenAnswer(inv -> {
            ResultSet rs = mock(ResultSet.class);
            when(rs.next()).thenReturn(true, false);
            when(rs.getString("invoice_no")).thenReturn("SALE-001");
            when(rs.getTimestamp("invoice_date")).thenReturn(Timestamp.valueOf("2026-03-01 10:00:00"));
            when(rs.getString("gstin")).thenReturn("19ABCDE1234F1Z5");
            when(rs.getBigDecimal("rate")).thenReturn(new BigDecimal("18.00"));
            when(rs.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("2000.00"));
            when(rs.getBigDecimal("total_tax")).thenReturn(new BigDecimal("360.00"));
            return rs;
        });

        when(mockConnection.prepareStatement(org.mockito.ArgumentMatchers.startsWith("SELECT * FROM company_settings"))).thenReturn(mockSettingsStmt);
        when(mockConnection.prepareStatement(org.mockito.ArgumentMatchers.startsWith("SELECT COUNT"))).thenReturn(mockCountStmt);
        when(mockConnection.prepareStatement(org.mockito.ArgumentMatchers.startsWith("SELECT * FROM gstr1_materialized_cache"))).thenReturn(mockDataStmt);

        List<Map<String, Object>> results = taxReportDAO.getGSTR1Report(LocalDate.now().minusDays(30), LocalDate.now());

        assertFalse(results.isEmpty());
        assertEquals("SALE-001", results.get(0).get("invoice_no"));
    }
    @Test
    void testGetGstr3bReport_Success_AndColumnMapping() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("table_code")).thenReturn("3.1(a)");
        when(mockResultSet.getString("metric")).thenReturn("Outward taxable supplies");
        when(mockResultSet.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("5000.00"));
        when(mockResultSet.getBigDecimal("cgst")).thenReturn(new BigDecimal("450.00"));
        when(mockResultSet.getBigDecimal("sgst")).thenReturn(new BigDecimal("450.00"));
        when(mockResultSet.getBigDecimal("igst")).thenReturn(BigDecimal.ZERO);
        when(mockResultSet.getBigDecimal("total_tax")).thenReturn(new BigDecimal("900.00"));
        when(mockResultSet.getString("note")).thenReturn("Books: Outward taxable supplies");

        List<Map<String, Object>> results = taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");

        assertFalse(results.isEmpty());
        assertEquals("3.1(a)", results.get(0).get("table_code"));
        assertEquals(new BigDecimal("5000.00"), results.get(0).get("taxable_value"));
        assertEquals(new BigDecimal("450.00"), results.get(0).get("cgst"));
    }

    @Test
    void testGetGstr3bReport_2BMismatchHandled() throws SQLException {
        // Simulating the ResultSet output when 2B logic applies the LEAST() cap
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("table_code")).thenReturn("4(A)(5)");
        when(mockResultSet.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("2000.00"));
        when(mockResultSet.getBigDecimal("cgst")).thenReturn(new BigDecimal("100.00")); // Capped value
        when(mockResultSet.getBigDecimal("sgst")).thenReturn(new BigDecimal("100.00")); // Capped value

        List<Map<String, Object>> results = taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");

        assertFalse(results.isEmpty());
        assertEquals("4(A)(5)", results.get(0).get("table_code"));
        assertEquals(new BigDecimal("100.00"), results.get(0).get("cgst"));
    }

    @Test
    void testGetGstr3bReport_ZeroDataCase() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        List<Map<String, Object>> results = taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");

        assertTrue(results.isEmpty());
    }

    @Test
    void testGetGstr3bReport_SqlExceptionThrowsGstReportingException() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenThrow(new SQLException("column \"sgst\" does not exist"));

        assertThrows(com.saitech.pos.exception.GstReportingException.class, () -> {
            taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");
        });
    }
}
