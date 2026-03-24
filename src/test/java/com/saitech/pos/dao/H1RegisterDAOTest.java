package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class H1RegisterDAOTest {

    private H1RegisterDAO h1RegisterDAO;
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

        h1RegisterDAO = new H1RegisterDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetH1Register() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getTimestamp("invoice_date")).thenReturn(Timestamp.valueOf(LocalDateTime.now()));
        when(mockResultSet.getString("invoice_no")).thenReturn("INV-001");
        when(mockResultSet.getString("item_name")).thenReturn("Tramadol");
        when(mockResultSet.getString("schedule_name")).thenReturn("H1");
        when(mockResultSet.getString("batch_no")).thenReturn("B1");
        when(mockResultSet.getInt("quantity")).thenReturn(10);
        when(mockResultSet.getString("customer_name")).thenReturn("Patient");
        when(mockResultSet.getString("customer_phone")).thenReturn("9999999999");
        when(mockResultSet.getString("customer_address")).thenReturn("Indore");
        when(mockResultSet.getString("doctor_name")).thenReturn("Dr. Shah");

        List<Map<String, Object>> results = h1RegisterDAO.getH1Records(LocalDateTime.now().minusDays(30), LocalDateTime.now());

        assertFalse(results.isEmpty());
        assertEquals("Tramadol", results.get(0).get("item_name"));
    }
}
