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

        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockResultSet.next()).thenReturn(true, true, true, true, false, true);
        when(mockResultSet.getBigDecimal("outstanding_balance")).thenReturn(new BigDecimal("500.00"));
        when(mockResultSet.getBigDecimal("balance_amount")).thenReturn(new BigDecimal("500.00"));
        when(mockResultSet.getBigDecimal(1)).thenReturn(new BigDecimal("500.00"), BigDecimal.ZERO);
        when(mockResultSet.getInt("id")).thenReturn(77);

        boolean success = vendorPaymentDAO.savePayment(payment);
        
        assertTrue(success);
        assertEquals(301, payment.getId());
        verify(mockConnection).commit();
        verify(mockPreparedStatement, atLeast(3)).executeUpdate();
    }

    @Test
    void testSavePayment_DatabaseError() throws SQLException {
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, true);
        when(mockResultSet.getBigDecimal("outstanding_balance")).thenReturn(new BigDecimal("100.00"));
        when(mockResultSet.getBigDecimal(1)).thenReturn(new BigDecimal("100.00"));
        when(mockPreparedStatement.executeUpdate()).thenThrow(new SQLException("Persistence error"));
        
        VendorPayment payment = new VendorPayment();
        payment.setVendorId(20);
        payment.setAmount(new BigDecimal("100.00"));
        payment.setPaymentDate(LocalDate.now());

        boolean success = vendorPaymentDAO.savePayment(payment);
        assertFalse(success);
    }
}
