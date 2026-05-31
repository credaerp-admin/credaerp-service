package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.service.GeneralLedgerService;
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
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

class VendorPaymentTest {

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

        // VendorPaymentDAO saves previousAutoCommit then sets false
        when(mockConnection.getAutoCommit()).thenReturn(true);
        when(mockConnection.prepareStatement(anyString())).thenReturn(mockPreparedStatement);
        when(mockConnection.prepareStatement(anyString(), anyInt())).thenReturn(mockPreparedStatement);
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

        // Mock GL service so it doesn't execute real queries through the mock connection
        mockedGlService.when(() -> GeneralLedgerService.tryPostVendorPaymentVoucher(
                any(Connection.class), anyInt(), any(LocalDate.class), any(BigDecimal.class), anyString()))
                .then(invocation -> null); // void static — do nothing

        vendorPaymentDAO = new VendorPaymentDAO();
    }

    @AfterEach
    void tearDown() {
        mockedGlService.close();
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

        // Query sequence executed by VendorPaymentDAO.savePayment():
        //  1. validateVendorPayment → getVendorOutstandingBalance → SELECT outstanding_balance
        //  2. validateVendorPayment → getVendorOpenInvoiceBalance → SELECT SUM(balance_amount)
        //  3. INSERT vendor_payment (executeUpdate)
        //  4. getGeneratedKeys → rs.next=true → getInt(1)=301
        //  5. allocateAcrossPendingInvoices → SELECT id, balance_amount (no open invoices → false)
        //  6. VendorLedgerDAO.postEntry → INSERT (mocked via executeUpdate)
        //  7. syncVendorOutstandingBalance → VendorDAO.syncOutstandingBalance (SELECT + UPDATE)
        when(mockPreparedStatement.executeQuery()).thenReturn(mockResultSet);
        when(mockPreparedStatement.executeUpdate()).thenReturn(1);

        // next() sequence:
        //  1. validateVendorPayment -> getVendorOutstandingBalance -> true
        //  2. validateVendorPayment -> getVendorOpenInvoiceBalance -> true
        //  3. savePayment -> getGeneratedKeys -> true
        //  4. savePayment -> allocateAcrossPendingInvoices -> false (no pending invoices)
        //  5. savePayment -> syncVendorOutstandingBalance -> true (from running balance query)
        //  6. fallback / done -> false
        when(mockResultSet.next()).thenReturn(true, true, true, false, true, false);
        when(mockResultSet.getBigDecimal("outstanding_balance")).thenReturn(new BigDecimal("500.00"));
        when(mockResultSet.getBigDecimal(1)).thenReturn(new BigDecimal("500.00"), new BigDecimal("500.00"));
        when(mockResultSet.getInt(1)).thenReturn(301);       // generated payment ID

        // VendorLedgerDAO.postEntry calls executeUpdate + getGeneratedKeys
        when(mockPreparedStatement.getGeneratedKeys()).thenReturn(mockResultSet);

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
