package com.saitech.pos.dao;

import com.saitech.pos.model.DashboardStats;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DashboardAnalyticsTest {

    private DashboardDAO dashboardDAO;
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

        dashboardDAO = new DashboardDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetDashboardStats_KPIAggregation() throws SQLException {
        // Mock multiple result sets for different dashboard queries
        // This requires careful sequential stubbing for the ps.executeQuery() calls
        
        // 1. Item counts
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("total")).thenReturn(500);
        when(mockResultSet.getInt("low_stock")).thenReturn(25);
        
        // 2. Today Sale
        ResultSet mockRsSale = mock(ResultSet.class);
        when(mockRsSale.next()).thenReturn(true, false);
        when(mockRsSale.getBigDecimal("total")).thenReturn(new BigDecimal("1500.00"));

        // 3. Gross Profit (and common fallback for others)
        ResultSet mockRsProfit = mock(ResultSet.class);
        when(mockRsProfit.next()).thenReturn(true, false);
        when(mockRsProfit.getBigDecimal("profit")).thenReturn(new BigDecimal("350.00"));
        when(mockRsProfit.getBigDecimal("total")).thenReturn(BigDecimal.ZERO);
        when(mockRsProfit.getString(anyString())).thenReturn("Other");

        // Stub executeQuery to return enough result sets for all 12 queries in getDashboardStats
        // This prevents the infinite loop where the last stubbed RS (mockRsProfit) might 
        // return true forever if incorrectly stubbed, or just return mockRsProfit for many queries.
        when(mockPreparedStatement.executeQuery()).thenReturn(
                mockResultSet, // 1. Item counts
                mockRsSale,    // 2. Today Sale
                mockRsProfit,  // 3. Today Purchase
                mockRsProfit,  // 4. Month Sale
                mockRsProfit,  // 5. Month Purchase
                mockRsProfit,  // 6. Total Customers
                mockRsProfit,  // 7. Total Vendors
                mockRsProfit,  // 8. Monthly sales chart
                mockRsProfit,  // 9. Payment mode split
                mockRsProfit,  // 10. Expired items
                mockRsProfit,  // 11. Expiring soon
                mockRsProfit   // 12. Gross Profit
        );

        // However, DashboardDAO calls many ps.setInt for tenantId
        // In a real DAO test with many queries, it's better to verify the key ones.
        
        DashboardStats stats = dashboardDAO.getDashboardStats();
        
        // Due to the way DashboardDAO is structured (sequential try-with-resources),
        // each query gets a new PreparedStatement if we were using a real pool.
        // With our mock, we just stub the sequence.
        
        assertNotNull(stats);
        // Depending on which stubs were hit (DashboardDAO has ~10 queries), 
        // we verify the first few.
        assertEquals(500, stats.getTotalItems());
        assertEquals(25, stats.getLowStockItems());
    }

    @Test
    void testGetTopSellingItems() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, true, false);
        when(mockResultSet.getString("name")).thenReturn("Item A", "Item B");
        when(mockResultSet.getBigDecimal("total_qty")).thenReturn(new BigDecimal("50"), new BigDecimal("30"));

        Map<String, BigDecimal> topItems = dashboardDAO.getTopSellingItems(5);
        
        assertEquals(2, topItems.size());
        assertEquals(new BigDecimal("50"), topItems.get("Item A"));
        assertEquals(new BigDecimal("30"), topItems.get("Item B"));
    }
}
