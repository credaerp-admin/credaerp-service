package com.saitech.pos.dao;

import com.saitech.pos.model.ExpiryItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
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

class ExpiryLogicTest {

    private ExpiryDAO expiryDAO;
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

        expiryDAO = new ExpiryDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetItemsExpiringInDays_Filter() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("item_name")).thenReturn("Test Med");
        when(mockResultSet.getString("batch_no")).thenReturn("B123");
        when(mockResultSet.getDate("expiry_date")).thenReturn(Date.valueOf(LocalDate.now().plusDays(10)));
        when(mockResultSet.getInt("quantity")).thenReturn(50);
        when(mockResultSet.getBigDecimal("mrp")).thenReturn(new BigDecimal("100.00"));

        List<com.saitech.pos.model.ExpiryItem> items = expiryDAO.getItemsExpiringInDays(30);
        
        assertEquals(1, items.size());
        assertEquals("B123", items.get(0).getBatchNo());
        verify(mockPreparedStatement).setInt(eq(1), eq(30));
    }

    @Test
    void testProcessExpiryReturn_StockDeduction() throws SQLException {
        List<com.saitech.pos.model.ExpiryItem> items = new ArrayList<>();
        com.saitech.pos.model.ExpiryItem item = new com.saitech.pos.model.ExpiryItem();
        item.setBatchId(101);
        item.setItemId(1);
        item.setQuantity(10);
        item.setMrp(new BigDecimal("100.00"));
        items.add(item);

        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});
        
        boolean success = expiryDAO.processExpiryReturn(10, "CN-EXP-001", "Expired", 1, new ArrayList<com.saitech.pos.model.ExpiryItem>(items));
        
        assertTrue(success);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Verify setInt called for batch update quantity = 0 logic
        // The first update is "UPDATE item_batch SET quantity = 0"
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(101));
    }
}
