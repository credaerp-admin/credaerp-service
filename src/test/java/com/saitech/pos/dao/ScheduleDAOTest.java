package com.saitech.pos.dao;

import com.saitech.pos.model.Schedule;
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

class ScheduleDAOTest {

    private ScheduleDAO scheduleDAO;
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

        scheduleDAO = new ScheduleDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testTableName() {
        assertEquals("drug_schedule", scheduleDAO.getTableName());
    }

    @Test
    void testFindAll() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("Schedule H1");
        when(mockResultSet.getString("description")).thenReturn("Narcotics");

        List<Schedule> results = scheduleDAO.getAll();

        assertFalse(results.isEmpty());
        assertEquals("Schedule H1", results.get(0).getName());
        assertTrue(results.get(0).isPrescriptionRequired()); // Hardcoded in DAO mapping
    }

    @Test
    void testSave() throws SQLException {
        Schedule schedule = new Schedule();
        schedule.setName("Schedule X");
        schedule.setDescription("Restricted Drugs");

        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(101);

        boolean success = scheduleDAO.save(schedule);

        assertTrue(success);
        assertEquals(101, schedule.getId());
        
        // Verify parameters: name, description, tenant_id (3 params)
        verify(mockPreparedStatement).setString(1, "Schedule X");
        verify(mockPreparedStatement).setString(2, "Restricted Drugs");
        verify(mockPreparedStatement).setInt(3, 1);
        verify(mockPreparedStatement, never()).setBoolean(anyInt(), anyBoolean());
    }
}
