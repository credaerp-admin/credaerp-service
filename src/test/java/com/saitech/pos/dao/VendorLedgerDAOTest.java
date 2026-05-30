package com.saitech.pos.dao;

import com.saitech.pos.model.VendorPayment;
import com.saitech.pos.model.VendorLedgerEntry;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.LocalDate;

import static org.junit.jupiter.api.Assertions.*;

public class VendorLedgerDAOTest {
    private VendorLedgerDAO ledgerDAO;
    private VendorPaymentDAO paymentDAO;
    private VendorDAO vendorDAO;

    @BeforeEach
    void setUp() throws SQLException {
        TenantContext.setCurrentTenantId(1);
        ledgerDAO = new VendorLedgerDAO();
        paymentDAO = new VendorPaymentDAO();
        vendorDAO = new VendorDAO();

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Ensure vendor 2 exists with outstanding_balance = 0.00
                String sql = "INSERT INTO vendor (id, name, phone, outstanding_balance, tenant_id) " +
                             "VALUES (2, 'Audit Test Vendor', '1234567890', 0.00, 1) " +
                             "ON CONFLICT (id) DO UPDATE SET outstanding_balance = 0.00, name = 'Audit Test Vendor'";
                try (PreparedStatement ps = conn.prepareStatement(sql)) {
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
    }

    @AfterEach
    void tearDown() throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                // Delete test payments and ledger entries created by the test
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM vendor_payment WHERE notes = 'Audit Test Advance'")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM vendor_ledger WHERE notes LIKE '%Audit Test Advance%'")) {
                    ps.executeUpdate();
                }
                // Delete the test vendor
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM vendor WHERE id = 2")) {
                    ps.executeUpdate();
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        }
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
