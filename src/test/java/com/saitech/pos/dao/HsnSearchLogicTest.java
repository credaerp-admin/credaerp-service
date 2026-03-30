package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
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

class HsnSearchLogicTest {

    private HsnMasterDAO hsnMasterDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);

        hsnMasterDAO = new HsnMasterDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
    }

    @Test
    void testSearch_ByCode() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("hsn_code")).thenReturn("30049099");
        when(mockResultSet.getString("description")).thenReturn("PHARMACEUTICAL PRODUCTS");
        when(mockResultSet.getDouble("cgst")).thenReturn(6.0);
        when(mockResultSet.getDouble("sgst")).thenReturn(6.0);

        List<HsnMasterDAO.HsnCode> results = hsnMasterDAO.search("3004");
        
        assertFalse(results.isEmpty());
        assertEquals("30049099", results.get(0).getHsn());
        assertEquals(6.0, results.get(0).getCgst());
        
        verify(mockPreparedStatement).setString(eq(1), eq("%3004%"));
    }

    @Test
    void testSearch_ByDescription() throws SQLException {
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getString("hsn_code")).thenReturn("30041010");
        when(mockResultSet.getString("description")).thenReturn("PENICILLINS");

        List<HsnMasterDAO.HsnCode> results = hsnMasterDAO.search("PENI");
        
        assertFalse(results.isEmpty());
        assertEquals("30041010", results.get(0).getHsn());
        verify(mockPreparedStatement).setString(eq(1), eq("%PENI%"));
    }
}
