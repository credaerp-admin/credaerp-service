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
        // Mock ADS results for last 30 days
        ResultSet mockAdsRs = mock(ResultSet.class);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockAdsRs);
        when(mockAdsRs.next()).thenReturn(true, false);
        when(mockAdsRs.getInt("item_id")).thenReturn(1);
        when(mockAdsRs.getBigDecimal("ads")).thenReturn(new BigDecimal("10.00")); // Selling 10 units/day

        // Mock Item Stock
        ResultSet mockItemRs = mock(ResultSet.class);
        // After getAverageDailySales, the code calls ps.executeQuery() again in getInventoryIntelligence
        when(mockPreparedStatement.executeQuery()).thenReturn(mockAdsRs, mockItemRs);
        
        when(mockItemRs.next()).thenReturn(true, false);
        when(mockItemRs.getInt("id")).thenReturn(1);
        when(mockItemRs.getString("name")).thenReturn("Fevicol");
        when(mockItemRs.getBigDecimal("current_stock")).thenReturn(new BigDecimal("20.00")); // 2 days cover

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
        // Mock ADS = 0
        ResultSet mockAdsRs = mock(ResultSet.class);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockAdsRs);
        when(mockAdsRs.next()).thenReturn(false);

        // Mock Item Stock
        ResultSet mockItemRs = mock(ResultSet.class);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockAdsRs, mockItemRs);
        
        when(mockItemRs.next()).thenReturn(true, false);
        when(mockItemRs.getInt("id")).thenReturn(2);
        when(mockItemRs.getBigDecimal("current_stock")).thenReturn(new BigDecimal("100.00"));

        List<Map<String, Object>> results = analyticsDAO.getInventoryIntelligence();
        Map<String, Object> intel = results.get(0);
        
        // DOC should be 999 for zero sales
        assertEquals(new BigDecimal("999"), intel.get("doc"));
        assertEquals("Low", intel.get("risk"));
    }
}
