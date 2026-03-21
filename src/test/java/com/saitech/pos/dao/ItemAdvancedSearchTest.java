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
        // Mock finding 2 items from the indexed prefix search path.
        when(mockResultSet.next()).thenReturn(true, true, false);
        when(mockResultSet.getString("name")).thenReturn("Paracetamol", "Panadol");
        when(mockResultSet.getString("brand_name")).thenReturn("GSK", "GSK");
        when(mockResultSet.getString("category_name")).thenReturn("Medicine", "Medicine");

        List<Item> results = itemDAO.searchItems("Para");
        
        assertEquals(2, results.size());
        assertEquals("Paracetamol", results.get(0).getName());
        
        verify(mockPreparedStatement, atLeastOnce()).setInt(eq(1), eq(1));
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(2), eq("Para"));
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(3), eq("para%"));
        verify(mockPreparedStatement, atLeastOnce()).setString(eq(8), eq("para%"));
        verify(mockPreparedStatement).setInt(eq(10), eq(20));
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
