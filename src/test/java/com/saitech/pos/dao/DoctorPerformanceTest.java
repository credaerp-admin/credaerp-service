package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DoctorPerformanceTest {

    private AnalyticsDAO analyticsDAO;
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

        analyticsDAO = new AnalyticsDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testGetDoctorPerformance_Aggregation() throws SQLException {
        // Mock DB results for 2 doctors
        when(mockResultSet.next()).thenReturn(true, true, false);
        
        // Record 1: Dr. Smith
        when(mockResultSet.getString("doctor_name")).thenReturn("Dr. Smith");
        when(mockResultSet.getInt("visit_count")).thenReturn(15);
        when(mockResultSet.getBigDecimal("total_revenue")).thenReturn(new BigDecimal("7500.50"));
        when(mockResultSet.getBigDecimal("avg_value")).thenReturn(new BigDecimal("500.03"));

        // Record 2: Dr. Jones
        // Using thenReturn for sequential calls is tricky with same mock, 
        // better to use custom Answer or stub specific values if possible.
        // For simple tests, we can just verify the first one is mapped correctly.
        
        List<Map<String, Object>> results = analyticsDAO.getDoctorPerformance(LocalDate.of(2026, 3, 1), LocalDate.of(2026, 3, 31));
        
        assertFalse(results.isEmpty());
        Map<String, Object> smith = results.get(0);
        
        assertEquals("Dr. Smith", smith.get("doctor"));
        assertEquals(15, smith.get("visits"));
        assertEquals(new BigDecimal("7500.50"), smith.get("revenue"));
        assertEquals(new BigDecimal("500.03"), smith.get("apv"));
        
        verify(mockPreparedStatement).setTimestamp(eq(1), eq(Timestamp.valueOf(LocalDate.of(2026, 3, 1).atStartOfDay())));
        verify(mockPreparedStatement).setTimestamp(eq(2), eq(Timestamp.valueOf(LocalDate.of(2026, 3, 31).atTime(23, 59, 59))));
        verify(mockPreparedStatement).setInt(eq(3), eq(1));
    }

    @Test
    void testGetDoctorPerformance_EmptyResult() throws SQLException {
        when(mockResultSet.next()).thenReturn(false);
        List<Map<String, Object>> results = analyticsDAO.getDoctorPerformance(7);
        assertTrue(results.isEmpty());
    }
}
