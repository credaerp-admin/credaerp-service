package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class DayClosureDAOTest {

    private DayClosureDAO dayClosureDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;

    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws Exception {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);

        dayClosureDAO = new DayClosureDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void getLatestClosureActualCashOnOrBeforeReturnsAmountForTargetDate() throws Exception {
        LocalDate targetDate = LocalDate.of(2026, 4, 19);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getBigDecimal("actual_cash_counted")).thenReturn(new BigDecimal("1540.50"));

        BigDecimal amount = dayClosureDAO.getLatestClosureActualCashOnOrBefore(targetDate);

        assertEquals(new BigDecimal("1540.50"), amount);
        verify(mockPreparedStatement).setInt(1, 1);
        verify(mockPreparedStatement).setDate(2, Date.valueOf(targetDate));
    }

    @Test
    void getLatestClosureActualCashOnOrBeforeReturnsZeroWhenNoClosedShiftExists() throws Exception {
        when(mockResultSet.next()).thenReturn(false);

        BigDecimal amount = dayClosureDAO.getLatestClosureActualCashOnOrBefore(LocalDate.of(2026, 4, 19));

        assertEquals(BigDecimal.ZERO, amount);
    }
}
