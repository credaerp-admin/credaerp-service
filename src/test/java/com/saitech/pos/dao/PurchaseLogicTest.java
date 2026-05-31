package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PurchaseLogicTest {

    private PurchaseDAO purchaseDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<SessionManager> mockedSessionManager;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedSessionManager = mockStatic(SessionManager.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});
        when(mockResultSet.next()).thenReturn(true, false, true);
        when(mockResultSet.getInt(1)).thenReturn(100, 501);

        purchaseDAO = new PurchaseDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
    }

    @Test
    void testSavePurchase_RollbackOnFailure() throws SQLException {
        when(mockPreparedStatement.executeUpdate()).thenThrow(new SQLException("DB Busy"));
        
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setItems(new ArrayList<>()); // Invalid but triggers call
        
        int resultId = purchaseDAO.savePurchase(invoice);
        
        assertEquals(0, resultId);
        verify(mockConnection).rollback();
    }
}
