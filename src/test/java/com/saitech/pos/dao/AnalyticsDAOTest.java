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

class AnalyticsDAOTest {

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

        analyticsDAO = new AnalyticsDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetFastMovingItems() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("name")).thenReturn("Item A");
        when(mockResultSet.getBigDecimal("total_qty")).thenReturn(new BigDecimal("100"));
        when(mockResultSet.getInt("order_frequency")).thenReturn(10);

        List<Map<String, Object>> results = analyticsDAO.getFastMovingItems(30, 5);

        assertFalse(results.isEmpty());
        assertEquals("Item A", results.get(0).get("name"));
    }

    @Test
    void testGetMovementAnalysis() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("name")).thenReturn("Item A");
        when(mockResultSet.getInt("current_stock")).thenReturn(50);
        when(mockResultSet.getBigDecimal("total_qty_sold")).thenReturn(new BigDecimal("10"));
        when(mockResultSet.getInt("order_frequency")).thenReturn(2);

        List<Map<String, Object>> results = analyticsDAO.getMovementAnalysis(LocalDate.now().minusDays(10), LocalDate.now());

        assertFalse(results.isEmpty());
        // Classification logic check (since it sold 10 in 10 days, ADS=1)
        assertNotNull(results.get(0).get("classification"));
    }
}
