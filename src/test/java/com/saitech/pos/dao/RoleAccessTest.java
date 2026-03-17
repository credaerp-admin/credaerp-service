package com.saitech.pos.dao;

import com.saitech.pos.model.User;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class RoleAccessTest {

    private UserDAO userDAO;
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

        userDAO = new UserDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testAuthentication_RoleMapping() throws SQLException {
        // Mock a cashier user
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getString("username")).thenReturn("cashier1");
        when(mockResultSet.getString("password_hash")).thenReturn("PBKDF2..."); // simplified
        when(mockResultSet.getString("role")).thenReturn("CASHIER");
        when(mockResultSet.getBoolean("is_active")).thenReturn(true);

        // We bypass actual hash verification by mocking the verify method if needed, 
        // but here mapResultSetToUser is what we want to test for role mapping.
        User user = userDAO.getUserByUsername("cashier1");
        
        assertNotNull(user);
        assertEquals("CASHIER", user.getRole());
        
        // Mock an admin user
        when(mockResultSet.getString("username")).thenReturn("admin1");
        when(mockResultSet.getString("role")).thenReturn("ADMIN");
        
        user = userDAO.getUserByUsername("admin1");
        assertEquals("ADMIN", user.getRole());
    }

    @Test
    void testDeactivateUser_Persistence() throws SQLException {
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        
        boolean result = userDAO.deactivateUser(5);
        assertTrue(result);
        
        // Verify SQL update set is_active = false
        verify(mockPreparedStatement).setInt(1, 5);
    }
}
