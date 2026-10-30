package com.saitech.pos.dao;

import com.saitech.pos.model.Shortage;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.*;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ShortageDAOTest {

    private ShortageDAO shortageDAO;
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

        shortageDAO = new ShortageDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetPendingShortages() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("item_name")).thenReturn("Acetaminophen");
        when(mockResultSet.getTimestamp("created_at")).thenReturn(new Timestamp(System.currentTimeMillis()));

        List<Shortage> shortages = shortageDAO.getPendingShortages();

        assertFalse(shortages.isEmpty());
        assertEquals("Acetaminophen", shortages.get(0).getItemName());
    }

    @Test
    void testAddToShortage() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        shortageDAO.addToShortage(1, 10);

        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testUpdateStatus() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        shortageDAO.updateStatus(1, "Ordered");

        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testGetProcurementHistoryPage() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(2);
        when(mockResultSet.getString("item_name")).thenReturn("Paracetamol");
        when(mockResultSet.getTimestamp("created_at")).thenReturn(new Timestamp(System.currentTimeMillis()));

        List<Shortage> results = shortageDAO.getProcurementHistoryPage("para", 100, 50);

        assertEquals(1, results.size());
        assertEquals("Paracetamol", results.get(0).getItemName());
        verify(mockPreparedStatement).setInt(1, 1);
        verify(mockPreparedStatement).setString(2, "%para%");
        verify(mockPreparedStatement).setString(3, "%para%");
        verify(mockPreparedStatement).setString(4, "%para%");
        verify(mockPreparedStatement).setInt(5, 50);
        verify(mockPreparedStatement).setInt(6, 100);
    }

    @Test
    void testGetProcurementHistoryCount() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(42);

        int count = shortageDAO.getProcurementHistoryCount("po-");

        assertEquals(42, count);
        verify(mockPreparedStatement).setInt(1, 1);
        verify(mockPreparedStatement).setString(2, "%po-%");
        verify(mockPreparedStatement).setString(3, "%po-%");
        verify(mockPreparedStatement).setString(4, "%po-%");
    }

    @Test
    void testUpdateVendor() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        shortageDAO.updateVendor(10, 5);

        verify(mockPreparedStatement).setInt(1, 5);
        verify(mockPreparedStatement).setInt(2, 10);
        verify(mockPreparedStatement).setInt(3, 1);
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testResolvePreferredVendorIdFromPurchases() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(7);

        Integer vendorId = shortageDAO.resolvePreferredVendorId(99);

        assertNotNull(vendorId);
        assertEquals(7, vendorId);
    }
}
