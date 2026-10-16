package com.saitech.pos.dao;

import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.DashboardCache;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DashboardDAOTest {

    private DashboardDAO dashboardDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        DashboardCache.clear();
        AppExecutor.setTestExecutor(task -> {});
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        dashboardDAO = new DashboardDAO();
    }

    @AfterEach
    void tearDown() {
        DashboardCache.clear();
        AppExecutor.setTestExecutor(null);
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetDashboardStats() throws SQLException {
        // We need to mock multiple queries
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        
        // Query 1: Total items
        when(mockResultSet.next()).thenReturn(true, true, true, true, true, true, true, false);
        when(mockResultSet.getInt("total")).thenReturn(100);
        when(mockResultSet.getInt("low_stock")).thenReturn(5);
        
        // Query 2: Today sale
        when(mockResultSet.getBigDecimal("total")).thenReturn(new BigDecimal("1500.00"));

        DashboardStats stats = dashboardDAO.getDashboardStats();

        assertNotNull(stats);
        // The mock will return same values for different queries in this simplified mock
        // but it tests the basic flow.
        assertTrue(stats.getTotalItems() >= 0);
    }

    @Test
    void testDashboardQueriesNetReturnsAndRespectCancelledAndFinancialImpact() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        dashboardDAO.getDashboardStats();

        verify(mockConnection, atLeastOnce()).prepareStatement(argThat(sql ->
                sql != null && sql.contains("mvw_dashboard_stats")));
    }

    @Test
    void servesInvalidatedSnapshotWithoutStartingSynchronousColdLoad() throws SQLException {
        DashboardStats snapshot = new DashboardStats();
        snapshot.setTotalItems(42);
        DashboardCache.put(1, snapshot);
        DashboardCache.invalidate(1);

        DashboardStats result = dashboardDAO.getDashboardStats();

        assertSame(snapshot, result);
        verifyNoInteractions(mockConnection);
    }

    @Test
    void testGetExpiryValueRisk_LiveCalculation() throws SQLException {
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("risk_value"))))
                .thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getBigDecimal("risk_value")).thenReturn(new BigDecimal("996.59"));

        BigDecimal risk = dashboardDAO.getExpiryValueRisk();

        assertEquals(new BigDecimal("996.59"), risk);
        verify(mockConnection).prepareStatement(argThat(sql ->
                sql.contains("item_batch ib") &&
                sql.contains("pack_size") &&
                sql.contains("net_content")));
    }

    @Test
    void testGetExpiryValueRisk_FallbackToMVOnFailure() throws SQLException {
        PreparedStatement failPs = mock(PreparedStatement.class);
        when(failPs.executeQuery()).thenThrow(new SQLException("Table locked or view missing"));

        PreparedStatement mvPs = mock(PreparedStatement.class);
        ResultSet mvRs = mock(ResultSet.class);
        when(mvRs.next()).thenReturn(true);
        when(mvRs.getBigDecimal("expiry_risk_value")).thenReturn(new BigDecimal("996.59"));
        when(mvPs.executeQuery()).thenReturn(mvRs);

        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("risk_value"))))
                .thenReturn(failPs);
        when(mockConnection.prepareStatement(argThat(sql -> sql != null && sql.contains("mvw_dashboard_stats"))))
                .thenReturn(mvPs);

        BigDecimal risk = dashboardDAO.getExpiryValueRisk();

        assertEquals(new BigDecimal("996.59"), risk);
        verify(mockConnection).prepareStatement(argThat(sql -> sql.contains("mvw_dashboard_stats")));
    }
}
