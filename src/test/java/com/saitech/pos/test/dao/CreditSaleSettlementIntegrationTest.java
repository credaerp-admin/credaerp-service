package com.saitech.pos.test.dao;

import com.saitech.pos.dao.CustomerPaymentDAO;
import com.saitech.pos.dao.ExtendedReportDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.CustomerPayment;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.test.DayClosureTestBase;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/** End-to-end accounting assertions for udhar and later customer receipts. */
class CreditSaleSettlementIntegrationTest extends DayClosureTestBase {
    private final SaleDAO saleDAO = new SaleDAO();
    private final CustomerPaymentDAO customerPaymentDAO = new CustomerPaymentDAO();
    private int customerId;
    private int itemId;
    private int batchId;

    @BeforeEach
    @Override
    protected void setupTest() {
        super.setupTest();
        try {
            createTestUser();
            try (Connection c = DatabaseUtil.getConnection()) {
                customerId = insertId(c, "INSERT INTO customer (name, phone, tenant_id) VALUES ('Credit Flow Customer', '9999999998', ?) RETURNING id", TENANT_ID);
                itemId = insertId(c, "INSERT INTO item (name, current_stock, mrp, purchase_rate, selling_rate, tenant_id) VALUES ('Credit Flow Item', 100, 150.00, 50.00, 100.00, ?) RETURNING id", TENANT_ID);
                batchId = insertId(c, "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, mrp, purchase_rate, tenant_id) VALUES (?, 'CF001', CURRENT_DATE + 365, 100, 150.00, 50.00, ?) RETURNING id", itemId, TENANT_ID);
            }
        } catch (SQLException e) {
            throw new RuntimeException("Credit-flow test setup failed", e);
        }
    }

    @AfterEach
    @Override
    protected void tearDownTest() {
        super.tearDownTest();
    }

    @Test
    void creditSaleAndLaterReceiptsSettleEveryFinancialLayer() throws Exception {
        TenantContext.setCurrentTenantId(TENANT_ID);
        SaleInvoice invoice = new SaleInvoice();
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setCustomerId(customerId);
        invoice.setTotalAmount(new BigDecimal("200.00"));
        invoice.setTaxableAmount(new BigDecimal("200.00"));
        invoice.setCgstAmount(new BigDecimal("18.00"));
        invoice.setSgstAmount(new BigDecimal("18.00"));
        invoice.setIgstAmount(BigDecimal.ZERO);
        invoice.setTaxAmount(new BigDecimal("36.00"));
        invoice.setNetAmount(new BigDecimal("236.00"));
        invoice.setPaymentMode("Credit");
        invoice.setPaymentStatus("Pending");
        invoice.setPaidAmount(BigDecimal.ZERO);
        invoice.setBalanceAmount(new BigDecimal("236.00"));

        SaleItem item = new SaleItem();
        item.setItemId(itemId);
        item.setBatchId(batchId);
        item.setQuantity(2);
        item.setFreeQuantity(0);
        item.setMrp(new BigDecimal("150.00"));
        item.setItemPrice(new BigDecimal("100.00"));
        item.setDiscountAmount(BigDecimal.ZERO);
        item.setTaxableValue(new BigDecimal("200.00"));
        item.setTaxPercent(new BigDecimal("18.00"));
        item.setCgstAmount(new BigDecimal("18.00"));
        item.setSgstAmount(new BigDecimal("18.00"));
        item.setIgstAmount(BigDecimal.ZERO);
        item.setTaxAmount(new BigDecimal("36.00"));
        item.setNetAmount(new BigDecimal("236.00"));
        invoice.setItems(List.of(item));
        invoice.setPayments(List.of(new SalePayment("Credit", new BigDecimal("236.00"), null, null, null)));

        int invoiceId = saleDAO.saveSale(invoice);
        assertTrue(invoiceId > 0);
        assertMoney("236.00", scalar("SELECT balance_amount FROM sales_invoice WHERE id=?", invoiceId));
        assertMoney("236.00", scalar("SELECT current_balance FROM customer WHERE id=?", customerId));
        assertMoney("236.00", scalar("SELECT SUM(debit_amount-credit_amount) FROM customer_ledger WHERE customer_id=?", customerId));
        assertBalancedVoucher(invoice.getInvoiceNo(), new BigDecimal("236.00"));

        assertEquals(1, customerPaymentDAO.savePayment(payment(invoiceId, new BigDecimal("100.00"), "Bank Transfer")) ? 1 : 0);
        assertMoney("136.00", scalar("SELECT balance_amount FROM sales_invoice WHERE id=?", invoiceId));
        assertMoney("136.00", scalar("SELECT current_balance FROM customer WHERE id=?", customerId));
        assertEquals("Partial", text("SELECT payment_status FROM sales_invoice WHERE id=?", invoiceId));
        assertBalancedReceipt(invoiceId, new BigDecimal("100.00"));

        assertEquals(1, customerPaymentDAO.savePayment(payment(invoiceId, new BigDecimal("136.00"), "Cheque")) ? 1 : 0);
        assertMoney("0.00", scalar("SELECT balance_amount FROM sales_invoice WHERE id=?", invoiceId));
        assertMoney("0.00", scalar("SELECT current_balance FROM customer WHERE id=?", customerId));
        assertEquals("Paid", text("SELECT payment_status FROM sales_invoice WHERE id=?", invoiceId));
        assertMoney("0.00", scalar("SELECT SUM(debit_amount-credit_amount) FROM customer_ledger WHERE customer_id=?", customerId));

        SaleInvoice settledInvoice = saleDAO.getInvoiceById(invoiceId);
        assertNotNull(settledInvoice);
        assertEquals("Paid", settledInvoice.getPaymentStatus());
        assertTrue(settledInvoice.getPaymentMode().contains("Bank Transfer") && settledInvoice.getPaymentMode().contains("Cheque"),
                "Settled invoice payment mode should reflect settlement tenders: " + settledInvoice.getPaymentMode());

        List<Map<String, Object>> ledger = new ExtendedReportDAO().getCustomerLedger(LocalDate.now().minusDays(1), LocalDate.now().plusDays(1));
        Map<String, Object> last = ledger.stream().filter(r -> customerId == ((Number) r.get("customer_id")).intValue()).reduce((a, b) -> b).orElseThrow();
        assertMoney("0.00", (BigDecimal) last.get("running_balance"));

        List<Map<String, Object>> gstLedger = new ExtendedReportDAO().getPartyGstLedger(
                customerId, LocalDate.now().minusDays(1), LocalDate.now().plusDays(1));
        assertEquals(1, gstLedger.size());
        assertMoney("200.00", (BigDecimal) gstLedger.get(0).get("taxable"));
        assertMoney("18.00", (BigDecimal) gstLedger.get(0).get("cgst"));
        assertMoney("18.00", (BigDecimal) gstLedger.get(0).get("sgst"));
        assertMoney("236.00", (BigDecimal) gstLedger.get(0).get("net"));

        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(
                "SELECT taxable_amount,cgst_amount,sgst_amount,net_amount FROM sales_invoice WHERE id=?")) {
            ps.setInt(1, invoiceId);
            try (ResultSet rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertMoney("200.00", rs.getBigDecimal("taxable_amount"));
                assertMoney("18.00", rs.getBigDecimal("cgst_amount"));
                assertMoney("18.00", rs.getBigDecimal("sgst_amount"));
                assertMoney("236.00", rs.getBigDecimal("net_amount"));
            }
        }
    }

    private CustomerPayment payment(int invoiceId, BigDecimal amount, String mode) {
        CustomerPayment p = new CustomerPayment();
        p.setCustomerId(customerId);
        p.setSalesInvoiceId(invoiceId);
        p.setPaymentDate(LocalDate.now());
        p.setAmount(amount);
        p.setPaymentMode(mode);
        return p;
    }

    private int insertId(Connection c, String sql, Object... values) throws SQLException {
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) ps.setObject(i + 1, values[i]);
            try (ResultSet rs = ps.executeQuery()) { assertTrue(rs.next()); return rs.getInt(1); }
        }
    }

    private BigDecimal scalar(String sql, Object... values) throws SQLException {
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) ps.setObject(i + 1, values[i]);
            try (ResultSet rs = ps.executeQuery()) { assertTrue(rs.next()); return rs.getBigDecimal(1); }
        }
    }

    private String text(String sql, Object... values) throws SQLException {
        try (Connection c = DatabaseUtil.getConnection(); PreparedStatement ps = c.prepareStatement(sql)) {
            for (int i = 0; i < values.length; i++) ps.setObject(i + 1, values[i]);
            try (ResultSet rs = ps.executeQuery()) { assertTrue(rs.next()); return rs.getString(1); }
        }
    }

    private void assertBalancedVoucher(String referenceNo, BigDecimal total) throws SQLException {
        assertMoney(total.toPlainString(), scalar("SELECT SUM(l.debit) FROM gl_voucher v JOIN gl_voucher_line l ON l.voucher_id=v.id WHERE v.reference_no=?", referenceNo));
        assertMoney(total.toPlainString(), scalar("SELECT SUM(l.credit) FROM gl_voucher v JOIN gl_voucher_line l ON l.voucher_id=v.id WHERE v.reference_no=?", referenceNo));
    }

    private void assertBalancedReceipt(int invoiceId, BigDecimal total) throws SQLException {
        assertMoney(total.toPlainString(), scalar("SELECT SUM(l.debit) FROM gl_voucher v JOIN gl_voucher_line l ON l.voucher_id=v.id JOIN customer_payment cp ON cp.id=v.source_id WHERE v.source_module='CUSTOMER_PAYMENT' AND cp.sales_invoice_id=?", invoiceId));
        assertMoney(total.toPlainString(), scalar("SELECT SUM(l.credit) FROM gl_voucher v JOIN gl_voucher_line l ON l.voucher_id=v.id JOIN customer_payment cp ON cp.id=v.source_id WHERE v.source_module='CUSTOMER_PAYMENT' AND cp.sales_invoice_id=?", invoiceId));
    }

    private void assertMoney(String expected, BigDecimal actual) {
        assertNotNull(actual);
        assertEquals(0, new BigDecimal(expected).compareTo(actual));
    }
}
