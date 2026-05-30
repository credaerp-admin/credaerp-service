package com.saitech.pos.dao;

import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.CustomerLedgerEntry;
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

public class CustomerLedgerDAOTest {
    private CustomerLedgerDAO ledgerDAO;
    private CustomerPaymentDAO paymentDAO;
    private CustomerDAO customerDAO;

    @BeforeEach
    void setUp() throws SQLException {
        TenantContext.setCurrentTenantId(1);
        ledgerDAO = new CustomerLedgerDAO();
        paymentDAO = new CustomerPaymentDAO();
        customerDAO = new CustomerDAO();

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                String sql = "INSERT INTO customer (id, name, phone, current_balance, credit_balance, tenant_id) " +
                             "VALUES (2, 'Audit Test Customer', '1234567890', 0.00, 0.00, 1) " +
                             "ON CONFLICT (id) DO UPDATE SET current_balance = 0.00, credit_balance = 0.00, name = 'Audit Test Customer'";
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
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM customer_payment WHERE notes = 'Audit Test Advance'")) {
                    ps.executeUpdate();
                }
                try (PreparedStatement ps = conn.prepareStatement("DELETE FROM customer_ledger WHERE notes LIKE '%Audit Test Advance%'")) {
                    ps.executeUpdate();
                }
                // Restore test customer balance to ₹0.00
                try (PreparedStatement ps = conn.prepareStatement("UPDATE customer SET current_balance = 0.00, credit_balance = 0.00 WHERE id = 2")) {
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
    void testCustomerAdvancePaymentLifecycle() throws SQLException {
        // We use customer ID 2 for testing (standard test customer in seed data)
        int customerId = 2; 

        // 1. Record Advance from Customer
        CustomerPayment payment = new CustomerPayment();
        payment.setCustomerId(customerId);
        payment.setPaymentDate(LocalDate.now());
        payment.setAmount(new BigDecimal("500.00"));
        payment.setPaymentMode("Cash");
        payment.setNotes("Audit Test Advance");

        boolean saved = paymentDAO.savePayment(payment);
        assertTrue(saved, "Customer payment should be saved as advance");

        // 2. Verify Ledger
        try (Connection conn = DatabaseUtil.getConnection()) {
            BigDecimal balance = ledgerDAO.getCustomerRunningBalance(conn, customerId);
            // Since it's a payment, it's a CREDIT. Receivable (Debit) - Payment (Credit) = -500
            assertEquals(new BigDecimal("-500.0000"), balance.setScale(4), "Balance should be -500 (Advance)");
        }

        // 3. Verify Customer Master
        com.saitech.pos.model.Customer customer = customerDAO.getCustomerById(customerId);
        assertNotNull(customer);
        assertEquals(new BigDecimal("-500.0000"), customer.getCreditBalance().setScale(4), "Customer master balance should sync with ledger");
    }
}
