package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.*;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class ExpiryDAOTest {

    private ExpiryDAO expiryDAO;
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

        expiryDAO = new ExpiryDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetExpiredItems() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("batch_no")).thenReturn("EXP123");
        when(mockResultSet.getDate("expiry_date")).thenReturn(Date.valueOf(LocalDate.now().minusDays(1)));

        List<com.saitech.pos.controller.ExpiryIssueController.ExpiryItem> results = expiryDAO.getExpiredItems();

        assertFalse(results.isEmpty());
        assertEquals("EXP123", results.get(0).getBatchNo());
    }

    @Test
    void testGetItemsExpiringInDays() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(2);
        when(mockResultSet.getString("batch_no")).thenReturn("SOON123");
        when(mockResultSet.getDate("expiry_date")).thenReturn(Date.valueOf(LocalDate.now().plusDays(10)));

        List<com.saitech.pos.controller.ExpiryIssueController.ExpiryItem> results = expiryDAO.getItemsExpiringInDays(30);

        assertFalse(results.isEmpty());
        assertEquals("SOON123", results.get(0).getBatchNo());
    }
}
