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
        when(mockResultSet.next()).thenReturn(false);

        List<Map<String, Object>> results = taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");

        assertFalse(results.isEmpty());
        assertTrue(results.stream().anyMatch(row -> "3.1(a)".equals(row.get("table_code"))));
        assertTrue(results.stream().anyMatch(row -> "4(A)(5)".equals(row.get("table_code"))));
    }

    @Test
    void testGetGstr3bReport_2BMismatchHandled() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        List<Map<String, Object>> results = taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");

        assertFalse(results.isEmpty());
        Map<String, Object> row = results.stream()
                .filter(item -> "4(A)(5)".equals(item.get("table_code")))
                .findFirst()
                .orElseThrow(AssertionError::new);
        assertNotNull(row.get("taxable_value"));
        assertNotNull(row.get("cgst"));
    }

    @Test
    void testGetGstr3bReport_ZeroDataCase() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        List<Map<String, Object>> results = taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");

        assertFalse(results.isEmpty());
        assertTrue(results.stream().allMatch(row -> row.get("taxable_value") != null));
    }

    @Test
    void resolveItcEligibility_UsesSharedRulesForClaimedAndReverseChargeRows() {
        assertEquals("ELIGIBLE", taxReportDAO.resolveItcEligibility("CLAIMED", "ELIGIBLE", false, "MATCHED"));
        assertEquals("RCM", taxReportDAO.resolveItcEligibility("CLAIMED", "ELIGIBLE", true, "MATCHED"));
        assertEquals("BLOCKED", taxReportDAO.resolveItcEligibility("CLAIMED", "INELIGIBLE", false, "MATCHED"));
        assertEquals("EXCLUDED", taxReportDAO.resolveItcEligibility("DEFERRED", "ELIGIBLE", false, "MATCHED"));
    }

    @Test
    void testGetGstr3bReport_SqlExceptionThrowsGstReportingException() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenThrow(new SQLException("column \"sgst\" does not exist"));

        assertThrows(com.saitech.pos.exception.GstReportingException.class, () -> {
            taxReportDAO.getGstr3bReport(LocalDate.now().minusDays(30), LocalDate.now(), "2026-04");
        });
    }

    @Test
    void testGetHSNSummary_IncludesFreeAndLooseQuantities() throws SQLException {
        PreparedStatement countStmt = mock(PreparedStatement.class);
        ResultSet countRs = mock(ResultSet.class);
        when(countStmt.executeQuery()).thenReturn(countRs);
        when(countRs.next()).thenReturn(true, false);
        when(countRs.getInt(1)).thenReturn(1);

        PreparedStatement pageStmt = mock(PreparedStatement.class);
        ResultSet pageRs = mock(ResultSet.class);
        when(pageStmt.executeQuery()).thenReturn(pageRs);
        when(pageRs.next()).thenReturn(true, false);
        when(pageRs.getString("classification")).thenReturn("B2C");
        when(pageRs.getString("hsn_code")).thenReturn("6205");
        when(pageRs.getInt("item_count")).thenReturn(1);
        when(pageRs.getString("item_name")).thenReturn("Cotton Shirt");
        when(pageRs.getString("uqc")).thenReturn("NOS");
        when(pageRs.getBigDecimal("unit_qty")).thenReturn(new BigDecimal("4.00"));
        when(pageRs.getBigDecimal("total_pieces")).thenReturn(new BigDecimal("4"));
        when(pageRs.getBigDecimal("total_taxable")).thenReturn(new BigDecimal("1904.76"));
        when(pageRs.getBigDecimal("total_cgst")).thenReturn(new BigDecimal("47.62"));
        when(pageRs.getBigDecimal("total_sgst")).thenReturn(new BigDecimal("47.62"));
        when(pageRs.getBigDecimal("total_igst")).thenReturn(BigDecimal.ZERO);
        when(pageRs.getBigDecimal("total_tax")).thenReturn(new BigDecimal("95.24"));
        when(pageRs.getBigDecimal("total_value")).thenReturn(new BigDecimal("2000.00"));
        when(pageRs.getBigDecimal("total_cess")).thenReturn(BigDecimal.ZERO);

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        when(mockConnection.prepareStatement(org.mockito.ArgumentMatchers.argThat(
                sql -> sql != null && sql.contains("SELECT COUNT(*) FROM (WITH hsn_base AS")
                        && sql.contains("COALESCE(si.free_quantity, 0)"))))
                .thenReturn(countStmt);
        when(mockConnection.prepareStatement(org.mockito.ArgumentMatchers.argThat(
                sql -> sql != null && sql.startsWith("WITH hsn_base AS")
                        && sql.contains("COALESCE(si.free_quantity, 0)")
                        && sql.contains("COALESCE(si.loose_quantity, 0)"))))
                .thenReturn(pageStmt);

        List<Map<String, Object>> rows = taxReportDAO.getHSNSummary(
                LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 7));

        assertEquals(1, rows.size());
        assertEquals(new BigDecimal("4.00"), rows.get(0).get("unit_qty"));
        assertEquals(new BigDecimal("4"), rows.get(0).get("total_pieces"));
        assertEquals("6205", rows.get(0).get("hsn"));
    }
}
