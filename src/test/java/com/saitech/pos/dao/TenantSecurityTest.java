package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TenantSecurityTest {

    private SaleDAO saleDAO;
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
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);

        saleDAO = new SaleDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetTodaySales_TenantIsolation() throws SQLException {
        // Assume Tenant 1 is active
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        when(mockResultSet.next()).thenReturn(false);

        saleDAO.getTodaySales();
        
        // Verify that the first setInt(1, ...) uses tenantId=1
        verify(mockPreparedStatement).setInt(eq(1), eq(1));
    }

    @Test
    void testSwitchingTenants_IsRespected() throws SQLException {
        // Start with Tenant 1
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        saleDAO.getTodaySales();
        verify(mockPreparedStatement).setInt(eq(1), eq(1));

        // Switch to Tenant 99
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(99);
        saleDAO.getTodaySales();
        
        // Verify that internal DAO call now uses 99
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(99));
    }

    @Test
    void testDeleteMaster_TenantGuard() throws SQLException {
        // Ensure that even if we try to delete item 500, we only delete it if it belongs to tenant 1
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        ItemDAO itemDAO = new ItemDAO();
        itemDAO.deleteItem(500);
        
        // Verify that the SQL contains both item ID and tenant ID
        // Assuming delete query is "UPDATE item SET is_active = false WHERE id = ? AND tenant_id = ?"
        verify(mockPreparedStatement).setInt(eq(1), eq(500));
        verify(mockPreparedStatement).setInt(eq(2), eq(1));
    }
}
