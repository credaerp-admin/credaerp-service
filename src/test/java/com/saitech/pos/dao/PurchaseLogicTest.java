package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.model.User;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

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
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(100); // Generated Invoice ID

        purchaseDAO = new PurchaseDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedSessionManager.close();
    }

    @Test
    void testSavePurchase_Flow() throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setVendorId(10);
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("1000.00"));
        invoice.setTaxAmount(new BigDecimal("180.00"));
        invoice.setNetAmount(new BigDecimal("1180.00"));
        invoice.setPaymentStatus("Unpaid");

        List<PurchaseItem> items = new ArrayList<>();
        PurchaseItem item = new PurchaseItem();
        item.setItemId(1);
        item.setBatchNo("B1");
        item.setQuantity(10);
        item.setFreeQuantity(2);
        item.setPurchaseRate(new BigDecimal("100.00"));
        item.setMrp(new BigDecimal("150.00"));
        item.setNetAmount(new BigDecimal("1180.00"));
        items.add(item);
        invoice.setItems(items);

        int resultId = purchaseDAO.savePurchase(invoice);

        assertEquals(100, resultId);
        
        // Verify Transactions
        verify(mockConnection, times(2)).setAutoCommit(false);
        // 1 commit in generateSequentialInvoiceNo, 1 commit in savePurchase
        verify(mockConnection, times(2)).commit();
        
        // Verify Batch Upsert (Total stock check: 10 + 2 = 12)
        // psBatch is the 3rd or 4th statement prepared depending on logic
        // We verify that setInt(4, 12) was called for batch quantity
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(4), eq(12)); 
        
        // Verify Vendor Balance Update (NET amount 1180)
        // This is called via vendorDAO.updateOutstandingBalance which gets its own connection/statement typically
        // but if it uses the same transaction, we'd see another ps.
        // In current implementation, PurchaseDAO takes its own connection and calls vendorDAO.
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
