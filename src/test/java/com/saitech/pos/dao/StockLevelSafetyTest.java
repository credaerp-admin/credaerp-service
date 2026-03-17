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
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class StockLevelSafetyTest {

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

        itemDAO = new ItemDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSaveStockAdjustments_ExactZeroReduction() throws SQLException {
        List<AdjustmentItem> list = new ArrayList<>();
        AdjustmentItem item = new AdjustmentItem();
        item.setItemId(1);
        item.setBatchNo("B13");
        item.setDifference(-10); // Deduct 10
        list.add(item);

        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        boolean success = itemDAO.saveStockAdjustments(list, "Testing", "REF001", 1);
        
        assertTrue(success);
        verify(mockConnection).commit();
    }

    @Test
    void testUpdateBatchStock_NegativePreventionPotential() throws SQLException {
        // This test documents the behavior when trying to deduct more than available. 
        // Currently, ItemDAO uses "quantity = quantity + ?" which in SQL might result in negative.
        // We verify that the DAO submits the update as requested.
        
        List<AdjustmentItem> list = new ArrayList<>();
        AdjustmentItem item = new AdjustmentItem();
        item.setItemId(1);
        item.setBatchNo("B13");
        item.setDifference(-1000); // Massive deduction
        list.add(item);

        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        boolean success = itemDAO.saveStockAdjustments(list, "Extreme Deduction", "REF999", 1);
        assertTrue(success);
        
        // Verify the logic sent to DB
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(-1000));
    }
}
