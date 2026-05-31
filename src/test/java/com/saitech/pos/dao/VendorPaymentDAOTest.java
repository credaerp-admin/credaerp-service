package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.service.GeneralLedgerService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;

class VendorPaymentDAOTest {

    private VendorPaymentDAO vendorPaymentDAO;
    private MockedStatic<DatabaseUtil> mockedDatabaseUtil;
    private MockedStatic<TenantContext> mockedTenantContext;
    private MockedStatic<GeneralLedgerService> mockedGlService;
    
    private Connection mockConnection;
    private PreparedStatement mockPreparedStatement;
    private ResultSet mockResultSet;

    @BeforeEach
    void setUp() throws SQLException {
        mockedDatabaseUtil = mockStatic(DatabaseUtil.class);
        mockedTenantContext = mockStatic(TenantContext.class);
        mockedGlService = mockStatic(GeneralLedgerService.class);

        mockConnection = mock(Connection.class);
        mockPreparedStatement = mock(PreparedStatement.class);
        mockResultSet = mock(ResultSet.class);

        mockedDatabaseUtil.when(DatabaseUtil::getConnection).thenReturn(mockConnection);
        mockedTenantContext.when(TenantContext::getCurrentTenantId).thenReturn(1);

        vendorPaymentDAO = new VendorPaymentDAO();
    }

    @AfterEach
    void tearDown() {
        mockedDatabaseUtil.close();
        mockedTenantContext.close();
        mockedGlService.close();
    }

    @Test
    void testSavePayment_Success() throws SQLException {
        VendorPayment payment = new VendorPayment();
        payment.setVendorId(1);
        payment.setPurchaseInvoiceId(99);
        payment.setPaymentDate(LocalDate.now());
        payment.setAmount(new BigDecimal("1000.00"));
        payment.setPaymentMode("UPI");

        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, true, true, true, true, true, false);
        when(mockResultSet.getBigDecimal("outstanding_balance")).thenReturn(new BigDecimal("1500.00"));
        when(mockResultSet.getInt("vendor_id")).thenReturn(1);
        when(mockResultSet.getBigDecimal("balance_amount")).thenReturn(new BigDecimal("1000.00"));
        when(mockResultSet.getBigDecimal(1)).thenReturn(BigDecimal.ZERO);
        when(mockResultSet.getInt(1)).thenReturn(456);

        boolean success = vendorPaymentDAO.savePayment(payment);

        assertTrue(success);
        assertEquals(456, payment.getId());
        verify(mockConnection).commit();
        verify(mockPreparedStatement, atLeast(3)).executeUpdate();
    }

    @Test
    void testGetPaymentsByVendor() throws SQLException {
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockResultSet.next()).thenReturn(true, false);
        when(mockResultSet.getInt("id")).thenReturn(1);
        when(mockResultSet.getBigDecimal("amount")).thenReturn(new BigDecimal("500.00"));
        when(mockResultSet.getDate("payment_date")).thenReturn(Date.valueOf(LocalDate.now()));
        when(mockResultSet.getTimestamp("created_at")).thenReturn(Timestamp.valueOf(LocalDateTime.now()));

        List<VendorPayment> payments = vendorPaymentDAO.getPaymentsByVendor(1);

        assertFalse(payments.isEmpty());
        assertEquals(new BigDecimal("500.00"), payments.get(0).getAmount());
    }
}
