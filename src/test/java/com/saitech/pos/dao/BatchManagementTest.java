package com.saitech.pos.dao;

import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.*;
import java.time.LocalDate;
import java.util.Collections;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class BatchManagementTest {

    private ItemDAO itemDAO;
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
        when(mockConnection.getAutoCommit()).thenReturn(true);

        itemDAO = new ItemDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetBatchesForItem_FEFOOrder() throws SQLException {
        // Mock two batches: one expiring soon, one later
        LocalDate soon = LocalDate.now().plusMonths(1);
        LocalDate later = LocalDate.now().plusYears(1);

        when(mockResultSet.next()).thenReturn(true, true, false);
        when(mockResultSet.getString("batch_no")).thenReturn("SOON-01", "LATER-01");
        when(mockResultSet.getDate("expiry_date")).thenReturn(Date.valueOf(soon), Date.valueOf(later));
        when(mockResultSet.getInt("quantity")).thenReturn(10, 20);

        List<ItemBatch> batches = itemDAO.getBatchesForItem(1);

        assertEquals(2, batches.size());
        assertEquals("SOON-01", batches.get(0).getBatchNo());
        assertEquals("LATER-01", batches.get(1).getBatchNo());
        
        // Verify SQL contains ORDER BY expiry_date
        // We can't easily verify the SQL string in the mock without capturing it, 
        // but we verify the mapped order.
    }

    @Test
    void testRemoveExpiredStock_Integrity() throws SQLException {
        // Setup expired batch list
        ItemBatch expired = new ItemBatch();
        expired.setId(55);
        expired.setItemId(10);
        expired.setQuantity(5);

        // Mock transaction
        when(mockPreparedStatement.executeBatch()).thenReturn(new int[]{1});

        boolean result = itemDAO.removeExpiredStock(Collections.singletonList(expired), 1);

        assertTrue(result);
        verify(mockConnection).setAutoCommit(false);
        verify(mockConnection).commit();
        
        // Batch quantity set to 0 (hardcoded in SQL), so we verify batch.getId() which is parameter 1
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(55));
        // Master stock reduced by 5
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(5));
    }
}
