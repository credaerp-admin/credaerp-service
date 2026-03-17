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

class SalesReturnLogicTest {

    private SaleDAO saleDAO;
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

        saleDAO = new SaleDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedSessionManager.close();
        mockedTenantContext.close();
    }

    @Test
    void testSaveReturn_CreditSale_BalanceDeduction() throws SQLException {
        // Setup SaleReturn
        SaleReturn sr = new SaleReturn();
        sr.setSalesId(101);
        sr.setNetAmount(new BigDecimal("200.00"));
        sr.setTotalAmount(new BigDecimal("180.00"));
        sr.setTaxAmount(new BigDecimal("20.00"));
        sr.setReturnDate(LocalDateTime.now());
        
        SaleReturnItem item = new SaleReturnItem();
        item.setItemId(1);
        item.setBatchNo("B123");
        item.setQuantity(2);
        item.setNetAmount(new BigDecimal("200.00"));
        sr.setItems(Collections.singletonList(item));

        // Mock Credit Sale Check
        ResultSet mockRsCredit = mock(ResultSet.class);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet, mockRsCredit);
        // First query is for invoice counter in generateSequentialInvoiceNo (called inside saveReturn if returnNo is null)
        when(mockResultSet.next()).thenReturn(false); // No existing counter, will insert
        
        // Mock the check for Credit sale (sqlCheckCredit)
        when(mockRsCredit.next()).thenReturn(true);
        when(mockRsCredit.getInt("customer_id")).thenReturn(50);
        when(mockRsCredit.getString("payment_mode")).thenReturn("Credit");

        // Execute
        boolean result = saleDAO.saveReturn(sr, false);

        // Verify
        assertTrue(result);
        verify(mockConnection, atLeastOnce()).setAutoCommit(false);
        // 1 commit in generateSequentialInvoiceNo, 1 commit in saveReturn
        verify(mockConnection, times(2)).commit();
        
        // Verify customer balance deduction
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(eq(1), eq(new BigDecimal("200.00")));
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(2), eq(50));
        
        // Verify stock update (quantity is added back)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(2)); // batch qty increase
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(2)); // item stock increase
    }

    @Test
    void testSaveReturn_PartialReturn_StatusUpdate() throws SQLException {
        SaleReturn sr = new SaleReturn();
        sr.setSalesId(101);
        sr.setNetAmount(new BigDecimal("50.00"));
        sr.setReturnDate(LocalDateTime.now());
        sr.setItems(Collections.singletonList(new SaleReturnItem()));

        // Mock sequence and credit check
        ResultSet mockRsCredit = mock(ResultSet.class);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet, mockRsCredit);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt("last_number")).thenReturn(10);
        
        when(mockRsCredit.next()).thenReturn(true);
        when(mockRsCredit.getString("payment_mode")).thenReturn("Cash");

        // Execute partial return
        boolean result = saleDAO.saveReturn(sr, true);

        assertTrue(result);
        // Verify invoice status updated to "Partial Return"
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(1), eq("Partial Return"));
    }
}
