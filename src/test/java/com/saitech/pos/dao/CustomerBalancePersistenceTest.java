package com.saitech.pos.dao;

import com.saitech.pos.model.Customer;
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

class CustomerBalancePersistenceTest {

    private CustomerDAO customerDAO;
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
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

        customerDAO = new CustomerDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testUpdateCreditBalance_Persistence() throws SQLException {
        // Mock update success
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        // Execute increase
        boolean result = customerDAO.updateCreditBalance(1, new BigDecimal("100.00"));
        assertTrue(result);
        verify(mockPreparedStatement).setBigDecimal(1, new BigDecimal("100.00"));

        // Execute decrease (negative amount)
        result = customerDAO.updateCreditBalance(1, new BigDecimal("-50.00"));
        assertTrue(result);
        verify(mockPreparedStatement).setBigDecimal(1, new BigDecimal("-50.00"));
    }

    @Test
    void testMapResultSetToCustomer_WithCreditBalance() throws SQLException {
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("Test Customer");
        when(mockResultSet.getBigDecimal("credit_balance")).thenReturn(new BigDecimal("250.75"));

        Customer customer = customerDAO.getCustomerById(1);
        
        assertNotNull(customer);
        assertEquals(new BigDecimal("250.75"), customer.getCreditBalance());
    }

    @Test
    void testUpdateCreditBalance_Failure() throws SQLException {
        when(mockPreparedStatement.executeUpdate()).thenReturn(0);
        
        boolean result = customerDAO.updateCreditBalance(99, new BigDecimal("10.00"));
        assertFalse(result);
    }
}
