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
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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
        
        // Consistent mock behavior for connection/prepared statement
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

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
        // Sequence next() calls for TWO distinct queries (getIds and loadItems)
        when(mockResultSet.next()).thenReturn(true, false, true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("Paracetamol");
        when(mockResultSet.getBigDecimal("mrp")).thenReturn(new BigDecimal("10.00"));

        List<Item> results = itemDAO.searchItems("Para");

        assertFalse(results.isEmpty());
        assertEquals("Paracetamol", results.get(0).getName());
        verify(mockPreparedStatement, atLeastOnce()).setString(anyInt(), eq("para"));
        verify(mockPreparedStatement, atLeastOnce()).setInt(anyInt(), eq(20)); // LIMIT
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
    void testGetExpiringSoonBatches_WithLimit() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        List<ItemBatch> batches = itemDAO.getExpiringSoonBatches(30, 12);

        assertTrue(batches.isEmpty());
        verify(mockPreparedStatement).setInt(4, 12);
    }

    @Test
    void testGetBatchesForAdjustment_WithQueryAndLimit() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(false);

        List<com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem> batches =
                itemDAO.getBatchesForAdjustment("para", 250);

        assertTrue(batches.isEmpty());
        verify(mockPreparedStatement).setInt(1, 1);
        verify(mockPreparedStatement).setString(2, "%para%");
        verify(mockPreparedStatement).setString(3, "%para%");
        verify(mockPreparedStatement).setInt(4, 1);
        verify(mockPreparedStatement).setString(5, "%para%");
        verify(mockPreparedStatement).setString(6, "%para%");
        verify(mockPreparedStatement).setString(7, "%para%");
        verify(mockPreparedStatement).setInt(8, 250);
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

    @Test
    void testSaveItem_NormalizesMissingRatio() throws SQLException {
        Item item = new Item();
        item.setName("Ratio Missing");
        item.setMrp(new BigDecimal("5.00"));
        item.setPurchaseRate(BigDecimal.ONE);
        item.setSellingRate(new BigDecimal("6.00"));
        item.setRatio(null);

        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(42);

        boolean success = itemDAO.saveItem(item);

        assertTrue(success);
        assertEquals(BigDecimal.ONE, item.getRatio());
        verify(mockPreparedStatement).setBigDecimal(17, BigDecimal.ONE);
    }

    @Test
    void medicineDuplicateIdentityIncludesPackAndNetContent() throws SQLException {
        when(mockResultSet.next()).thenReturn(false);

        boolean duplicate = itemDAO.existsByNameAndManufacturer(
                "Cough Syrup", 7, new BigDecimal("1"), "250 ml", 0);

        assertFalse(duplicate);
        verify(mockPreparedStatement).setBigDecimal(3, BigDecimal.ONE);
        verify(mockPreparedStatement).setString(4, "250 ml");
    }

    @Test
    void applyReservedQuantityToBatchesRemovesReservedStockFifo() {
        ItemBatch first = new ItemBatch();
        first.setId(1);
        first.setBatchNo("A");
        first.setExpiryDate(LocalDate.of(2026, 6, 30));
        first.setQuantity(3);

        ItemBatch second = new ItemBatch();
        second.setId(2);
        second.setBatchNo("B");
        second.setExpiryDate(LocalDate.of(2026, 7, 31));
        second.setQuantity(4);

        List<ItemBatch> adjusted = ItemDAO.applyReservedQuantityToBatches(List.of(first, second), 5);

        assertEquals(1, adjusted.size());
        assertEquals("B", adjusted.get(0).getBatchNo());
        assertEquals(2, adjusted.get(0).getQuantity());
    }

    @Test
    void applyReservedQuantityToBatchesPreservesBatchPackSize() {
        ItemBatch batch = new ItemBatch();
        batch.setId(1);
        batch.setBatchNo("A");
        batch.setQuantity(20);
        batch.setPackSize(new BigDecimal("10"));

        List<ItemBatch> adjusted = ItemDAO.applyReservedQuantityToBatches(List.of(batch), 5);

        assertEquals(1, adjusted.size());
        assertEquals(15, adjusted.get(0).getQuantity());
        assertEquals(new BigDecimal("10"), adjusted.get(0).getPackSize());
    }

    @Test
    void applyReservedQuantityToBatchesHonorsExactBatchReservationsBeforeFifo() {
        ItemBatch first = new ItemBatch();
        first.setId(10);
        first.setBatchNo("EARLY");
        first.setExpiryDate(LocalDate.of(2026, 5, 31));
        first.setQuantity(5);

        ItemBatch second = new ItemBatch();
        second.setId(20);
        second.setBatchNo("ORDERED");
        second.setExpiryDate(LocalDate.of(2026, 8, 31));
        second.setQuantity(4);

        List<ItemBatch> adjusted = ItemDAO.applyReservedQuantityToBatches(
                List.of(first, second),
                Map.of(20, 3),
                4);

        assertEquals(2, adjusted.size());
        assertEquals("EARLY", adjusted.get(0).getBatchNo());
        assertEquals(4, adjusted.get(0).getQuantity());
        assertEquals("ORDERED", adjusted.get(1).getBatchNo());
        assertEquals(1, adjusted.get(1).getQuantity());
    }
}
