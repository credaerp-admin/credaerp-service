package com.saitech.pos.dao;

import com.saitech.pos.model.GstItcLedger;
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
import java.sql.SQLException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.when;

class GstItcLedgerDAOTest {

    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;
    private GstItcLedgerDAO gstItcLedgerDAO;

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
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        gstItcLedgerDAO = new GstItcLedgerDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void recordItcEntry_shouldExecuteSuccessfully() throws SQLException {
        GstItcLedger entry = new GstItcLedger();
        entry.setPurchaseInvoiceId(101);
        entry.setTaxPeriod("2026-07");
        entry.setItcEligibility("ELIGIBLE");
        entry.setTaxableValue(new BigDecimal("1000.00"));
        entry.setCgstAmount(new BigDecimal("90.00"));
        entry.setSgstAmount(new BigDecimal("90.00"));

        boolean result = gstItcLedgerDAO.recordItcEntry(mockConnection, entry);
        assertTrue(result);
    }

    @Test
    void getItcSummaryForPeriod_shouldAggregateCorrectly() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("itc_eligibility")).thenReturn("ELIGIBLE");
        when(mockResultSet.getBigDecimal("taxable_value")).thenReturn(new BigDecimal("1000.00"));
        when(mockResultSet.getBigDecimal("cgst_amount")).thenReturn(new BigDecimal("90.00"));
        when(mockResultSet.getBigDecimal("sgst_amount")).thenReturn(new BigDecimal("90.00"));
        when(mockResultSet.getBigDecimal("igst_amount")).thenReturn(BigDecimal.ZERO);
        when(mockResultSet.getBigDecimal("cess_amount")).thenReturn(BigDecimal.ZERO);
        when(mockResultSet.getBigDecimal("tax_amount")).thenReturn(new BigDecimal("180.00"));

        Map<String, BigDecimal> summary = gstItcLedgerDAO.getItcSummaryForPeriod("2026-07");
        assertEquals(new BigDecimal("1000.00"), summary.get("ELIGIBLE_TAXABLE"));
        assertEquals(new BigDecimal("90.00"), summary.get("ELIGIBLE_CGST"));
    }
}
