package com.saitech.pos.dao;

import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.model.SaleReturnItem;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.sql.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class SaleDAO {

    private static final Logger logger = LoggerFactory.getLogger(SaleDAO.class);
    private AuditDAO auditDAO = new AuditDAO();

    public int saveSale(SaleInvoice invoice) {
        if (invoice == null || invoice.getItems() == null || invoice.getItems().isEmpty()) {
            logger.warn("Validation failed: Sale invoice must have items.");
            return 0;
        }
        for (SaleItem item : invoice.getItems()) {
            if (item.getItemId() <= 0 || item.getQuantity() <= 0) {
                logger.warn("Validation failed: Invalid item ID or quantity in invoice.");
                return 0;
            }
        }

        Connection conn = null;
        PreparedStatement psInvoice = null;
        PreparedStatement psItem = null;
        PreparedStatement psBatch = null;
        ResultSet generatedKeys = null;
        int invoiceId = 0;

        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            // Generate invoice number
            String invoiceNo = generateInvoiceNo();

            // Insert invoice with all required fields (16 parameters)
            String sqlInvoice = "INSERT INTO sales_invoice (" +
                    "invoice_no, customer_id, doctor_name, invoice_date, " +
                    "total_amount, discount_amount, taxable_amount, " +
                    "cgst_amount, sgst_amount, tax_amount, net_amount, " +
                    "payment_mode, payment_status, status, notes, created_by, " +
                    "applied_credit_note_no, applied_credit_amount, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            psInvoice = conn.prepareStatement(sqlInvoice, Statement.RETURN_GENERATED_KEYS);

            int paramIndex = 1;
            psInvoice.setString(paramIndex++, invoiceNo);
            psInvoice.setObject(paramIndex++, invoice.getCustomerId() > 0 ? invoice.getCustomerId() : null);
            psInvoice.setString(paramIndex++, invoice.getDoctorName());
            psInvoice.setTimestamp(paramIndex++, Timestamp.valueOf(invoice.getInvoiceDate()));
            psInvoice.setBigDecimal(paramIndex++, invoice.getTotalAmount() != null ? invoice.getTotalAmount() : BigDecimal.ZERO);
            psInvoice.setBigDecimal(paramIndex++, invoice.getDiscountAmount() != null ? invoice.getDiscountAmount() : BigDecimal.ZERO);
            psInvoice.setBigDecimal(paramIndex++, invoice.getTaxableAmount() != null ? invoice.getTaxableAmount() : BigDecimal.ZERO);
            psInvoice.setBigDecimal(paramIndex++, invoice.getCgstAmount() != null ? invoice.getCgstAmount() : BigDecimal.ZERO);
            psInvoice.setBigDecimal(paramIndex++, invoice.getSgstAmount() != null ? invoice.getSgstAmount() : BigDecimal.ZERO);
            psInvoice.setBigDecimal(paramIndex++, invoice.getTaxAmount() != null ? invoice.getTaxAmount() : BigDecimal.ZERO);
            psInvoice.setBigDecimal(paramIndex++, invoice.getNetAmount() != null ? invoice.getNetAmount() : BigDecimal.ZERO);
            psInvoice.setString(paramIndex++, invoice.getPaymentMode());
            psInvoice.setString(paramIndex++, invoice.getPaymentStatus());
            psInvoice.setString(paramIndex++, invoice.getStatus() != null ? invoice.getStatus() : "Active");
            psInvoice.setString(paramIndex++, invoice.getNotes());
            psInvoice.setInt(paramIndex++, SessionManager.getCurrentUser().getId());
            psInvoice.setString(paramIndex++, invoice.getAppliedCreditNoteNo());
            psInvoice.setBigDecimal(paramIndex++, invoice.getAppliedCreditAmount() != null ? invoice.getAppliedCreditAmount() : BigDecimal.ZERO);
            psInvoice.setInt(paramIndex++, TenantContext.getCurrentTenantId());

            psInvoice.executeUpdate();

            generatedKeys = psInvoice.getGeneratedKeys();
            if (generatedKeys.next()) {
                invoiceId = generatedKeys.getInt(1);
            }

            // Insert items with all fields including rate (18 parameters)
            String sqlItem = "INSERT INTO sales_item (" +
                    "sales_id, item_id, batch_no, hsn_code, expiry_date, quantity, " +
                    "rate, mrp, item_price, discount_percent, discount_amount, taxable_value, " +
                    "tax_percent, cgst_amount, sgst_amount, tax_amount, net_amount, purchase_rate, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            psItem = conn.prepareStatement(sqlItem);

            String sqlBatchUpdate = "UPDATE item_batch SET quantity = quantity - ? WHERE item_id = ? AND batch_no = ? AND tenant_id = ?";
            psBatch = conn.prepareStatement(sqlBatchUpdate);

            for (SaleItem item : invoice.getItems()) {
                paramIndex = 1;
                psItem.setInt(paramIndex++, invoiceId);
                psItem.setInt(paramIndex++, item.getItemId());
                psItem.setString(paramIndex++, item.getBatchNo());
                psItem.setString(paramIndex++, item.getHsnCode());
                psItem.setDate(paramIndex++, item.getExpiryDate() != null ? Date.valueOf(item.getExpiryDate()) : null);
                psItem.setInt(paramIndex++, item.getQuantity());

                // Set rate (use selling price - for now use itemPrice as rate)
                BigDecimal rate = item.getItemPrice() != null ? item.getItemPrice() :
                        (item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, rate);

                psItem.setBigDecimal(paramIndex++, item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getItemPrice() != null ? item.getItemPrice() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getDiscountPercent() != null ? item.getDiscountPercent() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getDiscountAmount() != null ? item.getDiscountAmount() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getTaxableValue() != null ? item.getTaxableValue() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getTaxPercent() != null ? item.getTaxPercent() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getCgstAmount() != null ? item.getCgstAmount() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getSgstAmount() != null ? item.getSgstAmount() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getTaxAmount() != null ? item.getTaxAmount() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getNetAmount() != null ? item.getNetAmount() : BigDecimal.ZERO);
                psItem.setBigDecimal(paramIndex++, item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO);
                psItem.setInt(paramIndex++, TenantContext.getCurrentTenantId());
                psItem.addBatch();

                // Update batch stock
                psBatch.setInt(1, item.getQuantity());
                psBatch.setInt(2, item.getItemId());
                psBatch.setString(3, item.getBatchNo());
                psBatch.setInt(4, TenantContext.getCurrentTenantId());
                psBatch.addBatch();
            }
            psItem.executeBatch();
            psBatch.executeBatch();

            // Update item master stock
            updateItemStock(conn, invoice.getItems());

            // Update customer loyalty points if applicable
            if (invoice.getCustomerId() > 0) {
                updateLoyaltyPoints(conn, invoice.getCustomerId(), invoice.getNetAmount());
            }

            // Deduct from Credit Note if applied
            if (invoice.getAppliedCreditNoteNo() != null && !invoice.getAppliedCreditNoteNo().isEmpty() && 
                invoice.getAppliedCreditAmount() != null && invoice.getAppliedCreditAmount().compareTo(BigDecimal.ZERO) > 0) {
                
                String sqlUpdateCredit = "UPDATE sales_return SET redeemable_amount = redeemable_amount - ?, " +
                        "credit_status = CASE WHEN (redeemable_amount - ?) <= 0 THEN 'Redeemed' ELSE 'Available' END " +
                        "WHERE return_no = ? AND tenant_id = ?";
                try (PreparedStatement psCredit = conn.prepareStatement(sqlUpdateCredit)) {
                    psCredit.setBigDecimal(1, invoice.getAppliedCreditAmount());
                    psCredit.setBigDecimal(2, invoice.getAppliedCreditAmount());
                    psCredit.setString(3, invoice.getAppliedCreditNoteNo());
                    psCredit.setInt(4, TenantContext.getCurrentTenantId());
                    psCredit.executeUpdate();
                }
            }

            conn.commit();
            invoice.setInvoiceNo(invoiceNo);

            // Audit trail for regulatory compliance
            auditDAO.log("sales_invoice", invoiceId, "INSERT",
                    "Sale invoice " + invoiceNo + " created for Rs. " + invoice.getNetAmount() +
                    " | Customer: " + (invoice.getCustomerName() != null ? invoice.getCustomerName() : "Walk-in"));
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException ex) {
                    logger.error("Error during rollback in saveSale", ex);
                }
            }
            logger.error("Error saving sale invoice", e);
            return 0;
        } finally {
            try { if (psInvoice != null) psInvoice.close(); } catch (SQLException e) {}
            try { if (psItem != null) psItem.close(); } catch (SQLException e) {}
            try { if (psBatch != null) psBatch.close(); } catch (SQLException e) {}
            try { if (generatedKeys != null) generatedKeys.close(); } catch (SQLException e) {}
            try { if (conn != null) { conn.setAutoCommit(true); conn.close(); } } catch (SQLException e) {}
        }
        return invoiceId;
    }

    private void updateItemStock(Connection conn, List<SaleItem> items) throws SQLException {
        String sql = "UPDATE item SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (SaleItem item : items) {
                ps.setInt(1, item.getQuantity());
                ps.setInt(2, item.getItemId());
                ps.setInt(3, TenantContext.getCurrentTenantId());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private void updateLoyaltyPoints(Connection conn, int customerId, BigDecimal amount) throws SQLException {
        int points = amount.divide(new BigDecimal(100), 0, RoundingMode.DOWN).intValue();
        String sql = "UPDATE customer SET loyalty_points = loyalty_points + ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, points);
            ps.setInt(2, customerId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        }
    }

    private String generateInvoiceNo() {
        return generateSequentialInvoiceNo("SALE", Constants.INVOICE_PREFIX);
    }

    /**
     * Generate sequential invoice number per financial year.
     * Format: {prefix}{FY}/NNNN (e.g., SALE-2526/0001)
     * Uses database-level locking for concurrency safety.
     */
    private String generateSequentialInvoiceNo(String counterType, String prefix) {
        String financialYear = getCurrentFinancialYear();
        
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            
            // Try to get and increment the counter with row-level lock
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
                ResultSet rs = ps.executeQuery();
                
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
            
            conn.commit();
            return prefix + financialYear + "/" + String.format("%04d", nextNumber);
            
        } catch (SQLException e) {
            logger.error("Error generating sequential invoice number, falling back to timestamp", e);
            // Fallback to timestamp-based
            DateTimeFormatter formatter = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
            return prefix + LocalDateTime.now().format(formatter);
        }
    }

    /**
     * Get current financial year string (e.g., "2526" for Apr 2025 - Mar 2026).
     */
    private String getCurrentFinancialYear() {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        // Financial year starts in April (month 4)
        if (month < 4) {
            return String.format("%02d%02d", (year - 1) % 100, year % 100);
        } else {
            return String.format("%02d%02d", year % 100, (year + 1) % 100);
        }
    }

    public List<SaleInvoice> getTodaySales() {
        List<SaleInvoice> invoices = new ArrayList<>();
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id " +
                "WHERE DATE(s.invoice_date) = CURRENT_DATE AND s.tenant_id = ? " +
                "ORDER BY s.invoice_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    invoices.add(mapResultSetToSaleInvoice(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving invoices by date range", e);
        }
        return invoices;
    }

    public SaleInvoice getInvoiceById(int id) {
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id " +
                "WHERE s.id = ? AND s.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    SaleInvoice invoice = mapResultSetToSaleInvoice(rs);
                    invoice.setItems(getItemsForInvoice(conn, id));
                    return invoice;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving invoice by ID: {}", id, e);
        }
        return null;
    }

    private List<SaleItem> getItemsForInvoice(Connection conn, int invoiceId) throws SQLException {
        List<SaleItem> items = new ArrayList<>();
        String sql = "SELECT si.*, i.name as item_name, i.generic_name FROM sales_item si " +
                "JOIN item i ON si.item_id = i.id " +
                "WHERE si.sales_id = ?";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, invoiceId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                SaleItem item = new SaleItem();
                item.setId(rs.getInt("id"));
                item.setSalesId(rs.getInt("sales_id"));
                item.setItemId(rs.getInt("item_id"));
                item.setItemName(rs.getString("item_name"));
                item.setGenericName(rs.getString("generic_name"));
                item.setBatchNo(rs.getString("batch_no"));
                item.setHsnCode(rs.getString("hsn_code"));
                item.setExpiryDate(rs.getDate("expiry_date") != null ? rs.getDate("expiry_date").toLocalDate() : null);
                item.setQuantity(rs.getInt("quantity"));

                // Rate column maps to selling price
                BigDecimal rate = rs.getBigDecimal("rate");
                item.setItemPrice(rate);

                item.setMrp(rs.getBigDecimal("mrp"));
                item.setDiscountPercent(rs.getBigDecimal("discount_percent"));
                item.setDiscountAmount(rs.getBigDecimal("discount_amount"));
                item.setTaxableValue(rs.getBigDecimal("taxable_value"));
                item.setTaxPercent(rs.getBigDecimal("tax_percent"));
                item.setCgstAmount(rs.getBigDecimal("cgst_amount"));
                item.setSgstAmount(rs.getBigDecimal("sgst_amount"));
                item.setTaxAmount(rs.getBigDecimal("tax_amount"));
                item.setNetAmount(rs.getBigDecimal("net_amount"));
                item.setPurchaseRate(rs.getBigDecimal("purchase_rate"));
                items.add(item);
            }
        }
        return items;
    }

    private SaleInvoice mapResultSetToSaleInvoice(ResultSet rs) throws SQLException {
        SaleInvoice invoice = new SaleInvoice();
        invoice.setId(rs.getInt("id"));
        invoice.setInvoiceNo(rs.getString("invoice_no"));
        invoice.setCustomerId(rs.getInt("customer_id"));
        invoice.setCustomerName(rs.getString("customer_name"));
        invoice.setCustomerPhone(rs.getString("customer_phone"));
        invoice.setDoctorName(rs.getString("doctor_name"));
        invoice.setInvoiceDate(rs.getTimestamp("invoice_date").toLocalDateTime());
        invoice.setTotalAmount(rs.getBigDecimal("total_amount"));
        invoice.setDiscountAmount(rs.getBigDecimal("discount_amount"));
        invoice.setTaxableAmount(rs.getBigDecimal("taxable_amount"));
        invoice.setCgstAmount(rs.getBigDecimal("cgst_amount"));
        invoice.setSgstAmount(rs.getBigDecimal("sgst_amount"));
        invoice.setTaxAmount(rs.getBigDecimal("tax_amount"));
        invoice.setNetAmount(rs.getBigDecimal("net_amount"));
        invoice.setPaymentMode(rs.getString("payment_mode"));
        invoice.setPaymentStatus(rs.getString("payment_status"));
        invoice.setStatus(rs.getString("status"));
        invoice.setNotes(rs.getString("notes"));
        invoice.setCreatedBy(rs.getInt("created_by"));
        invoice.setCreatedAt(rs.getString("created_at"));
        return invoice;
    }

    public boolean cancelInvoice(int invoiceId) {
        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            SaleInvoice invoice = getInvoiceById(invoiceId);
            if (invoice == null || "Cancelled".equals(invoice.getStatus()))
                return false;

            String sqlStatus = "UPDATE sales_invoice SET status = 'Cancelled' WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sqlStatus)) {
                ps.setInt(1, invoiceId);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                ps.executeUpdate();
            }

            for (SaleItem item : invoice.getItems()) {
                String sqlBatch = "UPDATE item_batch SET quantity = quantity + ? WHERE item_id = ? AND batch_no = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlBatch)) {
                    ps.setInt(1, item.getQuantity());
                    ps.setInt(2, item.getItemId());
                    ps.setString(3, item.getBatchNo());
                    ps.executeUpdate();
                }

                String sqlItem = "UPDATE item SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ?";
                try (PreparedStatement ps = conn.prepareStatement(sqlItem)) {
                    ps.setInt(1, item.getQuantity());
                    ps.setInt(2, item.getItemId());
                    ps.setInt(3, TenantContext.getCurrentTenantId());
                    ps.executeUpdate();
                }
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                    logger.warn("Transaction rolled back for Invoice Cancellation: {}", invoiceId);
                } catch (SQLException ex) {
                    logger.error("Error during transaction rollback in cancelInvoice", ex);
                }
            }
            logger.error("Database error cancelling invoice: {}", invoiceId, e);
            return false;
        } finally {
            try {
                if (conn != null)
                    conn.close();
            } catch (SQLException ex) {
                logger.error("Error closing connection in cancelInvoice", ex);
            }
        }
    }

    public List<SaleInvoice> getInvoicesByDateRange(LocalDateTime start, LocalDateTime end) {
        List<SaleInvoice> invoices = new ArrayList<>();
        String sql = "SELECT s.*, c.name as customer_name, c.phone as customer_phone FROM sales_invoice s " +
                "LEFT JOIN customer c ON s.customer_id = c.id " +
                "WHERE (s.invoice_date BETWEEN ? AND ?) AND s.tenant_id = ? " +
                "ORDER BY s.invoice_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start));
            ps.setTimestamp(2, Timestamp.valueOf(end));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                SaleInvoice invoice = mapResultSetToSaleInvoice(rs);
                invoice.setItems(getItemsForInvoice(conn, invoice.getId()));
                invoices.add(invoice);
            }
        } catch (SQLException e) {
            logger.error("Error retrieving invoices by date range: {} to {}", start, end, e);
        }
        return invoices;
    }

    public boolean saveReturn(SaleReturn sr, boolean isPartial) {
        Connection conn = null;
        PreparedStatement psReturn = null;
        PreparedStatement psItem = null;
        PreparedStatement psBatch = null;
        PreparedStatement psItemStock = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            String sqlReturn = "INSERT INTO sales_return (return_no, sales_id, return_date, total_amount, tax_amount, " +
                    "cgst_amount, sgst_amount, net_amount, redeemable_amount, credit_status, reason, created_by, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            // Generate professional sequential return number if it's the default format
            String returnNo = sr.getReturnNo();
            if (returnNo == null || returnNo.trim().isEmpty() || returnNo.startsWith("RTN-1")) { // Handle placeholder timestamp
                returnNo = generateSequentialInvoiceNo("SALE_RETURN", "S-RET-");
            }
            sr.setReturnNo(returnNo);

            psReturn = conn.prepareStatement(sqlReturn, Statement.RETURN_GENERATED_KEYS);
            psReturn.setString(1, returnNo);
            psReturn.setInt(2, sr.getSalesId());
            psReturn.setTimestamp(3, Timestamp.valueOf(sr.getReturnDate() != null ? sr.getReturnDate() : LocalDateTime.now()));
            psReturn.setBigDecimal(4, sr.getTotalAmount());
            psReturn.setBigDecimal(5, sr.getTaxAmount());
            psReturn.setBigDecimal(6, sr.getCgstAmount());
            psReturn.setBigDecimal(7, sr.getSgstAmount());
            psReturn.setBigDecimal(8, sr.getNetAmount());
            psReturn.setBigDecimal(9, sr.getNetAmount());
            psReturn.setString(10, "Available");
            psReturn.setString(11, sr.getReason());
            psReturn.setInt(12, SessionManager.getCurrentUser().getId());
            psReturn.setInt(13, TenantContext.getCurrentTenantId());
            psReturn.executeUpdate();

            ResultSet rs = psReturn.getGeneratedKeys();
            int returnId = 0;
            if (rs.next())
                returnId = rs.getInt(1);

            String sqlItem = "INSERT INTO sales_return_item (return_id, sales_item_id, item_id, batch_no, quantity, rate, tax_percent, tax_amount, cgst_amount, sgst_amount, net_amount) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
            psItem = conn.prepareStatement(sqlItem);

            String sqlBatch = "UPDATE item_batch SET quantity = quantity + ? WHERE item_id = ? AND batch_no = ?";
            psBatch = conn.prepareStatement(sqlBatch);

            String sqlItemStock = "UPDATE item SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ?";
            psItemStock = conn.prepareStatement(sqlItemStock);

            for (SaleReturnItem item : sr.getItems()) {
                psItem.setInt(1, returnId);
                psItem.setInt(2, item.getSalesItemId());
                psItem.setInt(3, item.getItemId());
                psItem.setString(4, item.getBatchNo());
                psItem.setInt(5, item.getQuantity());
                psItem.setBigDecimal(6, item.getMrp());
                psItem.setBigDecimal(7, item.getTaxPercent());
                psItem.setBigDecimal(8, item.getTaxAmount());
                psItem.setBigDecimal(9, item.getCgstAmount());
                psItem.setBigDecimal(10, item.getSgstAmount());
                psItem.setBigDecimal(11, item.getNetAmount());
                psItem.addBatch();

                psBatch.setInt(1, item.getQuantity());
                psBatch.setInt(2, item.getItemId());
                psBatch.setString(3, item.getBatchNo());
                psBatch.addBatch();

                psItemStock.setInt(1, item.getQuantity());
                psItemStock.setInt(2, item.getItemId());
                psItemStock.setInt(3, TenantContext.getCurrentTenantId());
                psItemStock.addBatch();
            }
            psItem.executeBatch();
            psBatch.executeBatch();
            psItemStock.executeBatch();

            // Financial Integrity: Decrement customer debt if original sale was "Credit"
            String sqlCheckCredit = "SELECT customer_id, payment_mode FROM sales_invoice WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement psCheck = conn.prepareStatement(sqlCheckCredit)) {
                psCheck.setInt(1, sr.getSalesId());
                psCheck.setInt(2, TenantContext.getCurrentTenantId());
                ResultSet rsCredit = psCheck.executeQuery();
                if (rsCredit.next()) {
                    int customerId = rsCredit.getInt("customer_id");
                    String pMode = rsCredit.getString("payment_mode");
                    if ("Credit".equalsIgnoreCase(pMode) && customerId > 0) {
                        String sqlUpdateCust = "UPDATE customer SET credit_balance = credit_balance - ? WHERE id = ? AND tenant_id = ?";
                        try (PreparedStatement psCust = conn.prepareStatement(sqlUpdateCust)) {
                            psCust.setBigDecimal(1, sr.getNetAmount());
                            psCust.setInt(2, customerId);
                            psCust.setInt(3, TenantContext.getCurrentTenantId());
                            psCust.executeUpdate();
                        }
                    }
                }
            }

            String sqlUpdateInvoice = "UPDATE sales_invoice SET status = ? WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sqlUpdateInvoice)) {
                ps.setString(1, isPartial ? "Partial Return" : "Returned");
                ps.setInt(2, sr.getSalesId());
                ps.setInt(3, TenantContext.getCurrentTenantId());
                ps.executeUpdate();
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                    logger.warn("Transaction rolled back for Sale Return: {}", sr.getReturnNo());
                } catch (SQLException ex) {
                    logger.error("Error during rollback in saveReturn", ex);
                }
            }
            logger.error("Database error saving sale return: {}", sr.getReturnNo(), e);
            return false;
        } finally {
            try {
                if (psReturn != null) psReturn.close();
                if (psItem != null) psItem.close();
                if (psBatch != null) psBatch.close();
                if (psItemStock != null) psItemStock.close();
                if (conn != null) conn.close();
            } catch (SQLException ex) {
                logger.error("Error closing connection in saveReturn", ex);
            }
        }
    }

    public List<SaleReturnItem> getReturnItems(int returnId) {
        List<SaleReturnItem> items = new ArrayList<>();
        String sql = "SELECT sri.*, i.name as item_name FROM sales_return_item sri JOIN item i ON sri.item_id = i.id WHERE sri.return_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, returnId);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                SaleReturnItem item = new SaleReturnItem();
                item.setId(rs.getInt("id"));
                item.setReturnId(rs.getInt("return_id"));
                item.setSalesItemId(rs.getInt("sales_item_id"));
                item.setItemId(rs.getInt("item_id"));
                item.setItemName(rs.getString("item_name"));
                item.setBatchNo(rs.getString("batch_no"));
                item.setQuantity(rs.getInt("quantity"));
                item.setMrp(rs.getBigDecimal("rate"));
                item.setTaxPercent(rs.getBigDecimal("tax_percent"));
                item.setTaxAmount(rs.getBigDecimal("tax_amount"));
                item.setCgstAmount(rs.getBigDecimal("cgst_amount"));
                item.setSgstAmount(rs.getBigDecimal("sgst_amount"));
                item.setNetAmount(rs.getBigDecimal("net_amount"));
                items.add(item);
            }
        } catch (SQLException e) {
            logger.error("Error retrieving return items for returnId {}", returnId, e);
        }
        return items;
    }

    public List<SaleReturn> getAllReturns() {
        List<SaleReturn> returns = new ArrayList<>();
        String sql = "SELECT sr.*, si.invoice_no as sales_invoice_no FROM sales_return sr " +
                "JOIN sales_invoice si ON sr.sales_id = si.id " +
                "WHERE sr.tenant_id = ? " +
                "ORDER BY sr.return_date DESC";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                SaleReturn r = new SaleReturn();
                r.setId(rs.getInt("id"));
                r.setReturnNo(rs.getString("return_no"));
                r.setSalesId(rs.getInt("sales_id"));
                r.setSalesInvoiceNo(rs.getString("sales_invoice_no"));
                r.setReturnDate(rs.getTimestamp("return_date").toLocalDateTime());
                r.setTotalAmount(rs.getBigDecimal("total_amount"));
                r.setTaxAmount(rs.getBigDecimal("tax_amount"));
                r.setCgstAmount(rs.getBigDecimal("cgst_amount"));
                r.setSgstAmount(rs.getBigDecimal("sgst_amount"));
                r.setNetAmount(rs.getBigDecimal("net_amount"));
                r.setReason(rs.getString("reason"));
                r.setCreatedBy(rs.getInt("created_by"));
                returns.add(r);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving all sale returns", e);
        }
        return returns;
    }

    public SaleReturn getCreditNoteByNo(String returnNo) {
        String sql = "SELECT * FROM sales_return WHERE return_no = ? AND credit_status = 'Available' AND redeemable_amount > 0 AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, returnNo);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    SaleReturn r = new SaleReturn();
                    r.setId(rs.getInt("id"));
                    r.setReturnNo(rs.getString("return_no"));
                    r.setSalesId(rs.getInt("sales_id"));
                    r.setReturnDate(rs.getTimestamp("return_date").toLocalDateTime());
                    r.setTotalAmount(rs.getBigDecimal("total_amount"));
                    r.setTaxAmount(rs.getBigDecimal("tax_amount"));
                    r.setNetAmount(rs.getBigDecimal("net_amount"));
                    r.setRedeemableAmount(rs.getBigDecimal("redeemable_amount"));
                    r.setCreditStatus(rs.getString("credit_status"));
                    return r;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving credit note by number: {}", returnNo, e);
        }
        return null;
    }
    public int getAlreadyReturnedQuantity(int salesItemId) {
        String sql = "SELECT SUM(quantity) FROM sales_return_item WHERE sales_item_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, salesItemId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error checking returned quantity for sales item: {}", salesItemId, e);
        }
        return 0;
    }
}