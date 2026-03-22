package com.saitech.pos.dao;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ItemDAOTest {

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

        itemDAO = new ItemDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSearchItems() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("Paracetamol");
        when(mockResultSet.getBigDecimal("mrp")).thenReturn(new BigDecimal("10.00"));

        List<Item> results = itemDAO.searchItems("Para");

        assertFalse(results.isEmpty());
        assertEquals("Paracetamol", results.get(0).getName());
        verify(mockPreparedStatement, atLeastOnce()).setInt(1, 1);
        verify(mockPreparedStatement, atLeastOnce()).setString(2, "Para");
        verify(mockPreparedStatement, atLeastOnce()).setString(3, "para%");
        verify(mockPreparedStatement).setInt(10, 20);
    }

    @Test
    void testGetBatchesForItem() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(101);
        when(mockResultSet.getString("batch_no")).thenReturn("B123");
        when(mockResultSet.getDate("expiry_date")).thenReturn(Date.valueOf("2026-12-31"));
        when(mockResultSet.getInt("quantity")).thenReturn(50);

        List<ItemBatch> batches = itemDAO.getBatchesForItem(1);

        assertFalse(batches.isEmpty());
        assertEquals("B123", batches.get(0).getBatchNo());
        assertEquals(50, batches.get(0).getQuantity());
    }

    @Test
    void testSaveItem_Update() throws SQLException {
        Item item = new Item();
        item.setId(1);
        item.setName("Test Item");
        item.setMrp(new BigDecimal("5.00"));

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        boolean success = itemDAO.saveItem(item);

        assertTrue(success);
        verify(mockPreparedStatement, atLeast(1)).executeUpdate();
    }
}
