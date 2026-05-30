package com.saitech.pos.perf;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.dao.PurchaseDAO;
import com.saitech.pos.dao.PurchaseReturnDAO;
import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.dao.CustomerDAO;
import com.saitech.pos.dao.VendorDAO;
import com.saitech.pos.dao.AnalyticsDAO;
import com.saitech.pos.dao.InventoryIntelligencePage;
import com.saitech.pos.model.Item;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.model.User;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class CoreFlowPerformanceHarness {
    private static final int PERF_TENANT_ID = Integer.getInteger("pos.perf.tenantId", 910000);
    private static final int VENDOR_COUNT = Integer.getInteger("pos.perf.vendorCount", 1000);
    private static final int CUSTOMER_COUNT = Integer.getInteger("pos.perf.customerCount", 1000);
    private static final int ITEM_COUNT = Integer.getInteger("pos.perf.itemCount", 100000);
    private static final int PURCHASE_INVOICE_COUNT = Integer.getInteger("pos.perf.purchaseInvoiceCount", 12000);
    private static final int SALES_INVOICE_COUNT = Integer.getInteger("pos.perf.salesInvoiceCount", 12000);
    private static final int PURCHASE_RETURN_COUNT = Integer.getInteger("pos.perf.purchaseReturnCount", 3000);
    private static final int SALES_RETURN_COUNT = Integer.getInteger("pos.perf.salesReturnCount", 3000);
    private static final int ITEMS_PER_INVOICE = 2;

    private static final String FLOW_VENDOR_NAME = "PERF FLOW VENDOR";
    private static final String FLOW_CUSTOMER_NAME = "PERF FLOW CUSTOMER";
    private static final String FLOW_ITEM_NAME = "PERF FLOW ITEM";
    private static final String FLOW_BARCODE = "PERF-FLOW-BC-001";
    private static final String FLOW_BATCH = "PERF-FLOW-BATCH-001";
    private static final String PERF_CATEGORY = "PERF CATEGORY";
    private static final String PERF_TAX = "PERF GST 5";
    private static final String PERF_USERNAME = "perf_benchmark_admin";

    private final ItemDAO itemDAO = new ItemDAO();
    private final PurchaseDAO purchaseDAO = new PurchaseDAO();
    private final SaleDAO saleDAO = new SaleDAO();
    private final PurchaseReturnDAO purchaseReturnDAO = new PurchaseReturnDAO();
    private final CustomerDAO customerDAO = new CustomerDAO();
    private final VendorDAO vendorDAO = new VendorDAO();
    private final AnalyticsDAO analyticsDAO = new AnalyticsDAO();

    public static void main(String[] args) throws Exception {
        new CoreFlowPerformanceHarness().run();
    }

    private void run() throws Exception {
        boolean skipSeed = Boolean.getBoolean("pos.perf.skipSeed");
        long seedMs = 0;
        PerfContext context;
        if (skipSeed) {
            context = loadExistingPerfContext();
        } else {
            long seedStart = System.nanoTime();
            context = preparePerfTenant();
            seedMs = elapsedMs(seedStart);
        }

        SessionManager.logout();
        User perfUser = new User();
        perfUser.setId(context.userId());
        perfUser.setTenantId(PERF_TENANT_ID);
        perfUser.setUsername(PERF_USERNAME);
        perfUser.setFullName("Performance Benchmark");
        perfUser.setRole("ADMIN");
        perfUser.setActive(true);
        SessionManager.setCurrentUser(perfUser);
        TenantContext.setCurrentTenantId(PERF_TENANT_ID);

        List<Metric> metrics = new ArrayList<>();
        LocalDate benchmarkAnchorDate = loadBenchmarkAnchorDate();
        LocalDate last30Days = benchmarkAnchorDate.minusDays(30);
        LocalDateTime last30Start = last30Days.atStartOfDay();
        LocalDateTime last30End = benchmarkAnchorDate.atTime(23, 59, 59);
        String procurementSearchQuery = loadRecentPurchaseInvoiceQuery(last30Days, benchmarkAnchorDate);
        String salesSearchQuery = loadRecentSalesInvoiceQuery(last30Start, last30End);
        String salesReturnSearchQuery = loadRecentSalesReturnQuery();
        String vendorReturnSearchQuery = loadRecentPurchaseReturnQuery(last30Days, benchmarkAnchorDate);

        metrics.add(measure("Item barcode lookup", 2, 5, () -> {
            Item item = itemDAO.findByBarcode(FLOW_BARCODE);
            if (item == null) {
                throw new IllegalStateException("Flow item not found by barcode");
            }
        }));

        metrics.add(measure("Item prefix search", 2, 5, () -> {
            List<Item> items = itemDAO.searchItems("PERF ITEM 099");
            if (items.isEmpty()) {
                throw new IllegalStateException("Bulk item search returned no results");
            }
        }));

        metrics.add(measure("Inventory page load", 1, 3, () -> {
            ItemDAO.InventoryPage page = itemDAO.getInventoryPage("", "All Categories", "All Status", 0, 100);
            if (page.items().isEmpty() || page.totalCount() < ITEM_COUNT) {
                throw new IllegalStateException("Inventory page did not load expected data volume");
            }
        }));

        metrics.add(measure("Inventory search page", 1, 3, () -> {
            ItemDAO.InventoryPage page = itemDAO.getInventoryPage("PERF ITEM 099", "All Categories", "All Status", 0, 100);
            if (page.items().isEmpty()) {
                throw new IllegalStateException("Inventory search page returned no rows");
            }
        }));

        metrics.add(measure("Inventory intelligence page", 1, 3, () -> {
            InventoryIntelligencePage page = analyticsDAO.getInventoryIntelligencePage("", 0, 100);
            if (page.items().isEmpty() || page.totalCount() < ITEM_COUNT) {
                throw new IllegalStateException("Inventory intelligence page returned no rows");
            }
        }));

        metrics.add(measure("Inventory intelligence search", 1, 3, () -> {
            InventoryIntelligencePage page = analyticsDAO.getInventoryIntelligencePage("PERF ITEM 099", 0, 100);
            if (page.items().isEmpty()) {
                throw new IllegalStateException("Inventory intelligence search returned no rows");
            }
        }));

        metrics.add(measure("Procurement history (30d)", 1, 3, () -> {
            List<PurchaseInvoice> invoices = purchaseDAO.getInvoicesByCriteria(null, last30Days, benchmarkAnchorDate);
            if (invoices.isEmpty()) {
                throw new IllegalStateException("Procurement history returned no invoices");
            }
        }));

        metrics.add(measure("Procurement history search", 1, 3, () -> {
            List<PurchaseInvoice> invoices = purchaseDAO.getInvoicesByCriteria(procurementSearchQuery, last30Days, benchmarkAnchorDate);
            if (invoices.isEmpty()) {
                throw new IllegalStateException("Procurement history search returned no invoices");
            }
        }));

        metrics.add(measure("Sales history page (30d)", 1, 3, () -> {
            List<SaleInvoice> invoices = saleDAO.getInvoicesPage(null, last30Start, last30End, 0, 50);
            int count = saleDAO.getInvoiceCount(null, last30Start, last30End);
            if (invoices.isEmpty() || count <= 0) {
                throw new IllegalStateException("Sales history page returned no invoices");
            }
        }));

        metrics.add(measure("Sales history search", 1, 3, () -> {
            List<SaleInvoice> invoices = saleDAO.getInvoicesPage(salesSearchQuery, last30Start, last30End, 0, 50);
            int count = saleDAO.getInvoiceCount(salesSearchQuery, last30Start, last30End);
            if (invoices.isEmpty() || count <= 0) {
                throw new IllegalStateException("Sales history search returned no invoices");
            }
        }));

        metrics.add(measure("Sales return history page", 1, 3, () -> {
            List<SaleReturn> returns = saleDAO.getReturnsPage(null, 0, 50);
            int count = saleDAO.getReturnCount(null);
            if (returns.isEmpty() || count <= 0) {
                throw new IllegalStateException("Sales return history returned no rows");
            }
        }));

        metrics.add(measure("Sales return history search", 1, 3, () -> {
            List<SaleReturn> returns = saleDAO.getReturnsPage(salesReturnSearchQuery, 0, 50);
            int count = saleDAO.getReturnCount(salesReturnSearchQuery);
            if (returns.isEmpty() || count <= 0) {
                throw new IllegalStateException("Sales return history search returned no rows");
            }
        }));

        metrics.add(measure("Vendor return history (30d)", 1, 3, () -> {
            List<PurchaseReturn> returns = purchaseReturnDAO.getReturnsByCriteria(null, last30Days, benchmarkAnchorDate);
            if (returns.isEmpty()) {
                throw new IllegalStateException("Purchase return history returned no rows");
            }
        }));

        metrics.add(measure("Vendor return history search", 1, 3, () -> {
            List<PurchaseReturn> returns = purchaseReturnDAO.getReturnsByCriteria(vendorReturnSearchQuery, last30Days, benchmarkAnchorDate);
            if (returns.isEmpty()) {
                throw new IllegalStateException("Purchase return history search returned no rows");
            }
        }));

        metrics.add(measure("Customer lookup search", 1, 3, () -> {
            if (customerDAO.searchCustomers("PERF CUSTOMER 09", 20).isEmpty()) {
                throw new IllegalStateException("Customer search returned no rows");
            }
        }));

        metrics.add(measure("Vendor lookup search", 1, 3, () -> {
            if (vendorDAO.searchVendors("PERF VENDOR 09", 20).isEmpty()) {
                throw new IllegalStateException("Vendor search returned no rows");
            }
        }));

        metrics.add(measure("Save purchase", 0, 3, () -> {
            int purchaseId = purchaseDAO.savePurchase(buildPurchaseInvoice(context, uniqueSuffix("PUR")));
            if (purchaseId <= 0) {
                throw new IllegalStateException("Purchase save failed");
            }
        }));

        metrics.add(measure("Save sale", 0, 3, () -> {
            int saleId = saleDAO.saveSale(buildSaleInvoice(context));
            if (saleId <= 0) {
                throw new IllegalStateException("Sale save failed");
            }
        }));

        metrics.add(measure("Save customer return", 0, 3, () -> {
            int saleId = saleDAO.saveSale(buildSaleInvoice(context));
            if (saleId <= 0) {
                throw new IllegalStateException("Base sale for return failed");
            }
            SaleReturnItem returnItem = loadSaleReturnItem(saleId);
            SaleReturn saleReturn = new SaleReturn();
            saleReturn.setSalesId(saleId);
            saleReturn.setReturnDate(LocalDateTime.now());
            saleReturn.setReason("Performance benchmark return");
            saleReturn.setTotalAmount(returnItem.getNetAmount());
            saleReturn.setTaxAmount(returnItem.getTaxAmount());
            saleReturn.setCgstAmount(returnItem.getCgstAmount());
            saleReturn.setSgstAmount(returnItem.getSgstAmount());
            saleReturn.setNetAmount(returnItem.getNetAmount());
            saleReturn.setItems(List.of(returnItem));
            if (!saleDAO.saveReturn(saleReturn, false)) {
                throw new IllegalStateException("Sale return save failed");
            }
        }));

        metrics.add(measure("Save vendor return", 0, 3, () -> {
            int purchaseId = purchaseDAO.savePurchase(buildPurchaseInvoice(context, uniqueSuffix("PRT")));
            if (purchaseId <= 0) {
                throw new IllegalStateException("Base purchase for vendor return failed");
            }
            PurchaseReturnItem returnItem = loadPurchaseReturnItem(purchaseId);
            PurchaseReturn purchaseReturn = new PurchaseReturn();
            purchaseReturn.setPurchaseId(purchaseId);
            purchaseReturn.setVendorId(context.flowVendorId());
            purchaseReturn.setReturnDate(LocalDateTime.now());
            purchaseReturn.setReason("Performance benchmark vendor return");
            purchaseReturn.setCreatedBy(context.userId());
            purchaseReturn.setUpdateInventory(true);
            purchaseReturn.setTotalAmount(returnItem.getNetAmount());
            purchaseReturn.setTaxAmount(returnItem.getTaxAmount());
            purchaseReturn.setNetAmount(returnItem.getNetAmount());
            purchaseReturn.setItems(List.of(returnItem));
            if (purchaseReturnDAO.saveReturn(purchaseReturn) <= 0) {
                throw new IllegalStateException("Purchase return save failed");
            }
        }));

        printSummary(seedMs, metrics);
        assertTargets(metrics);
    }

    private LocalDate loadBenchmarkAnchorDate() throws SQLException {
        String sql = """
                SELECT COALESCE(MAX(event_date), CURRENT_DATE)
                FROM (
                    SELECT MAX(invoice_date::date) AS event_date
                    FROM purchase_invoice
                    WHERE tenant_id = ?
                    UNION ALL
                    SELECT MAX(invoice_date::date) AS event_date
                    FROM sales_invoice
                    WHERE tenant_id = ?
                    UNION ALL
                    SELECT MAX(return_date::date) AS event_date
                    FROM purchase_return
                    WHERE tenant_id = ?
                    UNION ALL
                    SELECT MAX(return_date::date) AS event_date
                    FROM sales_return
                    WHERE tenant_id = ?
                ) dates
                """;

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, PERF_TENANT_ID);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Date date = rs.getDate(1);
                    if (date != null) {
                        return date.toLocalDate();
                    }
                }
            }
        }

        return LocalDate.now();
    }

    private String loadRecentPurchaseInvoiceQuery(LocalDate start, LocalDate end) throws SQLException {
        return loadSingleString("""
                SELECT invoice_no
                FROM purchase_invoice
                WHERE tenant_id = ?
                  AND invoice_date >= ?
                  AND invoice_date < ?
                ORDER BY invoice_date DESC, id DESC
                LIMIT 1
                """, ps -> {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end.plusDays(1)));
        }, "recent purchase invoice");
    }

    private String loadRecentSalesInvoiceQuery(LocalDateTime start, LocalDateTime end) throws SQLException {
        return loadSingleString("""
                SELECT invoice_no
                FROM sales_invoice
                WHERE tenant_id = ?
                  AND invoice_date BETWEEN ? AND ?
                ORDER BY invoice_date DESC, id DESC
                LIMIT 1
                """, ps -> {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setTimestamp(2, Timestamp.valueOf(start));
            ps.setTimestamp(3, Timestamp.valueOf(end));
        }, "recent sales invoice");
    }

    private String loadRecentSalesReturnQuery() throws SQLException {
        return loadSingleString("""
                SELECT return_no
                FROM sales_return
                WHERE tenant_id = ?
                ORDER BY return_date DESC, id DESC
                LIMIT 1
                """, ps -> ps.setInt(1, PERF_TENANT_ID), "recent sales return");
    }

    private String loadRecentPurchaseReturnQuery(LocalDate start, LocalDate end) throws SQLException {
        return loadSingleString("""
                SELECT return_no
                FROM purchase_return
                WHERE tenant_id = ?
                  AND return_date >= ?
                  AND return_date < ?
                ORDER BY return_date DESC, id DESC
                LIMIT 1
                """, ps -> {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end.plusDays(1)));
        }, "recent purchase return");
    }

    private String loadSingleString(String sql, SqlBinder binder, String description) throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String value = rs.getString(1);
                    if (value != null && !value.isBlank()) {
                        return value;
                    }
                }
            }
        }
        throw new IllegalStateException("Missing " + description + " in performance dataset");
    }

    private PerfContext preparePerfTenant() throws Exception {
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);

            cleanupTenantData(conn);

            int adminRoleId = ensureAdminRole(conn);
            int userId = ensurePerfUser(conn, adminRoleId);
            int categoryId = ensureCategory(conn);
            int taxId = ensureTax(conn);
            ensureCompanySettings(conn);
            int flowVendorId = ensureFlowVendor(conn);
            int flowCustomerId = ensureFlowCustomer(conn);
            int flowItemId = ensureFlowItem(conn, categoryId, taxId);

            seedBulkVendors(conn);
            seedBulkCustomers(conn);
            seedBulkItems(conn, categoryId, taxId);
            seedBulkItemBatches(conn);
            seedBulkPurchaseHistory(conn, userId);
            seedBulkSalesHistory(conn, userId);
            seedBulkPurchaseReturns(conn, userId);
            seedBulkSalesReturns(conn, userId);
            ensurePerformanceIndexes(conn);
            analyzeTables(conn);

            conn.commit();
            return new PerfContext(userId, flowVendorId, flowCustomerId, flowItemId);
        }
    }

    private PerfContext loadExistingPerfContext() throws SQLException {
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensurePerformanceIndexes(conn);
            analyzeTables(conn);
            int userId = queryRequiredId(conn,
                    "SELECT id FROM app_user WHERE tenant_id = ? AND username = ?",
                    PERF_TENANT_ID, PERF_USERNAME);
            int flowVendorId = queryRequiredId(conn,
                    "SELECT id FROM vendor WHERE tenant_id = ? AND name = ?",
                    PERF_TENANT_ID, FLOW_VENDOR_NAME);
            int flowCustomerId = queryRequiredId(conn,
                    "SELECT id FROM customer WHERE tenant_id = ? AND name = ?",
                    PERF_TENANT_ID, FLOW_CUSTOMER_NAME);
            int flowItemId = queryRequiredId(conn,
                    "SELECT id FROM item WHERE tenant_id = ? AND barcode = ?",
                    PERF_TENANT_ID, FLOW_BARCODE);
            return new PerfContext(userId, flowVendorId, flowCustomerId, flowItemId);
        }
    }

    private void cleanupTenantData(Connection conn) throws SQLException {
        String[] deletes = {
                // NOTE: audit_log is excluded — it is strictly append-only (V46 trg_append_only_audit_log
                // trigger / fn_prevent_all_mutation). Any DELETE raises TAMPER_DETECTION_VIOLATION.
                "DELETE FROM inventory_ledger WHERE tenant_id = ?",
                "DELETE FROM vendor_payment WHERE tenant_id = ?",
                "DELETE FROM customer_payment WHERE tenant_id = ?",
                "DELETE FROM sales_invoice_payment WHERE tenant_id = ?",
                "DELETE FROM purchase_return_item WHERE tenant_id = ?",
                "DELETE FROM purchase_return WHERE tenant_id = ?",
                "DELETE FROM sales_return_item WHERE tenant_id = ?",
                "DELETE FROM sales_return WHERE tenant_id = ?",
                "DELETE FROM purchase_item WHERE tenant_id = ?",
                "DELETE FROM purchase_invoice WHERE tenant_id = ?",
                "DELETE FROM sales_item WHERE tenant_id = ?",
                "DELETE FROM sales_invoice WHERE tenant_id = ?",
                "DELETE FROM item_batch WHERE tenant_id = ?",
                "DELETE FROM item WHERE tenant_id = ?",
                "DELETE FROM customer WHERE tenant_id = ?",
                "DELETE FROM vendor WHERE tenant_id = ?",
                "DELETE FROM company_settings WHERE tenant_id = ?",
                "DELETE FROM invoice_counter WHERE tenant_id = ?",
                "DELETE FROM app_user WHERE tenant_id = ?",
                "DELETE FROM category WHERE tenant_id = ?",
                "DELETE FROM tax WHERE tenant_id = ?"
        };

        for (String sql : deletes) {
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setInt(1, PERF_TENANT_ID);
                ps.executeUpdate();
            }
        }
    }

    private int ensureAdminRole(Connection conn) throws SQLException {
        Integer roleId = queryForNullableInt(conn, "SELECT id FROM role WHERE name = 'ADMIN' LIMIT 1");
        if (roleId != null) {
            return roleId;
        }
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO role (name, description) VALUES ('ADMIN', 'Performance benchmark admin')",
                Statement.RETURN_GENERATED_KEYS)) {
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create ADMIN role");
    }

    private int ensurePerfUser(Connection conn, int roleId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO app_user (username, password_hash, full_name, role_id, is_active, tenant_id) " +
                        "VALUES (?, ?, ?, ?, true, ?) RETURNING id")) {
            ps.setString(1, PERF_USERNAME);
            ps.setString(2, "perf-benchmark-hash");
            ps.setString(3, "Performance Benchmark");
            ps.setInt(4, roleId);
            ps.setInt(5, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create performance user");
    }

    private int ensureCategory(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO category (name, description, tenant_id) VALUES (?, ?, ?) RETURNING id")) {
            ps.setString(1, PERF_CATEGORY);
            ps.setString(2, "Performance benchmark category");
            ps.setInt(3, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create perf category");
    }

    private int ensureTax(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO tax (name, percentage, is_default, description, tenant_id) VALUES (?, ?, true, ?, ?) RETURNING id")) {
            ps.setString(1, PERF_TAX);
            ps.setBigDecimal(2, new BigDecimal("5.00"));
            ps.setString(3, "Performance benchmark tax");
            ps.setInt(4, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create perf tax");
    }

    private void ensureCompanySettings(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO company_settings (pharmacy_name, city, state, pincode, phone, invoice_prefix, purchase_prefix, return_prefix, loyalty_enabled, loyalty_points_per_100, loyalty_min_redeem_points, loyalty_value_per_point, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)")) {
            ps.setString(1, "ArogyaPOS Performance Lab");
            ps.setString(2, "Indore");
            ps.setString(3, "Madhya Pradesh");
            ps.setString(4, "452001");
            ps.setString(5, "9000000000");
            ps.setString(6, "SALE-");
            ps.setString(7, "PUR-");
            ps.setString(8, "RET-");
            ps.setBoolean(9, false);
            ps.setInt(10, 0);
            ps.setInt(11, 0);
            ps.setBigDecimal(12, BigDecimal.ZERO);
            ps.setInt(13, PERF_TENANT_ID);
            ps.executeUpdate();
        }
    }

    private int ensureFlowVendor(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO vendor (name, contact_person, phone, email, address, outstanding_balance, credit_limit, is_active, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, 0, 0, true, ?) RETURNING id")) {
            ps.setString(1, FLOW_VENDOR_NAME);
            ps.setString(2, "Perf Flow Desk");
            ps.setString(3, "9800000000");
            ps.setString(4, "flow-vendor@perf.local");
            ps.setString(5, "Performance vendor");
            ps.setInt(6, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create flow vendor");
    }

    private int ensureFlowCustomer(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO customer (name, phone, email, address, credit_limit, current_balance, loyalty_points, is_active, tenant_id) " +
                        "VALUES (?, ?, ?, ?, 0, 0, 0, true, ?) RETURNING id")) {
            ps.setString(1, FLOW_CUSTOMER_NAME);
            ps.setString(2, "9700000000");
            ps.setString(3, "flow-customer@perf.local");
            ps.setString(4, "Performance customer");
            ps.setInt(5, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create flow customer");
    }

    private int ensureFlowItem(Connection conn, int categoryId, int taxId) throws SQLException {
        int itemId;
        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO item (name, barcode, generic_name, hsn_code, category_id, tax_id, reorder_level, current_stock, mrp, purchase_rate, selling_rate, ratio, is_loose_sale, is_prescription_required, is_active, tenant_id) " +
                        "VALUES (?, ?, ?, ?, ?, ?, 5, 5000, ?, ?, ?, 1.00, false, false, true, ?) RETURNING id")) {
            ps.setString(1, FLOW_ITEM_NAME);
            ps.setString(2, FLOW_BARCODE);
            ps.setString(3, "PERF FLOW GENERIC");
            ps.setString(4, "3004");
            ps.setInt(5, categoryId);
            ps.setInt(6, taxId);
            ps.setBigDecimal(7, new BigDecimal("105.00"));
            ps.setBigDecimal(8, new BigDecimal("80.00"));
            ps.setBigDecimal(9, new BigDecimal("105.00"));
            ps.setInt(10, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("Unable to create flow item");
                }
                itemId = rs.getInt(1);
            }
        }

        try (PreparedStatement ps = conn.prepareStatement(
                "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, purchase_rate, mrp, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?)")) {
            ps.setInt(1, itemId);
            ps.setString(2, FLOW_BATCH);
            ps.setDate(3, Date.valueOf(LocalDate.now().plusYears(2)));
            ps.setInt(4, 5000);
            ps.setBigDecimal(5, new BigDecimal("80.00"));
            ps.setBigDecimal(6, new BigDecimal("105.00"));
            ps.setInt(7, PERF_TENANT_ID);
            ps.executeUpdate();
        }
        return itemId;
    }

    private void seedBulkVendors(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO vendor (name, contact_person, phone, email, address, outstanding_balance, credit_limit, is_active, tenant_id)
                SELECT 'PERF VENDOR ' || lpad(gs::text, 4, '0'),
                       'PERF CONTACT ' || lpad(gs::text, 4, '0'),
                       '98' || lpad(gs::text, 8, '0'),
                       'vendor' || gs || '@perf.local',
                       'Performance Vendor Address ' || gs,
                       0, 0, true, ?
                FROM generate_series(1, ?) AS gs
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, VENDOR_COUNT);
            ps.executeUpdate();
        }
    }

    private void seedBulkCustomers(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO customer (name, phone, email, address, credit_limit, current_balance, loyalty_points, is_active, tenant_id)
                SELECT 'PERF CUSTOMER ' || lpad(gs::text, 4, '0'),
                       '97' || lpad(gs::text, 8, '0'),
                       'customer' || gs || '@perf.local',
                       'Performance Customer Address ' || gs,
                       0, 0, 0, true, ?
                FROM generate_series(1, ?) AS gs
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, CUSTOMER_COUNT);
            ps.executeUpdate();
        }
    }

    private void seedBulkItems(Connection conn, int categoryId, int taxId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                INSERT INTO item (name, barcode, generic_name, hsn_code, category_id, tax_id, reorder_level, current_stock, mrp, purchase_rate, selling_rate, ratio, is_loose_sale, is_prescription_required, is_active, tenant_id)
                SELECT 'PERF ITEM ' || lpad(gs::text, 6, '0'),
                       'PBC' || lpad(gs::text, 8, '0'),
                       'PERF GENERIC ' || lpad((((gs - 1) % 500) + 1)::text, 4, '0'),
                       '3004',
                       ?, ?, 10, 200,
                       (100 + ((gs - 1) % 40))::numeric(10,2),
                       (70 + ((gs - 1) % 25))::numeric(10,2),
                       (110 + ((gs - 1) % 45))::numeric(10,2),
                       1.00, false, false, true, ?
                FROM generate_series(1, ?) AS gs
                """)) {
            ps.setInt(1, categoryId);
            ps.setInt(2, taxId);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, ITEM_COUNT);
            ps.executeUpdate();
        }
    }

    private void seedBulkItemBatches(Connection conn) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                WITH item_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn, mrp, purchase_rate
                    FROM item
                    WHERE tenant_id = ? AND name LIKE 'PERF ITEM %'
                )
                INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, purchase_rate, mrp, tenant_id)
                SELECT item_map.id,
                       'PBATCH' || lpad(item_map.rn::text, 8, '0'),
                       CURRENT_DATE + (365 + ((item_map.rn % 365)::int)),
                       200,
                       item_map.purchase_rate,
                       item_map.mrp,
                       ?
                FROM item_map
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, PERF_TENANT_ID);
            ps.executeUpdate();
        }
    }

    private void seedBulkPurchaseHistory(Connection conn, int userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                WITH vendor_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn
                    FROM vendor
                    WHERE tenant_id = ? AND name LIKE 'PERF VENDOR %'
                )
                INSERT INTO purchase_invoice (invoice_no, vendor_id, invoice_date, total_amount, discount_percent, discount_amount, tax_amount, net_amount, payment_mode, payment_status, paid_amount, balance_amount, notes, created_by, tenant_id)
                SELECT 'PERF-PUR-' || lpad(gs::text, 6, '0'),
                       vendor_map.id,
                       CURRENT_DATE - ((gs - 1) % 365),
                       200.00,
                       0,
                       0,
                       10.00,
                       210.00,
                       'Credit',
                       'Pending',
                       0,
                       210.00,
                       'Performance seed purchase invoice',
                       ?,
                       ?
                FROM generate_series(1, ?) AS gs
                JOIN vendor_map ON vendor_map.rn = ((gs - 1) % ?) + 1
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, userId);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, PURCHASE_INVOICE_COUNT);
            ps.setInt(5, VENDOR_COUNT);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement("""
                WITH invoice_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn
                    FROM purchase_invoice
                    WHERE tenant_id = ? AND invoice_no LIKE 'PERF-PUR-%'
                ),
                item_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn, name, hsn_code, mrp, purchase_rate
                    FROM item
                    WHERE tenant_id = ? AND name LIKE 'PERF ITEM %'
                )
                INSERT INTO purchase_item (purchase_id, item_id, item_name, batch_no, expiry_date, quantity, loose_quantity, free_quantity, unit_ratio, rate, purchase_rate, mrp, tax_percent, cgst_amount, sgst_amount, tax_amount, net_amount, discount_percent, discount_amount, tenant_id)
                SELECT invoice_map.id,
                       item_map.id,
                       item_map.name,
                       'PBATCH' || lpad(item_map.rn::text, 8, '0'),
                       CURRENT_DATE + (365 + ((item_map.rn % 365)::int)),
                       1,
                       0,
                       0,
                       1.00,
                       item_map.purchase_rate,
                       item_map.purchase_rate,
                       item_map.mrp,
                       5.00,
                       ROUND((item_map.purchase_rate * 0.025)::numeric, 2),
                       ROUND((item_map.purchase_rate * 0.025)::numeric, 2),
                       ROUND((item_map.purchase_rate * 0.05)::numeric, 2),
                       ROUND((item_map.purchase_rate * 1.05)::numeric, 2),
                       0,
                       0,
                       ?
                FROM generate_series(1, ?) AS seq(n)
                JOIN invoice_map ON invoice_map.rn = ((seq.n - 1) / ?) + 1
                JOIN item_map ON item_map.rn = ((seq.n - 1) % ?) + 1
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, PERF_TENANT_ID);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, PURCHASE_INVOICE_COUNT * ITEMS_PER_INVOICE);
            ps.setInt(5, ITEMS_PER_INVOICE);
            ps.setInt(6, ITEM_COUNT);
            ps.executeUpdate();
        }
    }

    private void seedBulkSalesHistory(Connection conn, int userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                WITH customer_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn
                    FROM customer
                    WHERE tenant_id = ? AND name LIKE 'PERF CUSTOMER %'
                )
                INSERT INTO sales_invoice (invoice_no, customer_id, doctor_name, invoice_date, total_amount, discount_amount, taxable_amount, cgst_amount, sgst_amount, tax_amount, net_amount, payment_mode, payment_status, status, notes, created_by, paid_amount, balance_amount, round_off, tenant_id)
                SELECT 'PERF-SALE-' || lpad(gs::text, 6, '0'),
                       customer_map.id,
                       'SELF',
                       (CURRENT_DATE - ((gs - 1) % 365))::timestamp + interval '11 hours',
                       220.00,
                       0,
                       209.52,
                       5.24,
                       5.24,
                       10.48,
                       220.00,
                       'Cash',
                       'Paid',
                       'Active',
                       'Performance seed sales invoice',
                       ?,
                       220.00,
                       0,
                       0,
                       ?
                FROM generate_series(1, ?) AS gs
                JOIN customer_map ON customer_map.rn = ((gs - 1) % ?) + 1
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, userId);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, SALES_INVOICE_COUNT);
            ps.setInt(5, CUSTOMER_COUNT);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement("""
                WITH invoice_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn
                    FROM sales_invoice
                    WHERE tenant_id = ? AND invoice_no LIKE 'PERF-SALE-%'
                ),
                item_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn, hsn_code, mrp, purchase_rate, selling_rate
                    FROM item
                    WHERE tenant_id = ? AND name LIKE 'PERF ITEM %'
                )
                INSERT INTO sales_item (sales_id, item_id, batch_no, hsn_code, expiry_date, quantity, loose_quantity, unit_ratio, rate, mrp, item_price, discount_percent, discount_amount, taxable_value, tax_percent, cgst_amount, sgst_amount, tax_amount, net_amount, purchase_rate, free_quantity, tenant_id)
                SELECT invoice_map.id,
                       item_map.id,
                       'PBATCH' || lpad(item_map.rn::text, 8, '0'),
                       item_map.hsn_code,
                       CURRENT_DATE + (365 + ((item_map.rn % 365)::int)),
                       1,
                       0,
                       1.00,
                       ROUND((item_map.selling_rate / 1.05)::numeric, 2),
                       item_map.selling_rate,
                       ROUND((item_map.selling_rate / 1.05)::numeric, 2),
                       0,
                       0,
                       ROUND((item_map.selling_rate / 1.05)::numeric, 2),
                       5.00,
                       ROUND(((item_map.selling_rate - (item_map.selling_rate / 1.05)) / 2)::numeric, 2),
                       ROUND(((item_map.selling_rate - (item_map.selling_rate / 1.05)) / 2)::numeric, 2),
                       ROUND((item_map.selling_rate - (item_map.selling_rate / 1.05))::numeric, 2),
                       item_map.selling_rate,
                       item_map.purchase_rate,
                       0,
                       ?
                FROM generate_series(1, ?) AS seq(n)
                JOIN invoice_map ON invoice_map.rn = ((seq.n - 1) / ?) + 1
                JOIN item_map ON item_map.rn = ((seq.n - 1) % ?) + 1
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, PERF_TENANT_ID);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, SALES_INVOICE_COUNT * ITEMS_PER_INVOICE);
            ps.setInt(5, ITEMS_PER_INVOICE);
            ps.setInt(6, ITEM_COUNT);
            ps.executeUpdate();
        }
    }

    private void seedBulkPurchaseReturns(Connection conn, int userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                WITH purchase_map AS (
                    SELECT id, vendor_id, row_number() OVER (ORDER BY id) AS rn
                    FROM purchase_invoice
                    WHERE tenant_id = ? AND invoice_no LIKE 'PERF-PUR-%'
                )
                INSERT INTO purchase_return (return_no, purchase_id, vendor_id, return_date, total_amount, tax_amount, net_amount, reason, created_by, tenant_id, document_type, issue_type, claim_status, inventory_updated, financial_impact_applied)
                SELECT 'PERF-PRET-' || lpad(gs::text, 6, '0'),
                       purchase_map.id,
                       purchase_map.vendor_id,
                       (CURRENT_DATE - ((gs - 1) % 365))::timestamp + interval '16 hours',
                       84.00,
                       4.00,
                       84.00,
                       'Performance seed vendor return',
                       ?,
                       ?,
                       'Purchase Return',
                       'Damaged',
                       'Processed',
                       true,
                       false
                FROM generate_series(1, ?) AS gs
                JOIN purchase_map ON purchase_map.rn = gs
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, userId);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, PURCHASE_RETURN_COUNT);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement("""
                WITH return_map AS (
                    SELECT id, purchase_id
                    FROM purchase_return
                    WHERE tenant_id = ? AND return_no LIKE 'PERF-PRET-%'
                )
                INSERT INTO purchase_return_item (return_id, purchase_item_id, item_id, batch_no, quantity, loose_quantity, free_quantity, unit_ratio, rate, discount_amount, taxable_value, tax_amount, net_amount, tenant_id)
                SELECT return_map.id,
                       purchase_item.id,
                       purchase_item.item_id,
                       purchase_item.batch_no,
                       1,
                       0,
                       0,
                       COALESCE(purchase_item.unit_ratio, 1),
                       purchase_item.purchase_rate,
                       purchase_item.discount_amount,
                       COALESCE(purchase_item.purchase_rate, 0),
                       COALESCE(purchase_item.tax_amount, 0),
                       COALESCE(purchase_item.net_amount, purchase_item.purchase_rate),
                       ?
                FROM return_map
                JOIN LATERAL (
                    SELECT *
                    FROM purchase_item
                    WHERE purchase_id = return_map.purchase_id AND tenant_id = ?
                    ORDER BY id
                    LIMIT 1
                ) AS purchase_item ON true
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, PERF_TENANT_ID);
            ps.setInt(3, PERF_TENANT_ID);
            ps.executeUpdate();
        }
    }

    private void seedBulkSalesReturns(Connection conn, int userId) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement("""
                WITH sale_map AS (
                    SELECT id, row_number() OVER (ORDER BY id) AS rn
                    FROM sales_invoice
                    WHERE tenant_id = ? AND invoice_no LIKE 'PERF-SALE-%'
                )
                INSERT INTO sales_return (return_no, sales_id, return_date, total_amount, tax_amount, cgst_amount, sgst_amount, net_amount, redeemable_amount, credit_status, reason, created_by, tenant_id)
                SELECT 'PERF-SRET-' || lpad(gs::text, 6, '0'),
                       sale_map.id,
                       (CURRENT_DATE - ((gs - 1) % 365))::timestamp + interval '18 hours',
                       105.00,
                       5.00,
                       2.50,
                       2.50,
                       105.00,
                       105.00,
                       'Available',
                       'Performance seed sales return',
                       ?,
                       ?
                FROM generate_series(1, ?) AS gs
                JOIN sale_map ON sale_map.rn = gs
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, userId);
            ps.setInt(3, PERF_TENANT_ID);
            ps.setInt(4, SALES_RETURN_COUNT);
            ps.executeUpdate();
        }

        try (PreparedStatement ps = conn.prepareStatement("""
                WITH return_map AS (
                    SELECT id, sales_id
                    FROM sales_return
                    WHERE tenant_id = ? AND return_no LIKE 'PERF-SRET-%'
                )
                INSERT INTO sales_return_item (return_id, sales_item_id, item_id, batch_no, quantity, loose_quantity, free_quantity, unit_ratio, rate, price, discount_amount, taxable_value, tax_percent, tax_amount, cgst_amount, sgst_amount, net_amount, tenant_id)
                SELECT return_map.id,
                       sales_item.id,
                       sales_item.item_id,
                       sales_item.batch_no,
                       1,
                       0,
                       0,
                       COALESCE(sales_item.unit_ratio, 1),
                       sales_item.mrp,
                       sales_item.item_price,
                       sales_item.discount_amount,
                       sales_item.taxable_value,
                       sales_item.tax_percent,
                       sales_item.tax_amount,
                       sales_item.cgst_amount,
                       sales_item.sgst_amount,
                       sales_item.net_amount,
                       ?
                FROM return_map
                JOIN LATERAL (
                    SELECT *
                    FROM sales_item
                    WHERE sales_id = return_map.sales_id AND tenant_id = ?
                    ORDER BY id
                    LIMIT 1
                ) AS sales_item ON true
                """)) {
            ps.setInt(1, PERF_TENANT_ID);
            ps.setInt(2, PERF_TENANT_ID);
            ps.setInt(3, PERF_TENANT_ID);
            ps.executeUpdate();
        }
    }

    private void ensurePerformanceIndexes(Connection conn) throws SQLException {
        String[] statements = {
                "CREATE EXTENSION IF NOT EXISTS pg_trgm",
                "CREATE INDEX IF NOT EXISTS idx_sales_return_tenant_sales ON sales_return (tenant_id, sales_id)",
                "CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_purchase ON purchase_return (tenant_id, purchase_id)",
                "CREATE INDEX IF NOT EXISTS idx_purchase_return_tenant_date ON purchase_return (tenant_id, return_date DESC)",
                "CREATE INDEX IF NOT EXISTS idx_item_active_tenant_name_prefix ON item (tenant_id, lower(name) text_pattern_ops) WHERE is_active = true",
                "CREATE INDEX IF NOT EXISTS idx_item_active_tenant_barcode_prefix ON item (tenant_id, lower(barcode) text_pattern_ops) WHERE is_active = true AND barcode IS NOT NULL AND barcode <> ''",
                "CREATE INDEX IF NOT EXISTS idx_item_name_trgm ON item USING gin (lower(name) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_item_generic_trgm ON item USING gin (lower(generic_name) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_item_barcode_trgm ON item USING gin (lower(barcode) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_brand_name_trgm ON brand USING gin (lower(name) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_manufacturer_name_trgm ON manufacturer USING gin (lower(name) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_sales_invoice_invoice_no_trgm ON sales_invoice USING gin (lower(invoice_no) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_purchase_invoice_invoice_no_trgm ON purchase_invoice USING gin (lower(invoice_no) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_sales_return_return_no_trgm ON sales_return USING gin (lower(return_no) gin_trgm_ops)",
                "CREATE INDEX IF NOT EXISTS idx_purchase_return_return_no_trgm ON purchase_return USING gin (lower(return_no) gin_trgm_ops)"
        };

        for (String sql : statements) {
            try (Statement statement = conn.createStatement()) {
                statement.execute(sql);
            }
        }
    }

    private void analyzeTables(Connection conn) throws SQLException {
        String[] tables = {
                "vendor", "customer", "brand", "manufacturer", "category", "item", "item_batch", "purchase_invoice", "purchase_item",
                "sales_invoice", "sales_item", "purchase_return", "purchase_return_item",
                "sales_return", "sales_return_item"
        };
        for (String table : tables) {
            try (Statement statement = conn.createStatement()) {
                statement.execute("ANALYZE " + table);
            }
        }
    }

    private PurchaseInvoice buildPurchaseInvoice(PerfContext context, String suffix) {
        PurchaseItem item = new PurchaseItem();
        item.setItemId(context.flowItemId());
        item.setItemName(FLOW_ITEM_NAME);
        item.setBatchNo("PERF-PUR-BATCH-" + suffix);
        item.setExpiryDate(LocalDate.now().plusYears(2));
        item.setQuantity(10);
        item.setLooseQuantity(0);
        item.setFreeQuantity(1);
        item.setUnitRatio(BigDecimal.ONE);
        item.setPurchaseRate(new BigDecimal("80.00"));
        item.setMrp(new BigDecimal("105.00"));
        item.setDiscountPercent(BigDecimal.ZERO);
        item.setDiscountAmount(BigDecimal.ZERO);
        item.setTaxPercent(new BigDecimal("5.00"));
        item.setCgstAmount(new BigDecimal("2.00"));
        item.setSgstAmount(new BigDecimal("2.00"));
        item.setTaxAmount(new BigDecimal("4.00"));
        item.setNetAmount(new BigDecimal("84.00"));

        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo("PERF-BENCH-PUR-" + suffix);
        invoice.setVendorId(context.flowVendorId());
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(new BigDecimal("80.00"));
        invoice.setTaxAmount(new BigDecimal("4.00"));
        invoice.setNetAmount(new BigDecimal("84.00"));
        invoice.setRoundOff(BigDecimal.ZERO);
        invoice.setPaymentMode("Credit");
        invoice.setPaymentStatus("Pending");
        invoice.setPaidAmount(BigDecimal.ZERO);
        invoice.setBalanceAmount(new BigDecimal("84.00"));
        invoice.setNotes("Performance benchmark purchase");
        invoice.setItems(List.of(item));
        return invoice;
    }

    private SaleInvoice buildSaleInvoice(PerfContext context) {
        BigDecimal itemPrice = new BigDecimal("100.00");
        BigDecimal cgst = new BigDecimal("2.50");
        BigDecimal sgst = new BigDecimal("2.50");
        BigDecimal tax = cgst.add(sgst);
        BigDecimal net = itemPrice.add(tax);

        SaleItem item = new SaleItem();
        item.setItemId(context.flowItemId());
        item.setItemName(FLOW_ITEM_NAME);
        item.setBatchNo(FLOW_BATCH);
        item.setHsnCode("3004");
        item.setExpiryDate(LocalDate.now().plusYears(2));
        item.setQuantity(1);
        item.setLooseQuantity(0);
        item.setFreeQuantity(0);
        item.setUnitRatio(BigDecimal.ONE);
        item.setMrp(net);
        item.setItemPrice(itemPrice);
        item.setDiscountPercent(BigDecimal.ZERO);
        item.setDiscountAmount(BigDecimal.ZERO);
        item.setTaxableValue(itemPrice);
        item.setTaxPercent(new BigDecimal("5.00"));
        item.setCgstAmount(cgst);
        item.setSgstAmount(sgst);
        item.setTaxAmount(tax);
        item.setNetAmount(net);
        item.setPurchaseRate(new BigDecimal("80.00"));

        SaleInvoice invoice = new SaleInvoice();
        invoice.setCustomerId(context.flowCustomerId());
        invoice.setCustomerName(FLOW_CUSTOMER_NAME);
        invoice.setDoctorName("SELF");
        invoice.setInvoiceDate(LocalDateTime.now());
        invoice.setTotalAmount(net);
        invoice.setDiscountAmount(BigDecimal.ZERO);
        invoice.setTaxableAmount(itemPrice);
        invoice.setCgstAmount(cgst);
        invoice.setSgstAmount(sgst);
        invoice.setTaxAmount(tax);
        invoice.setNetAmount(net);
        invoice.setRoundOff(BigDecimal.ZERO);
        invoice.setPaymentMode("Cash");
        invoice.setStatus("Active");
        invoice.setItems(List.of(item));
        invoice.setPayments(List.of());
        return invoice;
    }

    private PurchaseReturnItem loadPurchaseReturnItem(int purchaseId) throws SQLException {
        String sql = "SELECT id, item_id, batch_no, purchase_rate, tax_amount, net_amount, discount_amount, unit_ratio " +
                "FROM purchase_item WHERE purchase_id = ? AND tenant_id = ? ORDER BY id LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, purchaseId);
            ps.setInt(2, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("No purchase item found for purchase " + purchaseId);
                }
                PurchaseReturnItem item = new PurchaseReturnItem();
                item.setPurchaseItemId(rs.getInt("id"));
                item.setItemId(rs.getInt("item_id"));
                item.setItemName(FLOW_ITEM_NAME);
                item.setBatchNo(rs.getString("batch_no"));
                item.setQuantity(1);
                item.setFreeQuantity(0);
                item.setLooseQuantity(0);
                item.setUnitRatio(rs.getBigDecimal("unit_ratio"));
                item.setRate(rs.getBigDecimal("purchase_rate"));
                item.setDiscountAmount(rs.getBigDecimal("discount_amount"));
                item.setTaxableValue(rs.getBigDecimal("purchase_rate"));
                item.setTaxAmount(rs.getBigDecimal("tax_amount"));
                item.setNetAmount(rs.getBigDecimal("net_amount"));
                return item;
            }
        }
    }

    private SaleReturnItem loadSaleReturnItem(int saleId) throws SQLException {
        String sql = "SELECT id, item_id, batch_no, mrp, item_price, discount_amount, taxable_value, tax_percent, tax_amount, cgst_amount, sgst_amount, net_amount, unit_ratio " +
                "FROM sales_item WHERE sales_id = ? AND tenant_id = ? ORDER BY id LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, saleId);
            ps.setInt(2, PERF_TENANT_ID);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    throw new SQLException("No sale item found for sale " + saleId);
                }
                SaleReturnItem item = new SaleReturnItem();
                item.setSalesItemId(rs.getInt("id"));
                item.setItemId(rs.getInt("item_id"));
                item.setItemName(FLOW_ITEM_NAME);
                item.setBatchNo(rs.getString("batch_no"));
                item.setQuantity(1);
                item.setFreeQuantity(0);
                item.setLooseQuantity(0);
                item.setUnitRatio(rs.getBigDecimal("unit_ratio"));
                item.setMrp(rs.getBigDecimal("mrp"));
                item.setPrice(rs.getBigDecimal("item_price"));
                item.setDiscountAmount(rs.getBigDecimal("discount_amount"));
                item.setTaxableValue(rs.getBigDecimal("taxable_value"));
                item.setTaxPercent(rs.getBigDecimal("tax_percent"));
                item.setTaxAmount(rs.getBigDecimal("tax_amount"));
                item.setCgstAmount(rs.getBigDecimal("cgst_amount"));
                item.setSgstAmount(rs.getBigDecimal("sgst_amount"));
                item.setNetAmount(rs.getBigDecimal("net_amount"));
                return item;
            }
        }
    }

    private Metric measure(String name, int warmups, int iterations, ThrowingRunnable action) throws Exception {
        for (int i = 0; i < warmups; i++) {
            action.run();
        }

        List<Long> samples = new ArrayList<>();
        for (int i = 0; i < iterations; i++) {
            long start = System.nanoTime();
            action.run();
            samples.add(elapsedMs(start));
        }

        Collections.sort(samples);
        long min = samples.get(0);
        long max = samples.get(samples.size() - 1);
        long sum = 0;
        for (long sample : samples) {
            sum += sample;
        }
        long avg = Math.round((double) sum / samples.size());
        long p95 = samples.get(Math.min(samples.size() - 1, (int) Math.ceil(samples.size() * 0.95) - 1));
        return new Metric(name, min, avg, p95, max, samples);
    }

    private void printSummary(long seedMs, List<Metric> metrics) throws SQLException {
        System.out.println("Core flow performance benchmark");
        System.out.println("tenant_id=" + PERF_TENANT_ID);
        System.out.println("seed_time_ms=" + seedMs);
        System.out.println("row_counts=" + currentCounts());
        for (Metric metric : metrics) {
            System.out.printf("%s -> min=%dms avg=%dms p95=%dms max=%dms samples=%s%n",
                    metric.name(), metric.minMs(), metric.avgMs(), metric.p95Ms(), metric.maxMs(), metric.samples());
        }
    }

    private void assertTargets(List<Metric> metrics) {
        assertWithin(metrics, "Item barcode lookup", 150);
        assertWithin(metrics, "Item prefix search", 400);
        assertWithin(metrics, "Inventory page load", 1500);
        assertWithin(metrics, "Inventory search page", 1200);
        assertWithin(metrics, "Inventory intelligence page", 1500);
        assertWithin(metrics, "Inventory intelligence search", 1200);
        assertWithin(metrics, "Procurement history (30d)", 2500);
        assertWithin(metrics, "Procurement history search", 1200);
        assertWithin(metrics, "Sales history page (30d)", 1500);
        assertWithin(metrics, "Sales history search", 800);
        assertWithin(metrics, "Sales return history page", 1000);
        assertWithin(metrics, "Sales return history search", 800);
        assertWithin(metrics, "Vendor return history (30d)", 1500);
        assertWithin(metrics, "Vendor return history search", 800);
        assertWithin(metrics, "Customer lookup search", 500);
        assertWithin(metrics, "Vendor lookup search", 500);
        assertWithin(metrics, "Save purchase", 2000);
        assertWithin(metrics, "Save sale", 2000);
        assertWithin(metrics, "Save customer return", 2000);
        assertWithin(metrics, "Save vendor return", 2000);
    }

    private void assertWithin(List<Metric> metrics, String metricName, long maxP95Ms) {
        for (Metric metric : metrics) {
            if (metric.name().equals(metricName) && metric.p95Ms() > maxP95Ms) {
                throw new AssertionError(metricName + " exceeded target: p95=" + metric.p95Ms() + "ms, target=" + maxP95Ms + "ms");
            }
        }
    }

    private String currentCounts() throws SQLException {
        String sql = """
                SELECT 'vendor=' || COUNT(*) FROM vendor WHERE tenant_id = ?
                UNION ALL SELECT 'customer=' || COUNT(*) FROM customer WHERE tenant_id = ?
                UNION ALL SELECT 'item=' || COUNT(*) FROM item WHERE tenant_id = ?
                UNION ALL SELECT 'item_batch=' || COUNT(*) FROM item_batch WHERE tenant_id = ?
                UNION ALL SELECT 'purchase_invoice=' || COUNT(*) FROM purchase_invoice WHERE tenant_id = ?
                UNION ALL SELECT 'purchase_item=' || COUNT(*) FROM purchase_item WHERE tenant_id = ?
                UNION ALL SELECT 'sales_invoice=' || COUNT(*) FROM sales_invoice WHERE tenant_id = ?
                UNION ALL SELECT 'sales_item=' || COUNT(*) FROM sales_item WHERE tenant_id = ?
                UNION ALL SELECT 'purchase_return=' || COUNT(*) FROM purchase_return WHERE tenant_id = ?
                UNION ALL SELECT 'purchase_return_item=' || COUNT(*) FROM purchase_return_item WHERE tenant_id = ?
                UNION ALL SELECT 'sales_return=' || COUNT(*) FROM sales_return WHERE tenant_id = ?
                UNION ALL SELECT 'sales_return_item=' || COUNT(*) FROM sales_return_item WHERE tenant_id = ?
                """;
        List<String> parts = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            for (int i = 1; i <= 12; i++) {
                ps.setInt(i, PERF_TENANT_ID);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    parts.add(rs.getString(1));
                }
            }
        }
        return String.join(", ", parts);
    }

    private Integer queryForNullableInt(Connection conn, String sql) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            if (rs.next()) {
                return rs.getInt(1);
            }
            return null;
        }
    }

    private int queryForInt(Connection conn, String sql, Object... params) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            bind(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("No result for query: " + sql);
    }

    private int queryRequiredId(Connection conn, String sql, Object... params) throws SQLException {
        return queryForInt(conn, sql, params);
    }

    private long elapsedMs(long startNanos) {
        return Math.round((System.nanoTime() - startNanos) / 1_000_000.0);
    }

    private String uniqueSuffix(String prefix) {
        return prefix + "-" + System.currentTimeMillis();
    }

    private void bind(PreparedStatement ps, Object... params) throws SQLException {
        for (int i = 0; i < params.length; i++) {
            Object value = params[i];
            int index = i + 1;
            if (value instanceof Integer intValue) {
                ps.setInt(index, intValue);
            } else if (value instanceof Long longValue) {
                ps.setLong(index, longValue);
            } else if (value instanceof BigDecimal bigDecimal) {
                ps.setBigDecimal(index, bigDecimal);
            } else if (value instanceof LocalDate localDate) {
                ps.setDate(index, Date.valueOf(localDate));
            } else if (value instanceof LocalDateTime localDateTime) {
                ps.setTimestamp(index, Timestamp.valueOf(localDateTime));
            } else if (value == null) {
                ps.setObject(index, null);
            } else {
                ps.setObject(index, value);
            }
        }
    }

    @FunctionalInterface
    private interface ThrowingRunnable {
        void run() throws Exception;
    }

    @FunctionalInterface
    private interface SqlBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private record PerfContext(int userId, int flowVendorId, int flowCustomerId, int flowItemId) {
    }

    private record Metric(String name, long minMs, long avgMs, long p95Ms, long maxMs, List<Long> samples) {
    }
}
