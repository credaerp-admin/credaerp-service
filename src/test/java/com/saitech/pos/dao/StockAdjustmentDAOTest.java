package com.saitech.pos.dao;

import com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Collections;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class StockAdjustmentDAOTest {

    private ItemDAO itemDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1, 1, 1});

        itemDAO = new ItemDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSaveStockAdjustments_Success() throws SQLException {
        // Setup adjustment item
        AdjustmentItem item = new AdjustmentItem();
        item.setBatchId(501);
        item.setItemId(10);
        item.setSystemStock(100);
        item.setPhysicalStock(110);
        item.setDifference(10); // Addition

        // Execute
        boolean result = itemDAO.saveStockAdjustments(
                Collections.singletonList(item), 
                "Stock take", 
                "REF-001", 
                1
        );

        // Verify
        assertTrue(result);
        verify(mockConnection, atLeastOnce()).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Verify batch update (+10 difference)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(10));
        
        // Verify master update (+10 difference)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(10));
        
        // Verify logging
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(6), eq("Stock take"));
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(7), eq("REF-001"));
    }

    @Test
    void testSaveStockAdjustments_Reduction() throws SQLException {
        AdjustmentItem item = new AdjustmentItem();
        item.setBatchId(501);
        item.setItemId(10);
        item.setSystemStock(100);
        item.setPhysicalStock(90);
        item.setDifference(-10); // Reduction

        boolean result = itemDAO.saveStockAdjustments(
                Collections.singletonList(item), 
                "Damage", 
                "DMG-01", 
                1
        );

        assertTrue(result);
        // Verify both batch and master use relative difference (-10)
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(-10));
    }

    @Test
    void testSaveStockAdjustments_RejectsNegativePhysicalStock() throws SQLException {
        AdjustmentItem item = new AdjustmentItem();
        item.setBatchId(501);
        item.setItemId(10);
        item.setSystemStock(100);
        item.setPhysicalStock(-5);
        item.setDifference(-105);

        boolean result = itemDAO.saveStockAdjustments(
                Collections.singletonList(item),
                "Bad Count",
                "NEG-01",
                1
        );

        assertFalse(result);
        verify(mockConnection, never()).commit();
        verify(mockPreparedStatement, never()).executeBatch();
    }
}
