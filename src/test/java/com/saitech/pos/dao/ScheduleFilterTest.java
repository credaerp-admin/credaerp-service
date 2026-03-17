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

class ScheduleFilterTest {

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
        
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);

        h1RegisterDAO = new H1RegisterDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetH1Records_FilteringLogic() throws SQLException {
        LocalDateTime start = LocalDateTime.now().minusDays(1);
        LocalDateTime end = LocalDateTime.now();

        // Mock a single H1 record
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getTimestamp("invoice_date")).thenReturn(Timestamp.valueOf(LocalDateTime.now()));
        when(mockResultSet.getString("item_name")).thenReturn("Alprazolam");
        when(mockResultSet.getString("schedule_name")).thenReturn("H1");
        when(mockResultSet.getInt("quantity")).thenReturn(10);

        List<Map<String, Object>> records = h1RegisterDAO.getH1Records(start, end);

        assertFalse(records.isEmpty());
        Map<String, Object> record = records.get(0);
        assertEquals("Alprazolam", record.get("item_name"));
        assertEquals("H1", record.get("schedule_name"));
        
        // Verify time parameters
        verify(mockPreparedStatement).setTimestamp(1, Timestamp.valueOf(start));
        verify(mockPreparedStatement).setTimestamp(2, Timestamp.valueOf(end));
    }

    @Test
    void testGetH1Records_EmptyOnNoMatch() throws SQLException {
        when(mockResultSet.next()).thenReturn(false);
        List<Map<String, Object>> records = h1RegisterDAO.getH1Records(LocalDateTime.now(), LocalDateTime.now());
        assertTrue(records.isEmpty());
    }
}
