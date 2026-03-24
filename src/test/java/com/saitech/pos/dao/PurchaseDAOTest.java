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

        purchaseDAO = new PurchaseDAO();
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
        item.setQuantity(100);
        item.setFreeQuantity(10); // 10 free items
        item.setPurchaseRate(new BigDecimal("5.00"));
        item.setMrp(new BigDecimal("7.00"));
        invoice.setItems(Collections.singletonList(item));

        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(1);

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(1, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Verify total stock calculation (qty + freeQty)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(4), eq(110)); // item_batch quantity
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(110)); // item current_stock
        
        // Verify loose/free params in item mapping (params 6 and 7)
        verify(mockPreparedStatement, atLeastOnce()).setInt(6, 0); // loose
        verify(mockPreparedStatement, atLeastOnce()).setInt(7, 10); // free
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
        item.setQuantity(0);
        item.setFreeQuantity(-1);
        item.setPurchaseRate(BigDecimal.ZERO);
        item.setMrp(new BigDecimal("-1.00"));
        item.setDiscountPercent(new BigDecimal("101.00"));
        invoice.setItems(Collections.singletonList(item));

        int result = purchaseDAO.savePurchase(invoice);

        assertEquals(0, result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).rollback();
        verify(mockConnection, never()).commit();
    }
}
