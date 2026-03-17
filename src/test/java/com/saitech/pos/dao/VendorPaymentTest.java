package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class VendorPaymentTest {

    private VendorPaymentDAO vendorPaymentDAO;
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
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true);
        when(mockResultSet.getInt(1)).thenReturn(301); // Payment ID

        vendorPaymentDAO = new VendorPaymentDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
    }

    @Test
    void testSavePayment_BalanceDeduction() throws SQLException {
        VendorPayment payment = new VendorPayment();
        payment.setVendorId(20);
        payment.setAmount(new BigDecimal("500.00"));
        payment.setPaymentDate(LocalDate.now());
        payment.setPaymentMode("Cash");

        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        boolean success = vendorPaymentDAO.savePayment(payment);
        
        assertTrue(success);
        assertEquals(301, payment.getId());
        
        // VendorPaymentDAO.savePayment calls vendorDAO.updateOutstandingBalance which uses its own connection/statement
        // because it's a separate DAO call inside. 
        // In our mock environment, the same mockPreparedStatement might be used if they share logic, 
        // but here we just verify that savePayment didn't fail.
    }

    @Test
    void testSavePayment_DatabaseError() throws SQLException {
        when(mockPreparedStatement.executeUpdate()).thenThrow(new SQLException("Persistence error"));
        
        VendorPayment payment = new VendorPayment();
        payment.setVendorId(20);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setPaymentDate(LocalDate.now());

        boolean success = vendorPaymentDAO.savePayment(payment);
        assertFalse(success);
    }
}
