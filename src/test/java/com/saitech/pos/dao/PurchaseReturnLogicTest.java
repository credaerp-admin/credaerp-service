package com.saitech.pos.dao;

import com.saitech.pos.model.*;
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
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PurchaseReturnLogicTest {

    private PurchaseReturnDAO purchaseReturnDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<SessionManager> mockedSessionManager;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedSessionManager = mockStatic(SessionManager.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        
        User mockUser = new User();
        mockUser.setId(1);
        mockedSessionManager.when(SessionManager::getCurrentUser).thenReturn(mockUser);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

        purchaseReturnDAO = new PurchaseReturnDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedSessionManager.close();
        mockedTenantContext.close();
    }

    @Test
    void testSaveReturn_VendorBalanceDeduction() throws SQLException {
        // Setup PurchaseReturn
        PurchaseReturn pr = new PurchaseReturn();
        pr.setVendorId(200);
        pr.setReturnDate(LocalDateTime.now());
        pr.setNetAmount(new BigDecimal("500.00"));
        pr.setTotalAmount(new BigDecimal("450.00"));
        pr.setTaxAmount(new BigDecimal("50.00"));
        pr.setPurchaseId(50);
        
        PurchaseReturnItem item = new PurchaseReturnItem();
        item.setPurchaseItemId(501);
        item.setItemId(10);
        item.setBatchNo("BATCH-X");
        item.setQuantity(5);
        item.setNetAmount(new BigDecimal("500.00"));
        pr.setItems(Collections.singletonList(item));

        // Mock sequences: 
        // 1. validateAdjustableQuantities (select quantity)
        // 2. generateSequentialInvoiceNo (select counter)
        // 3. saveReturn (getGeneratedKeys)
        when(mockResultSet.next()).thenReturn(true, false, true); 
        when(mockResultSet.getInt("invoiced_qty")).thenReturn(10);
        when(mockResultSet.getInt("adjusted_qty")).thenReturn(0);
        when(mockResultSet.getInt(1)).thenReturn(999); // returnId
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        // Execute
        int result = purchaseReturnDAO.saveReturn(pr);

        // Verify
        assertTrue(result > 0);
        verify(mockConnection, atLeastOnce()).setAutoCommit(false);
        // Only 1 explicit commit() is called in saveReturn (the sequence generation uses auto-commit)
        verify(mockConnection, times(1)).commit();
        
        // Verify stock deduction (quantity is subtracted)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(5)); 
        
        // Verify vendor balance update check (via mockPreparedStatement)
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(anyInt(), eq(new BigDecimal("500.00")));
    }
}
