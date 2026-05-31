package com.saitech.pos.test.dao;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.test.DayClosureTestBase;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Sale-GL Integration Tests")
public class SaleGlIntegrationTest extends DayClosureTestBase {

    private SaleDAO saleDAO;
    private int testCustomerId;
    private int testItemId;
    private int testBatchId;
    private int testInvoiceId = -1;

    @BeforeEach
    @Override
    public void setupTest() {
        super.setupTest();
        saleDAO = new SaleDAO();
        try {
            createTestUser();
            setupTestData();
        } catch (SQLException e) {
            throw new RuntimeException("Test setup failed", e);
        }
    }

    @AfterEach
    @Override
    public void tearDownTest() {
        try {
            cleanupTestData();
        } catch (SQLException e) {
            // ignore
        }
        super.tearDownTest();
    }

    private void setupTestData() throws SQLException {
        // Setup Customer
        try (Connection conn = DatabaseUtil.getConnection()) {
            String custSql = "INSERT INTO customer (name, phone, tenant_id) VALUES ('Test Customer', '9999999999', ?) "
                           + "ON CONFLICT (tenant_id, phone) WHERE phone IS NOT NULL AND phone <> '' DO UPDATE SET name = EXCLUDED.name RETURNING id";
            try (PreparedStatement ps = conn.prepareStatement(custSql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) testCustomerId = rs.getInt(1);
                }
            }

            // Setup Item
            String itemSql = "INSERT INTO item (name, current_stock, mrp, purchase_rate, selling_rate, tenant_id) VALUES ('Test Item', 100, 150.00, 50.00, 100.00, ?) RETURNING id";
            try (PreparedStatement ps = conn.prepareStatement(itemSql)) {
                ps.setInt(1, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) testItemId = rs.getInt(1);
                }
            }

            // Setup Batch
            String batchSql = "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, mrp, purchase_rate, tenant_id) " +
                              "VALUES (?, 'B001', CURRENT_DATE + 365, 100, 150.00, 50.00, ?) RETURNING id";
            try (PreparedStatement ps = conn.prepareStatement(batchSql)) {
                ps.setInt(1, testItemId);
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) testBatchId = rs.getInt(1);
                }
            }
        }
    }

    private void cleanupTestData() throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection()) {
            if (testInvoiceId > 0) {
                // Remove inventory_ledger entries referencing this invoice's batch
                if (testBatchId > 0) {
                    conn.prepareStatement("DELETE FROM inventory_ledger WHERE batch_id = " + testBatchId).executeUpdate();
                }
                // Remove GL voucher lines then vouchers for this invoice
                conn.prepareStatement(
                    "DELETE FROM gl_voucher_line WHERE voucher_id IN " +
                    "(SELECT id FROM gl_voucher WHERE source_module = 'SALE' AND source_id = " + testInvoiceId + ")"
                ).executeUpdate();
                conn.prepareStatement("DELETE FROM gl_voucher WHERE source_module = 'SALE' AND source_id = " + testInvoiceId).executeUpdate();
                // Delete sale -> cascades to sales_item, sales_payment
                conn.prepareStatement("DELETE FROM sales_invoice WHERE id = " + testInvoiceId).executeUpdate();
            }
            if (testBatchId > 0) conn.prepareStatement("DELETE FROM item_batch WHERE id = " + testBatchId).executeUpdate();
            if (testItemId > 0) conn.prepareStatement("DELETE FROM item WHERE id = " + testItemId).executeUpdate();
            // Leave customer in place since phone is unique and we use ON CONFLICT in setup
        }
    }

    @Test
    @DisplayName("Test: Full Sale -> GL -> Audit -> Inventory Atomic Flow")
    void testSaleToGlIntegrationFlow() throws SQLException {
        TenantContext.setCurrentTenantId(TENANT_ID);

        // 1. Prepare Sale Data
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceNo("INV-TEST-001");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setCustomerId(testCustomerId);
        invoice.setTotalAmount(new BigDecimal("200.00"));
        invoice.setDiscountAmount(BigDecimal.ZERO);
        invoice.setTaxableAmount(new BigDecimal("200.00"));
        invoice.setCgstAmount(new BigDecimal("18.00"));
        invoice.setSgstAmount(new BigDecimal("18.00"));
        invoice.setIgstAmount(BigDecimal.ZERO);
        invoice.setNetAmount(new BigDecimal("236.00"));
        invoice.setPaymentMode("Cash");
        invoice.setCreatedBy(TEST_USER_ID);

        SaleItem item = new SaleItem();
        item.setItemId(testItemId);
        item.setBatchId(testBatchId);
        item.setQuantity(2);
        item.setFreeQuantity(0);
        item.setMrp(new BigDecimal("150.00"));
        item.setItemPrice(new BigDecimal("100.00"));
        item.setDiscountPercent(BigDecimal.ZERO);
        item.setDiscountAmount(BigDecimal.ZERO);
        item.setTaxableValue(new BigDecimal("200.00"));
        item.setTaxPercent(new BigDecimal("18.00"));
        item.setCgstAmount(new BigDecimal("18.00"));
        item.setSgstAmount(new BigDecimal("18.00"));
        item.setIgstAmount(BigDecimal.ZERO);
        item.setTaxAmount(new BigDecimal("36.00"));
        item.setNetAmount(new BigDecimal("236.00"));
        
        List<SaleItem> items = new ArrayList<>();
        items.add(item);

        SalePayment payment = new SalePayment();
        payment.setPaymentMode("Cash");
        payment.setAmount(new BigDecimal("236.00"));
        
        List<SalePayment> payments = new ArrayList<>();
        payments.add(payment);

        invoice.setItems(items);
        invoice.setPayments(payments);

        // 2. Execute Save (Atomicity boundary)
        int id = saleDAO.saveSale(invoice);
        assertTrue(id > 0, "Sale save should succeed");
        testInvoiceId = id;
        assertTrue(testInvoiceId > 0, "Invoice ID should be populated");

        try (Connection conn = DatabaseUtil.getConnection()) {
            // Retrieve generated invoice_no
            String actualInvoiceNo = null;
            try (PreparedStatement ps = conn.prepareStatement("SELECT invoice_no FROM sales_invoice WHERE id = ?")) {
                ps.setInt(1, testInvoiceId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        actualInvoiceNo = rs.getString("invoice_no");
                    }
                }
            }
            assertNotNull(actualInvoiceNo, "Generated invoice_no should be retrieved");

            // 3. Verify GL Voucher Posting
            String glSql = "SELECT v.id, SUM(l.debit) as tdr, SUM(l.credit) as tcr " +
                           "FROM gl_voucher v JOIN gl_voucher_line l ON v.id = l.voucher_id " +
                           "WHERE v.reference_no = ? AND v.tenant_id = ? GROUP BY v.id";
            try (PreparedStatement ps = conn.prepareStatement(glSql)) {
                ps.setString(1, actualInvoiceNo);
                ps.setInt(2, TENANT_ID);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next(), "GL voucher should be created");
                    BigDecimal tdr = rs.getBigDecimal("tdr");
                    BigDecimal tcr = rs.getBigDecimal("tcr");
                    assertEquals(0, tdr.compareTo(tcr), "GL voucher should be balanced");
                    assertEquals(0, tdr.compareTo(new BigDecimal("236.00")), "GL total should match invoice net amount");
                }
            }

            // 4. Verify Audit Log
            String auditSql = "SELECT COUNT(*) FROM audit_log WHERE table_name = 'sales_invoice' AND action = 'INSERT' AND record_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(auditSql)) {
                ps.setInt(1, testInvoiceId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next() && rs.getInt(1) > 0, "Audit log should exist for sale");
                }
            }

            // 5. Verify Inventory Ledger & Stock Deduction
            String ledgerSql = "SELECT quantity_change FROM inventory_ledger WHERE transaction_type = 'SALE' AND reference_no = ?";
            try (PreparedStatement ps = conn.prepareStatement(ledgerSql)) {
                ps.setString(1, actualInvoiceNo);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next(), "Inventory ledger entry should exist");
                    assertEquals(-2, rs.getInt("quantity_change"), "Quantity change should be -2");
                }
            }

            String stockSql = "SELECT current_stock FROM item WHERE id = ?";
            try (PreparedStatement ps = conn.prepareStatement(stockSql)) {
                ps.setInt(1, testItemId);
                try (ResultSet rs = ps.executeQuery()) {
                    assertTrue(rs.next());
                    assertEquals(98, rs.getInt("current_stock"), "Master stock should be deducted");
                }
            }
        }
    }
}
