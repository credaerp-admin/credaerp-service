package com.saitech.pos.util;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertThrows;

class TenantScopedUniquenessTest extends com.saitech.pos.test.TestContainerDatabaseBase {

    @org.junit.jupiter.api.BeforeEach
    void setupTest() throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try (java.sql.Statement stmt = conn.createStatement()) {
                stmt.execute("TRUNCATE TABLE app_user, sales_invoice_payment, sales_item, sales_invoice, " +
                             "purchase_item, purchase_invoice, " +
                             "sales_return_item, sales_return, " +
                             "purchase_return_item, purchase_return, " +
                             "inventory_ledger, item_batch, item, customer, " +
                             "gl_voucher_line, gl_voucher, " +
                             "day_closure_stock_snapshot, day_closure_tax_digest, day_closure RESTART IDENTITY CASCADE");
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            } finally {
                conn.setAutoCommit(true);
            }
        }
    }

    private void setTenantContext(Connection conn, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "SELECT set_config('app.tenant_id', ?, false)")) {
            ps.setString(1, Integer.toString(tenantId));
            ps.execute();
        }
    }

    @Test
    void tenantOwnedKeysAllowSameValueAcrossDifferentTenants() throws Exception {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                setTenantContext(conn, 1);
                int roleId = ensureRole(conn, "TENANT_SCOPE_TEST_ROLE");

                setTenantContext(conn, 9101);
                insertUser(conn, "shared-admin", roleId, 9101);
                insertCustomer(conn, "Shared Customer T1", "9000000001", 9101);
                insertItem(conn, "Shared Barcode Item T1", "TENANT-BC-01", 9101);
                insertSalesInvoice(conn, "SALE-SHARED-01", 9101);
                insertPurchaseInvoice(conn, "PUR-SHARED-01", 9101);
                insertSalesReturn(conn, "RET-SHARED-01", 9101);
                insertPurchaseReturn(conn, "PR-SHARED-01", 9101);

                setTenantContext(conn, 9102);
                insertUser(conn, "shared-admin", roleId, 9102);
                insertCustomer(conn, "Shared Customer T2", "9000000001", 9102);
                insertItem(conn, "Shared Barcode Item T2", "TENANT-BC-01", 9102);
                insertSalesInvoice(conn, "SALE-SHARED-01", 9102);
                insertPurchaseInvoice(conn, "PUR-SHARED-01", 9102);
                insertSalesReturn(conn, "RET-SHARED-01", 9102);
                insertPurchaseReturn(conn, "PR-SHARED-01", 9102);
            } finally {
                conn.rollback();
                conn.setAutoCommit(true);
            }
        }
    }

    @Test
    void tenantOwnedKeysStillRejectDuplicatesWithinSameTenant() throws Exception {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                setTenantContext(conn, 1);
                int roleId = ensureRole(conn, "TENANT_SCOPE_TEST_ROLE");
                
                setTenantContext(conn, 9201);
                insertUser(conn, "same-tenant-admin", roleId, 9201);
                Savepoint afterUserInsert = conn.setSavepoint();
                assertThrows(SQLException.class, () -> insertUser(conn, "same-tenant-admin", roleId, 9201));
                conn.rollback(afterUserInsert);

                insertSalesInvoice(conn, "SALE-SAME-TENANT-01", 9201);
                Savepoint afterInvoiceInsert = conn.setSavepoint();
                assertThrows(SQLException.class, () -> insertSalesInvoice(conn, "SALE-SAME-TENANT-01", 9201));
                conn.rollback(afterInvoiceInsert);
            } finally {
                conn.rollback();
                conn.setAutoCommit(true);
            }
        }
    }

    private int ensureRole(Connection conn, String roleName) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO role (name, description, tenant_id) VALUES (?, ?, ?) " +
                        "ON CONFLICT (name, tenant_id) DO UPDATE SET description = EXCLUDED.description RETURNING id")) {
            ps.setString(1, roleName);
            ps.setString(2, "Role for schema uniqueness verification");
            ps.setInt(3, 1);
            try (ResultSet rs = ps.executeQuery()) {
                rs.next();
                return rs.getInt(1);
            }
        }
    }

    private void insertUser(Connection conn, String username, int roleId, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO app_user (username, password_hash, full_name, role_id, is_active, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, username);
            ps.setString(2, "test-hash");
            ps.setString(3, "Tenant Scoped User");
            ps.setInt(4, roleId);
            ps.setBoolean(5, true);
            ps.setInt(6, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertCustomer(Connection conn, String name, String phone, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO customer (name, phone, tenant_id) VALUES (?, ?, ?)")) {
            ps.setString(1, name);
            ps.setString(2, phone);
            ps.setInt(3, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertItem(Connection conn, String name, String barcode, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO item (name, barcode, mrp, purchase_rate, selling_rate, tenant_id) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, name);
            ps.setString(2, barcode);
            ps.setBigDecimal(3, new BigDecimal("100.00"));
            ps.setBigDecimal(4, new BigDecimal("70.00"));
            ps.setBigDecimal(5, new BigDecimal("100.00"));
            ps.setInt(6, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertSalesInvoice(Connection conn, String invoiceNo, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO sales_invoice (invoice_no, invoice_date, total_amount, net_amount, payment_mode, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, invoiceNo);
            ps.setTimestamp(2, Timestamp.valueOf(LocalDateTime.now()));
            ps.setBigDecimal(3, new BigDecimal("250.00"));
            ps.setBigDecimal(4, new BigDecimal("250.00"));
            ps.setString(5, "Cash");
            ps.setInt(6, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertPurchaseInvoice(Connection conn, String invoiceNo, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO purchase_invoice (invoice_no, invoice_date, total_amount, net_amount, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, invoiceNo);
            ps.setDate(2, java.sql.Date.valueOf(LocalDate.now()));
            ps.setBigDecimal(3, new BigDecimal("300.00"));
            ps.setBigDecimal(4, new BigDecimal("300.00"));
            ps.setInt(5, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertSalesReturn(Connection conn, String returnNo, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO sales_return (return_no, return_date, total_amount, net_amount, tenant_id) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, returnNo);
            ps.setTimestamp(2, Timestamp.valueOf(LocalDateTime.now()));
            ps.setBigDecimal(3, new BigDecimal("50.00"));
            ps.setBigDecimal(4, new BigDecimal("50.00"));
            ps.setInt(5, tenantId);
            ps.executeUpdate();
        }
    }

    private void insertPurchaseReturn(Connection conn, String returnNo, int tenantId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO purchase_return (return_no, return_date, total_amount, net_amount, tenant_id) VALUES (?, ?, ?, ?, ?)")) {
            ps.setString(1, returnNo);
            ps.setTimestamp(2, Timestamp.valueOf(LocalDateTime.now()));
            ps.setBigDecimal(3, new BigDecimal("60.00"));
            ps.setBigDecimal(4, new BigDecimal("60.00"));
            ps.setInt(5, tenantId);
            ps.executeUpdate();
        }
    }
}
