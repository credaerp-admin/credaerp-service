package com.saitech.pos.dao;

import com.saitech.pos.model.Customer;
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

class CustomerDAOTest {

    private CustomerDAO customerDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<CompanySettingsDAO> mockedCompanySettingsDAO;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedCompanySettingsDAO = mockStatic(CompanySettingsDAO.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);
        mockedCompanySettingsDAO.when(CompanySettingsDAO::getCachedSettings)
                .thenReturn(new com.saitech.pos.model.CompanySettings());

        customerDAO = new CustomerDAO();
    }

    @AfterEach
    void tearDown() {
        mockedCompanySettingsDAO.close();
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSearchCustomers() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getString("name")).thenReturn("John Doe");
        when(mockResultSet.getString("phone")).thenReturn("1234567890");

        List<Customer> results = customerDAO.searchCustomers("John");

        assertFalse(results.isEmpty());
        assertEquals("John Doe", results.get(0).getName());
        verify(mockPreparedStatement).setString(1, "%John%");
    }

    @Test
    void testSaveCustomer_New() throws SQLException {
        Customer customer = new Customer();
        customer.setName("New Customer");
        customer.setPhone("9876543210");

        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(101);

        boolean success = customerDAO.saveCustomer(customer);

        assertTrue(success);
        assertEquals(101, customer.getId());
    }

    @Test
    void testGetCustomersPageSelectsCustomerTypeAndCreditPeriodDays() throws SQLException {
        org.mockito.ArgumentCaptor<String> sqlCaptor = org.mockito.ArgumentCaptor.forClass(String.class);
        when(mockConnection.prepareStatement(sqlCaptor.capture())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(55);
        when(mockResultSet.getString("name")).thenReturn("Saikat Wholesale");
        when(mockResultSet.getString("customer_type")).thenReturn("WHOLESALE");
        when(mockResultSet.getInt("credit_period_days")).thenReturn(30);

        List<Customer> page = customerDAO.getCustomersPage(null, 0, 20);

        assertEquals(1, page.size());
        assertEquals("WHOLESALE", page.get(0).getCustomerType());
        assertEquals(30, page.get(0).getCreditPeriodDays());
        assertTrue(sqlCaptor.getValue().contains("customer_type"));
        assertTrue(sqlCaptor.getValue().contains("credit_period_days"));
    }
}
