package com.saitech.pos.dao;

import com.saitech.pos.model.Item;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ItemAdvancedSearchTest {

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

        itemDAO = new ItemDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSearchItems_MultiFieldMatch() throws SQLException {
        // The optimized search performs two database calls:
        // 1. getInventorySearchPageIds() to get the IDs of matches.
        // 2. loadItemsByIds() to fetch the full object data.
        
        // Setup ResultSets for both calls
        ResultSet mockIdsRs = mock(ResultSet.class);
        ResultSet mockDataRs = mock(ResultSet.class);
        
        // Mock prepareStatement to return the mockPreparedStatement
        // (This is already done in setUp, but we need to ensure executeQuery returns the right RS sequence)
        reset(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockIdsRs, mockDataRs);
        
        // 1st executeQuery (ID search)
        when(mockIdsRs.next()).thenReturn(true, true, false);
        when(mockIdsRs.getInt(1)).thenReturn(101, 102);
        
        // 2nd executeQuery (Data load)
        when(mockDataRs.next()).thenReturn(true, true, false);
        when(mockDataRs.getInt("id")).thenReturn(101, 102);
        when(mockDataRs.getString("name")).thenReturn("Paracetamol", "Panadol");
        when(mockDataRs.getString("brand_name")).thenReturn("GSK", "GSK");
        when(mockDataRs.getString("category_name")).thenReturn("Medicine", "Medicine");

        List<Item> results = itemDAO.searchItems("Para");
        
        assertEquals(2, results.size());
        assertEquals("Paracetamol", results.get(0).getName());
        assertEquals("Panadol", results.get(1).getName());
        
        // Verify multiple query calls
        verify(mockPreparedStatement, times(2)).executeQuery();
    }

    @Test
    void testFindByBarcode_Integrity() throws SQLException {
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getString("name")).thenReturn("Dolo 650");
        when(mockResultSet.getString("barcode")).thenReturn("8901234");

        Item item = itemDAO.findByBarcode("8901234");
        
        assertNotNull(item);
        assertEquals("Dolo 650", item.getName());
        verify(mockPreparedStatement).setString(eq(1), eq("8901234"));
    }
}
