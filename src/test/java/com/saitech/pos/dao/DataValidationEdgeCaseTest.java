package com.saitech.pos.dao;

import com.saitech.pos.model.Item;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DataValidationEdgeCaseTest {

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
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

        itemDAO = new ItemDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSaveItem_ExtremelyLongName() throws SQLException {
        Item item = new Item();
        // Generate a 1000-character name
        StringBuilder longName = new StringBuilder();
        for (int i = 0; i < 100; i++) longName.append("VeryLongName");
        item.setName(longName.toString());
        item.setMrp(new BigDecimal("100.00"));

        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(999);

        boolean success = itemDAO.saveItem(item);
        
        assertTrue(success);
        verify(mockPreparedStatement).setString(eq(1), eq(longName.toString()));
    }

    @Test
    void testSaveItem_SpecialCharacters() throws SQLException {
        Item item = new Item();
        item.setName("Med; DROP TABLE item; --"); // SQL injection attempt (should be escaped by PreparedStatement)
        item.setMrp(new BigDecimal("100.00"));

        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true);

        boolean success = itemDAO.saveItem(item);
        
        assertTrue(success);
        verify(mockPreparedStatement).setString(eq(1), eq("Med; DROP TABLE item; --"));
    }

    @Test
    void testSaveItem_NullValidation() {
        Item item = new Item();
        item.setName(null); // Invalid
        
        boolean success = itemDAO.saveItem(item);
        assertFalse(success, "Should fail validation if name is null");
    }
}
