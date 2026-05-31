package com.saitech.pos.dao;

import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class AuditTrailTest {

    private AuditDAO auditDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<SessionManager> mockedSessionManager;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        AuditDAO.setExecutor(Runnable::run);
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedSessionManager = mockStatic(SessionManager.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        PreparedStatement mockPreparedStatementUser = mock(PreparedStatement.class);
        ResultSet mockResultSetUser = mock(ResultSet.class);
        when(mockConnection.prepareStatement(contains("app_user"))).thenReturn(mockPreparedStatementUser);
        when(mockConnection.prepareStatement(contains("audit_log"))).thenReturn(mockPreparedStatement);
        // Fallback for any other prepared statements
        lenient().when(mockConnection.prepareStatement(argThat(s -> s != null && !s.contains("app_user") && !s.contains("audit_log"))))
                .thenReturn(mockPreparedStatement);

        when(mockPreparedStatementUser.executeQuery()).thenReturn(mockResultSetUser);
        when(mockResultSetUser.next()).thenReturn(false);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        auditDAO = new AuditDAO();
    }

    @AfterEach
    void tearDown() {
        AuditDAO.setExecutor(null);
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
    }

    @Test
    void testLog_WithUser() throws SQLException {
        User mockUser = new User();
        mockUser.setId(5);
        mockUser.setUsername("testuser");
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);

        auditDAO.log("item", 101, "DELETE", "Item deleted by user");

        // Wait for async execution
        verify(mockPreparedStatement, timeout(2000)).setString(eq(1), eq("item"));
        verify(mockPreparedStatement).setInt(eq(2), eq(101));
        verify(mockPreparedStatement).setString(eq(3), eq("DELETE"));
        verify(mockPreparedStatement).setString(eq(4), eq("Item deleted by user"));
        verify(mockPreparedStatement).setInt(eq(5), eq(5));
        verify(mockPreparedStatement).setString(eq(6), eq("testuser"));
        verify(mockPreparedStatement).setInt(eq(7), eq(1)); // tenantId
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testLog_SystemAction() throws SQLException {
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(null);

        auditDAO.log("system", 0, "STARTUP", "System started");

        // Wait for async execution
        verify(mockPreparedStatement, timeout(2000)).setString(1, "system");
        verify(mockPreparedStatement).setNull(eq(5), eq(Types.INTEGER));
        verify(mockPreparedStatement).setString(eq(6), eq("SYSTEM"));
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testLogLogin_Success() throws SQLException {
        auditDAO.logLogin("admin", true);
        
        verify(mockPreparedStatement, timeout(2000)).setString(eq(1), eq("app_user"));
        verify(mockPreparedStatement).setInt(eq(2), eq(0));
        verify(mockPreparedStatement).setString(eq(3), eq("LOGIN"));
        verify(mockPreparedStatement).setString(eq(6), eq("admin"));
        verify(mockPreparedStatement).executeUpdate();
    }
}
