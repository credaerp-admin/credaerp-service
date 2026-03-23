package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class InventoryIntelligenceLogicTest {

    private AnalyticsDAO analyticsDAO;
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

        analyticsDAO = new AnalyticsDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testInventoryIntelligence_RiskClassification() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("Fevicol");
        when(mockResultSet.getBigDecimal("current_stock")).thenReturn(new BigDecimal("20.00"));
        when(mockResultSet.getBigDecimal("reorder_level")).thenReturn(BigDecimal.ZERO);
        when(mockResultSet.getBigDecimal("ads")).thenReturn(new BigDecimal("10.00")); // Selling 10 units/day

        List<Map<String, Object>> results = analyticsDAO.getInventoryIntelligence();
        
        assertFalse(results.isEmpty());
        Map<String, Object> intel = results.get(0);
        
        assertEquals("Fevicol", intel.get("name"));
        // DOC = 20 / 10 = 2.0
        assertEquals(new BigDecimal("2.0"), intel.get("doc"));
        // DOC < 3 -> CRITICAL
        assertEquals("CRITICAL", intel.get("risk"));
        // Suggestion: Build 21 days (210) - 20 = 190
        assertEquals(new BigDecimal("190"), intel.get("suggestion"));
    }

    @Test
    void testInventoryIntelligence_InfiniteCover() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(2);
        when(mockResultSet.getString("name")).thenReturn("Bandage");
        when(mockResultSet.getBigDecimal("current_stock")).thenReturn(new BigDecimal("100.00"));
        when(mockResultSet.getBigDecimal("reorder_level")).thenReturn(BigDecimal.ZERO);
        when(mockResultSet.getBigDecimal("ads")).thenReturn(BigDecimal.ZERO);

        List<Map<String, Object>> results = analyticsDAO.getInventoryIntelligence();
        Map<String, Object> intel = results.get(0);
        
        // DOC should be 999 for zero sales
        assertEquals(new BigDecimal("999"), intel.get("doc"));
        assertEquals("No Movement", intel.get("risk"));
        assertEquals(BigDecimal.ZERO, intel.get("suggestion"));
    }

    @Test
    void testInventoryIntelligence_ReorderLevelDrivesSuggestionWithoutSales() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(3);
        when(mockResultSet.getString("name")).thenReturn("Cough Syrup");
        when(mockResultSet.getBigDecimal("current_stock")).thenReturn(new BigDecimal("2.00"));
        when(mockResultSet.getBigDecimal("reorder_level")).thenReturn(new BigDecimal("10.00"));
        when(mockResultSet.getBigDecimal("ads")).thenReturn(BigDecimal.ZERO);

        List<Map<String, Object>> results = analyticsDAO.getInventoryIntelligence();
        Map<String, Object> intel = results.get(0);

        assertEquals("High", intel.get("risk"));
        assertEquals(new BigDecimal("8"), intel.get("suggestion"));
    }
}
