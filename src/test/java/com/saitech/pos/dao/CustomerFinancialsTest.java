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

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class CustomerFinancialsTest {

    private CustomerDAO customerDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        customerDAO = new CustomerDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testUpdateCreditBalance_IncreaseDebt() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        // Simulator credit sale increases balance
        boolean success = customerDAO.updateCreditBalance(1, new BigDecimal("500.00"));

        assertTrue(success);
        verify(mockPreparedStatement).setBigDecimal(eq(1), any(BigDecimal.class));
        verify(mockPreparedStatement).setBigDecimal(eq(2), any(BigDecimal.class));
        verify(mockPreparedStatement).setInt(eq(3), eq(1));
        verify(mockPreparedStatement).setInt(eq(4), eq(1));
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testUpdateCreditBalance_DecreaseDebt() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        // Simulator payment or credit application decreases balance
        boolean success = customerDAO.updateCreditBalance(1, new BigDecimal("200.00").negate());

        assertTrue(success);
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(eq(1), eq(new BigDecimal("-200.00")));
        verify(mockPreparedStatement, atLeastOnce()).setBigDecimal(eq(2), eq(new BigDecimal("-200.00")));
        verify(mockPreparedStatement).executeUpdate();
    }

    @Test
    void testSyncOutstandingBalance_UsesSalesAndCreditsWithoutOpeningBalanceColumn() throws SQLException {
        PreparedStatement queryStatement = mock(PreparedStatement.class);
        PreparedStatement updateStatement = mock(PreparedStatement.class);
        ResultSet resultSet = mock(ResultSet.class);

        when(mockConnection.prepareStatement(anyString())).thenAnswer(invocation -> {
            String sql = invocation.getArgument(0, String.class);
            return sql.startsWith("SELECT") ? queryStatement : updateStatement;
        });
        when(queryStatement.executeQuery()).thenReturn(resultSet);
        when(resultSet.next()).thenReturn(true);
        when(resultSet.getBigDecimal(1)).thenReturn(new BigDecimal("325.00"));
        when(updateStatement.executeUpdate()).thenReturn(1);

        boolean success = customerDAO.syncOutstandingBalance(mockConnection, 1);

        assertTrue(success);
        verify(mockConnection).prepareStatement(argThat(sql -> sql.startsWith("SELECT") && !sql.contains("opening_balance")));
        verify(updateStatement).setBigDecimal(1, new BigDecimal("325.00"));
        verify(updateStatement).setBigDecimal(2, new BigDecimal("325.00"));
        verify(updateStatement).executeUpdate();
    }
}
