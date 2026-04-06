package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ExtendedReportDAOTest {

    private ExtendedReportDAO extendedReportDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;

    private Connection mockConnection;

    @BeforeEach
    void setUp() throws Exception {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        extendedReportDAO = new ExtendedReportDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetSalesSummary() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(mockConnection.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getDate("report_date")).thenReturn(java.sql.Date.valueOf(LocalDate.of(2026, 3, 1)));
        when(rs.getInt("invoice_count")).thenReturn(3);
        when(rs.getBigDecimal("gross_amount")).thenReturn(new BigDecimal("1000.00"));
        when(rs.getBigDecimal("discount_amount")).thenReturn(new BigDecimal("50.00"));
        when(rs.getBigDecimal("taxable_amount")).thenReturn(new BigDecimal("950.00"));
        when(rs.getBigDecimal("tax_amount")).thenReturn(new BigDecimal("171.00"));
        when(rs.getBigDecimal("net_amount")).thenReturn(new BigDecimal("1121.00"));

        List<Map<String, Object>> rows = extendedReportDAO.getSalesSummary(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

        assertEquals(1, rows.size());
        assertEquals(3, rows.get(0).get("invoice_count"));
        assertEquals(new BigDecimal("1121.00"), rows.get(0).get("net_amount"));
    }

    @Test
    void testGetGroupwiseStockValue() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(mockConnection.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString("group_name")).thenReturn("Antibiotics");
        when(rs.getInt("item_count")).thenReturn(12);
        when(rs.getBigDecimal("stock_qty")).thenReturn(new BigDecimal("180"));
        when(rs.getBigDecimal("cost_value")).thenReturn(new BigDecimal("12500.00"));
        when(rs.getBigDecimal("mrp_value")).thenReturn(new BigDecimal("16800.00"));

        List<Map<String, Object>> rows = extendedReportDAO.getGroupwiseStockValue();

        assertEquals(1, rows.size());
        assertEquals("Antibiotics", rows.get(0).get("group_name"));
        assertEquals(new BigDecimal("12500.00"), rows.get(0).get("cost_value"));
    }

    @Test
    void testGetVendorwiseStock() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(mockConnection.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString("vendor_name")).thenReturn("Acme Pharma");
        when(rs.getString("item_name")).thenReturn("Paracetamol");
        when(rs.getString("batch_no")).thenReturn("B-21");
        when(rs.getDate("expiry_date")).thenReturn(java.sql.Date.valueOf(LocalDate.of(2026, 12, 31)));
        when(rs.getBigDecimal("stock_qty")).thenReturn(new BigDecimal("48"));
        when(rs.getBigDecimal("purchase_rate")).thenReturn(new BigDecimal("8.50"));
        when(rs.getBigDecimal("mrp")).thenReturn(new BigDecimal("12.00"));
        when(rs.getBigDecimal("cost_value")).thenReturn(new BigDecimal("408.00"));
        when(rs.getBigDecimal("mrp_value")).thenReturn(new BigDecimal("576.00"));

        List<Map<String, Object>> rows = extendedReportDAO.getVendorwiseStock();

        assertEquals(1, rows.size());
        assertEquals("Acme Pharma", rows.get(0).get("vendor_name"));
        assertEquals(new BigDecimal("408.00"), rows.get(0).get("cost_value"));
    }

    @Test
    void testGetTaxIntegrityReport() throws Exception {
        PreparedStatement ps = mock(PreparedStatement.class);
        ResultSet rs = mock(ResultSet.class);
        when(mockConnection.prepareStatement(anyString())).thenReturn(ps);
        when(ps.executeQuery()).thenReturn(rs);
        when(rs.next()).thenReturn(true, false);
        when(rs.getString("issue_type")).thenReturn("Missing HSN");
        when(rs.getString("reference_no")).thenReturn("SALE-001");
        when(rs.getDate("issue_date")).thenReturn(java.sql.Date.valueOf(LocalDate.of(2026, 3, 2)));
        when(rs.getString("detail")).thenReturn("Amoxicillin");

        List<Map<String, Object>> rows = extendedReportDAO.getTaxIntegrityReport(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

        assertEquals(1, rows.size());
        assertEquals("Missing HSN", rows.get(0).get("issue_type"));
        assertEquals("SALE-001", rows.get(0).get("reference_no"));
    }

    @Test
    void testGetStockRegisterBuildsRunningBalance() throws Exception {
        PreparedStatement openingPs = mock(PreparedStatement.class);
        PreparedStatement movementPs = mock(PreparedStatement.class);
        ResultSet openingRs = mock(ResultSet.class);
        ResultSet movementRs = mock(ResultSet.class);

        when(mockConnection.prepareStatement(anyString())).thenReturn(openingPs, movementPs);

        when(openingPs.executeQuery()).thenReturn(openingRs);
        when(openingRs.next()).thenReturn(true, false);
        when(openingRs.getString("item_name")).thenReturn("Paracetamol");
        when(openingRs.getString("batch_no")).thenReturn("B1");
        when(openingRs.getBigDecimal("opening_qty")).thenReturn(new BigDecimal("20"));

        when(movementPs.executeQuery()).thenReturn(movementRs);
        when(movementRs.next()).thenReturn(true, false);
        when(movementRs.getTimestamp("txn_date")).thenReturn(Timestamp.valueOf(LocalDateTime.of(2026, 3, 5, 10, 30)));
        when(movementRs.getString("item_name")).thenReturn("Paracetamol");
        when(movementRs.getString("batch_no")).thenReturn("B1");
        when(movementRs.getString("entry_type")).thenReturn("SALE");
        when(movementRs.getString("reference_no")).thenReturn("INV-001");
        when(movementRs.getBigDecimal("quantity_change")).thenReturn(new BigDecimal("-5"));

        List<Map<String, Object>> rows = extendedReportDAO.getStockRegister(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));

        assertEquals(2, rows.size());
        assertEquals("Opening Balance", rows.get(0).get("entry_type"));
        assertEquals(new BigDecimal("15"), rows.get(1).get("balance_qty"));
    }
}
