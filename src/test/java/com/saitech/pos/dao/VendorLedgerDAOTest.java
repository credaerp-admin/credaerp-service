package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.model.VendorLedgerEntry;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

public class VendorLedgerDAOTest {
    private VendorLedgerDAO ledgerDAO;
    private VendorPaymentDAO paymentDAO;
    private VendorDAO vendorDAO;

    @BeforeEach
    void setUp() {
        TenantContext.setCurrentTenantId(1);
        ledgerDAO = new VendorLedgerDAO();
        paymentDAO = new VendorPaymentDAO();
        vendorDAO = new VendorDAO();
    }

    @Test
    void testAdvancePaymentLifecycle() throws SQLException {
        int vendorId = 2; // Our test vendor

        // 1. Record Advance
        VendorPayment payment = new VendorPayment();
        payment.setVendorId(vendorId);
        payment.setPaymentDate(LocalDate.now());
        payment.setAmount(new BigDecimal("1000.00"));
        payment.setPaymentMode("Cash");
        payment.setNotes("Audit Test Advance");

        boolean saved = paymentDAO.savePayment(payment);
        assertTrue(saved, "Payment should be saved even without invoices");

        // 2. Verify Ledger
        BigDecimal balance = ledgerDAO.getClosingBalance(vendorId);
        assertEquals(new BigDecimal("-1000.00"), balance, "Balance should be -1000 (Advance)");

        // 3. Verify Vendor Master
        BigDecimal masterBalance = vendorDAO.getVendorById(vendorId).getOutstandingBalance();
        assertEquals(new BigDecimal("-1000.00"), masterBalance, "Master balance should sync with ledger");
    }
}
