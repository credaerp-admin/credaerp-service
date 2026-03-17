package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PurchaseDAO {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseDAO.class);
    private AuditDAO auditDAO = new AuditDAO();
    private VendorDAO vendorDAO = new VendorDAO();

    public int savePurchase(PurchaseInvoice invoice) {
        Connection conn = null;
        PreparedStatement psInvoice = null;
        PreparedStatement psItem = null;
        PreparedStatement psBatch = null;
        PreparedStatement psUpdateMaster = null;
        ResultSet generatedKeys = null;
        int invoiceId = 0;

        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            // Insert Purchase Invoice
            String sqlInvoice = "INSERT INTO purchase_invoice (invoice_no, vendor_id, invoice_date, total_amount, " +
                    "tax_amount, net_amount, payment_mode, payment_status, notes, created_by, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            // Generate invoice number if not provided
            String invNo = invoice.getInvoiceNo();
            if (invNo == null || invNo.trim().isEmpty()) {
                invNo = generateSequentialInvoiceNo("PURCHASE", "PUR-");
            }
            invoice.setInvoiceNo(invNo);

            psInvoice = conn.prepareStatement(sqlInvoice, Statement.RETURN_GENERATED_KEYS);
            psInvoice.setString(1, invNo);
            psInvoice.setObject(2, invoice.getVendorId() > 0 ? invoice.getVendorId() : null);
            psInvoice.setDate(3, Date.valueOf(invoice.getInvoiceDate()));
            psInvoice.setBigDecimal(4, invoice.getTotalAmount());
            psInvoice.setBigDecimal(5, invoice.getTaxAmount());
            psInvoice.setBigDecimal(6, invoice.getNetAmount());
            psInvoice.setString(7, invoice.getPaymentMode());
            psInvoice.setString(8, invoice.getPaymentStatus());
            psInvoice.setString(9, invoice.getNotes());
            psInvoice.setInt(10, SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1);
            psInvoice.setInt(11, TenantContext.getCurrentTenantId());
            psInvoice.executeUpdate();

            try (ResultSet rs = psInvoice.getGeneratedKeys()) {
                if (rs.next()) {
                    invoiceId = rs.getInt(1);
                }
            }

            // Insert Purchase Items mapping
            String sqlItem = "INSERT INTO purchase_item (purchase_id, item_id, batch_no, expiry_date, quantity, " +
                    "loose_quantity, free_quantity, rate, " +
                    "tax_percent, tax_amount, net_amount) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            psItem = conn.prepareStatement(sqlItem);

            // Upsert batch info (Crucial for Medical/Inward stock)
            String sqlBatchUpsert = "INSERT INTO item_batch (item_id, batch_no, expiry_date, quantity, purchase_rate, mrp) "
                    +
                    "VALUES (?, ?, ?, ?, ?, ?) " +
                    "ON CONFLICT (item_id, batch_no) " +
                    "DO UPDATE SET quantity = item_batch.quantity + EXCLUDED.quantity, " +
                    "expiry_date = EXCLUDED.expiry_date, purchase_rate = EXCLUDED.purchase_rate, mrp = EXCLUDED.mrp";
            psBatch = conn.prepareStatement(sqlBatchUpsert);

            // Update item master stock total
            String sqlUpdateMasterStock = "UPDATE item SET current_stock = current_stock + ?, purchase_rate = ?, mrp = ? WHERE id = ?";
            psUpdateMaster = conn.prepareStatement(sqlUpdateMasterStock);

            for (PurchaseItem item : invoice.getItems()) {
                // To Insert records into bridge table
                psItem.setInt(1, invoiceId);
                psItem.setInt(2, item.getItemId());
                psItem.setString(3, item.getBatchNo());
                psItem.setDate(4, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                psItem.setInt(5, item.getQuantity());
                psItem.setInt(6, item.getLooseQuantity());
                psItem.setInt(7, item.getFreeQuantity());
                psItem.setBigDecimal(8, item.getPurchaseRate());
                psItem.setBigDecimal(9, item.getTaxPercent());
                psItem.setBigDecimal(10, item.getTaxAmount());
                psItem.setBigDecimal(11, item.getNetAmount());
                psItem.addBatch();

                // To Upsert the batch info — total stock = qty + freeQty
                int totalStockQty = item.getQuantity() + item.getFreeQuantity();
                psBatch.setInt(1, item.getItemId());
                psBatch.setString(2, item.getBatchNo());
                psBatch.setDate(3, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                psBatch.setInt(4, totalStockQty);
                psBatch.setBigDecimal(5, item.getPurchaseRate());
                psBatch.setBigDecimal(6, item.getMrp());
                psBatch.addBatch();

                // Increase total inventory count in master table
                psUpdateMaster.setInt(1, totalStockQty);
                psUpdateMaster.setBigDecimal(2, item.getPurchaseRate());
                psUpdateMaster.setBigDecimal(3, item.getMrp());
                psUpdateMaster.setInt(4, item.getItemId());
                psUpdateMaster.addBatch();
            }
            psItem.executeBatch();
            psBatch.executeBatch();
            psUpdateMaster.executeBatch();

            // Update Vendor Outstanding Balance if not paid
            if (invoice.getVendorId() > 0 && !"Paid".equalsIgnoreCase(invoice.getPaymentStatus())) {
                vendorDAO.updateOutstandingBalance(conn, invoice.getVendorId(), invoice.getNetAmount());
            }

            conn.commit();
            
            auditDAO.log("purchase_invoice", invoiceId, "INSERT", 
                    "Purchase invoice " + invoice.getInvoiceNo() + " entered for Rs. " + invoice.getNetAmount());
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.error("Error during rollback in savePurchase", ex);
                }
            }
            logger.error("Error saving purchase invoice", e);
            return 0;
        } finally {
            try {
                if (psInvoice != null)
                    psInvoice.close();
            } catch (SQLException e) {
            }
            try {
                if (psItem != null)
                    psItem.close();
            } catch (SQLException e) {
            }
            try {
                if (psBatch != null)
                    psBatch.close();
            } catch (SQLException e) {
            }
            try {
                if (psUpdateMaster != null)
                    psUpdateMaster.close();
            } catch (SQLException e) {
            }
            try {
                if (conn != null) {
                    conn.setAutoCommit(true);
                    conn.close();
                }
            } catch (SQLException e) {
                logger.error("Error closing connection or setting auto-commit in savePurchase", e);
            }
        }
        return invoiceId;
    }

    public List<PurchaseInvoice> getInvoicesByDateRange(LocalDateTime start, LocalDateTime end) {
        List<PurchaseInvoice> invoices = new ArrayList<>();
        String sql = "SELECT p.*, v.name as vendor_name FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id " +
                "WHERE (p.invoice_date BETWEEN ? AND ?) AND p.tenant_id = ? " +
                "ORDER BY p.invoice_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(start.toLocalDate()));
            ps.setDate(2, Date.valueOf(end.toLocalDate()));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseInvoice invoice = mapResultSetToPurchaseInvoice(rs);
                    invoice.setItems(getItemsForPurchaseInvoice(conn, invoice.getId()));
                    invoices.add(invoice);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving purchase invoices by date range", e);
        }
        return invoices;
    }

    private PurchaseInvoice mapResultSetToPurchaseInvoice(ResultSet rs) throws SQLException {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setId(rs.getInt("id"));
        invoice.setInvoiceNo(rs.getString("invoice_no"));
        invoice.setVendorId(rs.getInt("vendor_id"));
        invoice.setVendorName(rs.getString("vendor_name"));
        invoice.setInvoiceDate(rs.getDate("invoice_date").toLocalDate());
        invoice.setTotalAmount(rs.getBigDecimal("total_amount"));
        invoice.setDiscountAmount(rs.getBigDecimal("discount_amount"));
        invoice.setTaxAmount(rs.getBigDecimal("tax_amount"));
        invoice.setNetAmount(rs.getBigDecimal("net_amount"));
        invoice.setPaymentMode(rs.getString("payment_mode"));
        invoice.setPaymentStatus(rs.getString("payment_status"));
        invoice.setNotes(rs.getString("notes"));
        return invoice;
    }

    private List<PurchaseItem> getItemsForPurchaseInvoice(Connection conn, int invoiceId) throws SQLException {
        List<PurchaseItem> items = new ArrayList<>();
        String sql = "SELECT pi.*, i.name as item_name, i.generic_name FROM purchase_item pi " +
                "JOIN item i ON pi.item_id = i.id " +
                "WHERE pi.purchase_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseItem item = new PurchaseItem();
                    item.setId(rs.getInt("id"));
                    item.setPurchaseId(rs.getInt("purchase_id"));
                    item.setItemId(rs.getInt("item_id"));
                    item.setItemName(rs.getString("item_name"));
                    item.setGenericName(rs.getString("generic_name"));
                    item.setBatchNo(rs.getString("batch_no"));
                    item.setExpiryDate(rs.getDate("expiry_date") != null ? rs.getDate("expiry_date").toLocalDate() : null);
                    item.setQuantity(rs.getInt("quantity"));
                    item.setLooseQuantity(rs.getInt("loose_quantity"));
                    item.setFreeQuantity(rs.getInt("free_quantity"));
                    item.setPurchaseRate(rs.getBigDecimal("purchase_rate"));
                    item.setMrp(rs.getBigDecimal("mrp"));
                    item.setDiscountAmount(rs.getBigDecimal("discount_amount"));
                    item.setTaxAmount(rs.getBigDecimal("tax_amount"));
                    item.setNetAmount(rs.getBigDecimal("net_amount"));
                    items.add(item);
                }
            }
        }
        return items;
    }

    private String generateSequentialInvoiceNo(String counterType, String prefix) {
        String financialYear = getCurrentFinancialYear();
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            String selectSql = "SELECT last_number FROM invoice_counter " +
                    "WHERE counter_type = ? AND financial_year = ? AND tenant_id = ? FOR UPDATE";
            String updateSql = "UPDATE invoice_counter SET last_number = last_number + 1 " +
                    "WHERE counter_type = ? AND financial_year = ? AND tenant_id = ?";
            String insertSql = "INSERT INTO invoice_counter (counter_type, financial_year, last_number, prefix, tenant_id) " +
                    "VALUES (?, ?, 1, ?, ?)";
            
            int nextNumber;
            int tenantId = TenantContext.getCurrentTenantId();
            try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                ps.setString(1, counterType);
                ps.setString(2, financialYear);
                ps.setInt(3, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        nextNumber = rs.getInt("last_number") + 1;
                        try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
                            updatePs.setString(1, counterType);
                            updatePs.setString(2, financialYear);
                            updatePs.setInt(3, tenantId);
                            updatePs.executeUpdate();
                        }
                    } else {
                        nextNumber = 1;
                        try (PreparedStatement insertPs = conn.prepareStatement(insertSql)) {
                            insertPs.setString(1, counterType);
                            insertPs.setString(2, financialYear);
                            insertPs.setString(3, prefix);
                            insertPs.setInt(4, tenantId);
                            insertPs.executeUpdate();
                        }
                    }
                }
            }
            conn.commit();
            return prefix + financialYear + "/" + String.format("%04d", nextNumber);
        } catch (SQLException e) {
            logger.error("Error generating sequential invoice number", e);
            return prefix + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        }
    }

    public List<PurchaseInvoice> getInvoicesByCriteria(String query, java.time.LocalDate start, java.time.LocalDate end) {
        List<PurchaseInvoice> invoices = new ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT p.*, v.name as vendor_name FROM purchase_invoice p " +
                "LEFT JOIN vendor v ON p.vendor_id = v.id " +
                "WHERE p.tenant_id = ? ");
        
        if (start != null) sql.append(" AND p.invoice_date >= ? ");
        if (end != null) sql.append(" AND p.invoice_date <= ? ");
        if (query != null && !query.isEmpty()) {
            sql.append(" AND (p.invoice_no ILIKE ? OR v.name ILIKE ?) ");
        }
        sql.append(" ORDER BY p.invoice_date DESC, p.id DESC");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIdx = 1;
            ps.setInt(paramIdx++, TenantContext.getCurrentTenantId());
            if (start != null) ps.setDate(paramIdx++, Date.valueOf(start));
            if (end != null) ps.setDate(paramIdx++, Date.valueOf(end));
            if (query != null && !query.isEmpty()) {
                String q = "%" + query + "%";
                ps.setString(paramIdx++, q);
                ps.setString(paramIdx++, q);
            }
            
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PurchaseInvoice invoice = mapResultSetToPurchaseInvoice(rs);
                    // Items can be loaded on demand or here
                    invoices.add(invoice);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving purchase invoices by criteria", e);
        }
        return invoices;
    }

    public List<PurchaseItem> getItemsByPurchaseId(int purchaseId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return getItemsForPurchaseInvoice(conn, purchaseId);
        } catch (SQLException e) {
            logger.error("Error retrieving items for purchase ID: {}", purchaseId, e);
            return new ArrayList<>();
        }
    }

    private String getCurrentFinancialYear() {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        if (month < 4) return String.format("%02d%02d", (year - 1) % 100, year % 100);
        else return String.format("%02d%02d", year % 100, (year + 1) % 100);
    }
}
