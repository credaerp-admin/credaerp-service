package com.saitech.pos.dao;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDateTime;
import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class TransactionRollbackTest {

    private SaleDAO saleDAO;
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

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        com.saitech.pos.model.User mockUser = new com.saitech.pos.model.User();
        mockUser.setId(1);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

        saleDAO = new SaleDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
    }

    @Test
    void testSaveSale_RollbackOnItemFailure() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setItems(new ArrayList<>());
        
        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setQuantity(5);
        invoice.getItems().add(item);

        // Mock success for invoice insert
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(500); // Invoice ID

        // Simulate failure on the second step (item insertion or stock update)
        // We'll throw an exception on the third call to executeBatch or executeUpdate
        when(mockPreparedStatement.executeBatch()).thenThrow(new SQLException("Batch failure"));

        int invoiceId = saleDAO.saveSale(invoice);
        
        assertEquals(0, invoiceId, "Sale should fail if item processing fails");
        verify(mockConnection, times(2)).setAutoCommit(false);
        verify(mockConnection).rollback();
    }

    @Test
    void testSaveSale_CommitOnSuccess() throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setNetAmount(new BigDecimal("100.00"));
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setItems(new ArrayList<>());
        SaleItem item = new SaleItem();
        item.setItemId(1);
        item.setQuantity(1);
        invoice.getItems().add(item);

        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(500);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        int invoiceId = saleDAO.saveSale(invoice);
        
        assertEquals(500, invoiceId);
        verify(mockConnection, times(2)).setAutoCommit(false);
        verify(mockConnection, times(2)).commit();
    }
}
