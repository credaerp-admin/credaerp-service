package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class PurchaseDAOTest {

    private PurchaseDAO purchaseDAO;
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
        
        // Common mock behavior for DB interactions
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false, true);
        when(mockResultSet.getInt(1)).thenReturn(1, 501);

        purchaseDAO = new PurchaseDAO();
        // Default to successful batch execution to avoid NPE in ensureBatchUpdateSucceeded
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedSessionManager.close();
        mockedTenantContext.close();
    }

    @Test
    void testSavePurchase_Success() throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PUR-001");
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("500.00"));
        invoice.setNetAmount(new BigDecimal("550.00"));
        invoice.setTaxAmount(new BigDecimal("50.00"));
        
        PurchaseItem item = new PurchaseItem();
        item.setItemId(1);
        item.setBatchNo("B123");
        item.setExpiryDate(LocalDate.now().plusYears(2));
        item.setQuantity(100);
        item.setFreeQuantity(10); // 10 free items
        item.setPurchaseRate(new BigDecimal("5.00"));
        item.setMrp(new BigDecimal("7.00"));
        invoice.setItems(Collections.singletonList(item));

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(1, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Verify total stock calculation (qty + freeQty)
        // Note: item_batch is psBatch, item is psUpdateMaster
        verify(mockPreparedStatement, atLeastOnce()).setInt(anyInt(), eq(110));
    }

    @Test
    void testSavePurchase_RejectsInvalidLineValues() throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PUR-002");
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("0.00"));
        invoice.setNetAmount(new BigDecimal("0.00"));
        invoice.setTaxAmount(BigDecimal.ZERO);

        PurchaseItem item = new PurchaseItem();
        item.setItemId(1);
        item.setBatchNo(" ");
        item.setExpiryDate(LocalDate.now().minusMonths(1)); // Valid date but other fields invalid
        item.setQuantity(0);
        item.setFreeQuantity(-1);
        item.setPurchaseRate(BigDecimal.ZERO);
        item.setMrp(new BigDecimal("-1.00"));
        item.setDiscountPercent(new BigDecimal("101.00"));
        invoice.setItems(Collections.singletonList(item));

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(0, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection, times(1)).rollback(); // Only one rollback from the wrapper
        verify(mockConnection, never()).commit();
    }
}
