package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.PurchaseReturnItem;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class PurchaseReturnDAO {
    private static final Logger logger = LoggerFactory.getLogger(PurchaseReturnDAO.class);

    public int saveReturn(PurchaseReturn pReturn) {
        if (pReturn == null || pReturn.getItems() == null || pReturn.getItems().isEmpty()) {
            logger.warn("Validation failed: Purchase return must contain at least one item.");
            return 0;
        }

        Connection conn = null;
        PreparedStatement psReturn = null;
        PreparedStatement psItem = null;
        PreparedStatement psBatch = null;
        PreparedStatement psUpdateMaster = null;
        ResultSet generatedKeys = null;
        int returnId = 0;

        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);
            String documentType = resolveDocumentType(pReturn);
            String issueType = resolveIssueType(pReturn);
            String claimStatus = resolveClaimStatus(pReturn);
            boolean financialImpactApplied = shouldApplyFinancialImpact(documentType, claimStatus, pReturn.isUpdateInventory());
            pReturn.setDocumentType(documentType);
            pReturn.setIssueType(issueType);
            pReturn.setClaimStatus(claimStatus);
            validateAdjustableQuantities(conn, pReturn);

            // 1. Insert Purchase Return
            String sqlReturn = "INSERT INTO purchase_return (return_no, purchase_id, vendor_id, return_date, " +
                    "total_amount, tax_amount, net_amount, document_type, issue_type, claim_status, reason, inventory_updated, financial_impact_applied, created_by, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            // Generate sequential document number if not provided.
            String rtnNo = pReturn.getReturnNo();
            if (rtnNo == null || rtnNo.trim().isEmpty() || rtnNo.startsWith("RTN-1")
                    || "Auto-generated on save".equalsIgnoreCase(rtnNo)) {
                String counterType = "Purchase Return".equalsIgnoreCase(documentType) ? "PURCHASE_RETURN" : "DEBIT_NOTE";
                String prefix = "Purchase Return".equalsIgnoreCase(documentType) ? "RET-" : "DN-";
                prefix = withTrainingPrefix(prefix);
                rtnNo = generateSequentialInvoiceNo(counterType, prefix);
            }
            pReturn.setReturnNo(rtnNo);

            psReturn = conn.prepareStatement(sqlReturn, Statement.RETURN_GENERATED_KEYS);
            psReturn.setString(1, rtnNo);
            psReturn.setObject(2, pReturn.getPurchaseId() > 0 ? pReturn.getPurchaseId() : null);
            psReturn.setInt(3, pReturn.getVendorId());
            psReturn.setTimestamp(4, Timestamp.valueOf(pReturn.getReturnDate() != null ? pReturn.getReturnDate() : LocalDateTime.now()));
            psReturn.setBigDecimal(5, pReturn.getTotalAmount());
            psReturn.setBigDecimal(6, pReturn.getTaxAmount());
            psReturn.setBigDecimal(7, pReturn.getNetAmount());
            psReturn.setString(8, documentType);
            psReturn.setString(9, issueType);
            psReturn.setString(10, claimStatus);
            psReturn.setString(11, pReturn.getReason());
            psReturn.setBoolean(12, pReturn.isUpdateInventory());
            psReturn.setBoolean(13, financialImpactApplied);
            psReturn.setInt(14, pReturn.getCreatedBy());
            psReturn.setInt(15, TenantContext.getCurrentTenantId());
            psReturn.executeUpdate();

            generatedKeys = psReturn.getGeneratedKeys();
            if (generatedKeys.next()) {
                returnId = generatedKeys.getInt(1);
            }

            // 2. Prepare statements for items and stock update
            String sqlItem = "INSERT INTO purchase_return_item (return_id, purchase_item_id, item_id, batch_no, " +
                    "quantity, rate, tax_amount, net_amount, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
            psItem = conn.prepareStatement(sqlItem);

            String sqlUpdateBatch = "UPDATE item_batch SET quantity = quantity - ? WHERE item_id = ? AND batch_no = ? AND tenant_id = ? AND quantity >= ?";
            psBatch = conn.prepareStatement(sqlUpdateBatch);

            String sqlUpdateMaster = "UPDATE item SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ? AND current_stock >= ?";
            psUpdateMaster = conn.prepareStatement(sqlUpdateMaster);

            for (PurchaseReturnItem item : pReturn.getItems()) {
                // Item mapping
                psItem.setInt(1, returnId);
                psItem.setObject(2, item.getPurchaseItemId() > 0 ? item.getPurchaseItemId() : null);
                psItem.setInt(3, item.getItemId());
                psItem.setString(4, item.getBatchNo());
                psItem.setInt(5, item.getQuantity());
                psItem.setBigDecimal(6, item.getRate());
                psItem.setBigDecimal(7, item.getTaxAmount());
                psItem.setBigDecimal(8, item.getNetAmount());
                psItem.setInt(9, TenantContext.getCurrentTenantId());
                psItem.addBatch();

                // Deduct stock from batch
                psBatch.setInt(1, item.getQuantity());
                psBatch.setInt(2, item.getItemId());
                psBatch.setString(3, item.getBatchNo());
                psBatch.setInt(4, TenantContext.getCurrentTenantId());
                psBatch.setInt(5, item.getQuantity());
                psBatch.addBatch();

                // Deduct stock from master
                psUpdateMaster.setInt(1, item.getQuantity());
                psUpdateMaster.setInt(2, item.getItemId());
                psUpdateMaster.setInt(3, TenantContext.getCurrentTenantId());
                psUpdateMaster.setInt(4, item.getQuantity());
                psUpdateMaster.addBatch();
            }

            psItem.executeBatch();
            if (pReturn.isUpdateInventory()) {
                ensureBatchAdjustmentSucceeded(psBatch.executeBatch(), "purchase return batch stock deduction");
                ensureBatchAdjustmentSucceeded(psUpdateMaster.executeBatch(), "purchase return item stock deduction");
            }

            if (financialImpactApplied) {
                applyPurchaseAdjustmentToInvoice(conn, pReturn.getPurchaseId(), pReturn.getNetAmount());
                syncVendorOutstandingBalance(conn, pReturn.getVendorId());
            }

            conn.commit();
            return returnId;
        } catch (SQLException e) {
            if (conn != null) {
                try { 
                    conn.rollback(); 
                    logger.warn("Transaction rolled back for Purchase Return: {}", pReturn.getReturnNo());
                } catch (SQLException ex) {
                    logger.error("Error during transaction rollback", ex);
                }
            }
            logger.error("Database error saving purchase return: {}", pReturn.getReturnNo(), e);
            return 0;
        } finally {
            try { if (generatedKeys != null) generatedKeys.close(); } catch (SQLException e) {}
            try { if (psReturn != null) psReturn.close(); } catch (SQLException e) {}
            try { if (psItem != null) psItem.close(); } catch (SQLException e) {}
            try { if (psBatch != null) psBatch.close(); } catch (SQLException e) {}
            try { if (psUpdateMaster != null) psUpdateMaster.close(); } catch (SQLException e) {}
            try { if (conn != null) conn.close(); } catch (SQLException e) {}
        }
    }
    public java.util.List<PurchaseReturn> getReturnsByCriteria(String query, java.time.LocalDate start, java.time.LocalDate end) {
        java.util.List<PurchaseReturn> returns = new java.util.ArrayList<>();
        StringBuilder sql = new StringBuilder("SELECT r.*, v.name as vendor_name, p.invoice_no as purchase_invoice_no FROM purchase_return r " +
                "LEFT JOIN vendor v ON r.vendor_id = v.id AND v.tenant_id = r.tenant_id " +
                "LEFT JOIN purchase_invoice p ON r.purchase_id = p.id AND p.tenant_id = r.tenant_id " +
                "WHERE r.tenant_id = ? ");

        if (start != null) sql.append(" AND CAST(r.return_date AS DATE) >= ? ");
        if (end != null) sql.append(" AND CAST(r.return_date AS DATE) <= ? ");
        if (query != null && !query.isEmpty()) {
            sql.append(" AND (r.return_no ILIKE ? OR v.name ILIKE ? OR COALESCE(p.invoice_no, '') ILIKE ? " +
                    "OR COALESCE(r.document_type, '') ILIKE ? OR COALESCE(r.claim_status, '') ILIKE ? OR COALESCE(r.issue_type, '') ILIKE ?) ");
        }
        sql.append(" ORDER BY r.return_date DESC, r.id DESC");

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
                ps.setString(paramIdx++, q);
                ps.setString(paramIdx++, q);
                ps.setString(paramIdx++, q);
                ps.setString(paramIdx++, q);
            }

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                PurchaseReturn pReturn = new PurchaseReturn();
                pReturn.setId(rs.getInt("id"));
                pReturn.setReturnNo(rs.getString("return_no"));
                pReturn.setPurchaseId(rs.getInt("purchase_id"));
                pReturn.setPurchaseInvoiceNo(rs.getString("purchase_invoice_no"));
                pReturn.setVendorId(rs.getInt("vendor_id"));
                pReturn.setVendorName(rs.getString("vendor_name"));
                pReturn.setReturnDate(rs.getTimestamp("return_date").toLocalDateTime());
                pReturn.setTotalAmount(rs.getBigDecimal("total_amount"));
                pReturn.setTaxAmount(rs.getBigDecimal("tax_amount"));
                pReturn.setNetAmount(rs.getBigDecimal("net_amount"));
                pReturn.setDocumentType(rs.getString("document_type"));
                pReturn.setIssueType(rs.getString("issue_type"));
                pReturn.setClaimStatus(rs.getString("claim_status"));
                pReturn.setReason(rs.getString("reason"));
                pReturn.setCreatedBy(rs.getInt("created_by"));
                pReturn.setUpdateInventory(rs.getBoolean("inventory_updated"));
                pReturn.setFinancialImpactApplied(rs.getBoolean("financial_impact_applied"));
                returns.add(pReturn);
            }
        } catch (SQLException e) {
            logger.error("Error retrieving purchase returns by criteria", e);
        }
        return returns;
    }

    public boolean updateClaimStatus(int returnId, String claimStatus) {
        if (claimStatus == null || claimStatus.isBlank()) {
            return false;
        }

        String selectSql = "SELECT purchase_id, vendor_id, net_amount, financial_impact_applied " +
                "FROM purchase_return WHERE id = ? AND tenant_id = ? AND document_type = 'Debit Note'";
        String updateSql = "UPDATE purchase_return SET claim_status = ?, financial_impact_applied = ? " +
                "WHERE id = ? AND tenant_id = ? AND document_type = 'Debit Note'";

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);

            int purchaseId;
            int vendorId;
            BigDecimal netAmount;
            boolean alreadyApplied;
            try (PreparedStatement selectPs = conn.prepareStatement(selectSql)) {
                selectPs.setInt(1, returnId);
                selectPs.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = selectPs.executeQuery()) {
                    if (!rs.next()) {
                        conn.rollback();
                        return false;
                    }
                    purchaseId = rs.getInt("purchase_id");
                    vendorId = rs.getInt("vendor_id");
                    netAmount = rs.getBigDecimal("net_amount");
                    alreadyApplied = rs.getBoolean("financial_impact_applied");
                }
            }

            boolean applyFinancialImpactNow = !alreadyApplied && isClaimFinanciallySettled(claimStatus);
            if (applyFinancialImpactNow) {
                applyPurchaseAdjustmentToInvoice(conn, purchaseId, netAmount);
                syncVendorOutstandingBalance(conn, vendorId);
            }

            try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
                updatePs.setString(1, claimStatus);
                updatePs.setBoolean(2, alreadyApplied || applyFinancialImpactNow);
                updatePs.setInt(3, returnId);
                updatePs.setInt(4, TenantContext.getCurrentTenantId());
                boolean updated = updatePs.executeUpdate() > 0;
                if (!updated) {
                    conn.rollback();
                    return false;
                }
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            logger.error("Error updating debit note claim status for return {}", returnId, e);
            return false;
        }
    }

    public java.util.List<PurchaseReturnItem> getReturnItems(int returnId) {
        java.util.List<PurchaseReturnItem> items = new java.util.ArrayList<>();
        String sql = "SELECT ri.*, i.name as item_name FROM purchase_return_item ri " +
                "JOIN item i ON ri.item_id = i.id " +
                "WHERE ri.return_id = ? AND ri.tenant_id = ? AND i.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, returnId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                PurchaseReturnItem item = new PurchaseReturnItem();
                item.setId(rs.getInt("id"));
                item.setReturnId(rs.getInt("return_id"));
                item.setPurchaseItemId(rs.getInt("purchase_item_id"));
                item.setItemId(rs.getInt("item_id"));
                item.setItemName(rs.getString("item_name"));
                item.setBatchNo(rs.getString("batch_no"));
                item.setQuantity(rs.getInt("quantity"));
                item.setRate(rs.getBigDecimal("rate"));
                item.setTaxAmount(rs.getBigDecimal("tax_amount"));
                item.setNetAmount(rs.getBigDecimal("net_amount"));
                items.add(item);
            }
        } catch (SQLException e) {
            logger.error("Error retrieving items for purchase return ID: {}", returnId, e);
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
            logger.error("Error generating sequential return number", e);
            return prefix + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"));
        }
    }

    private String getCurrentFinancialYear() {
        LocalDateTime now = LocalDateTime.now();
        int year = now.getYear();
        int month = now.getMonthValue();
        if (month < 4) return String.format("%02d%02d", (year - 1) % 100, year % 100);
        else return String.format("%02d%02d", year % 100, (year + 1) % 100);
    }

    private String withTrainingPrefix(String prefix) {
        if (!SessionManager.isTrainingMode() || prefix == null || prefix.isBlank() || prefix.startsWith("TRN-")) {
            return prefix;
        }
        return "TRN-" + prefix;
    }

    private void ensureBatchAdjustmentSucceeded(int[] results, String operation) throws SQLException {
        for (int result : results) {
            if (result == 0) {
                throw new SQLException("Unable to complete " + operation + " due to insufficient or missing stock records.");
            }
        }
    }

    private void validateAdjustableQuantities(Connection conn, PurchaseReturn pReturn) throws SQLException {
        if (pReturn.getPurchaseId() <= 0) {
            throw new SQLException("Purchase return or debit note must reference a purchase invoice.");
        }
        String sql = "SELECT pi.quantity AS invoiced_qty, " +
                "COALESCE((SELECT SUM(pri.quantity) " +
                "    FROM purchase_return_item pri " +
                "    JOIN purchase_return pr ON pr.id = pri.return_id AND pr.tenant_id = pri.tenant_id " +
                "    WHERE pri.purchase_item_id = pi.id AND pri.tenant_id = ?), 0) AS adjusted_qty " +
                "FROM purchase_item pi " +
                "WHERE pi.id = ? AND pi.purchase_id = ? AND pi.tenant_id = ? FOR UPDATE";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            for (PurchaseReturnItem item : pReturn.getItems()) {
                if (item.getPurchaseItemId() <= 0 || item.getQuantity() <= 0) {
                    throw new SQLException("Each purchase adjustment item must contain a valid purchase line and quantity.");
                }
                ps.setInt(1, tenantId);
                ps.setInt(2, item.getPurchaseItemId());
                ps.setInt(3, pReturn.getPurchaseId());
                ps.setInt(4, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new SQLException("Purchase line " + item.getPurchaseItemId() + " was not found for the selected invoice.");
                    }
                    int invoicedQty = rs.getInt("invoiced_qty");
                    int adjustedQty = rs.getInt("adjusted_qty");
                    int availableQty = Math.max(invoicedQty - adjustedQty, 0);
                    if (item.getQuantity() > availableQty) {
                        throw new SQLException("Requested quantity for item " + item.getItemId()
                                + " exceeds remaining eligible quantity (" + availableQty + ").");
                    }
                }
            }
        }
    }

    private void applyPurchaseAdjustmentToInvoice(Connection conn, int purchaseId, BigDecimal adjustmentAmount) throws SQLException {
        if (purchaseId <= 0 || adjustmentAmount == null || adjustmentAmount.compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        String sql = "UPDATE purchase_invoice SET " +
                "balance_amount = GREATEST(COALESCE(balance_amount, 0) - ?, 0), " +
                "payment_status = CASE " +
                "    WHEN GREATEST(COALESCE(balance_amount, 0) - ?, 0) <= 0 THEN 'Paid' " +
                "    WHEN COALESCE(paid_amount, 0) > 0 THEN 'Partial' " +
                "    ELSE 'Pending' END " +
                "WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, adjustmentAmount);
            ps.setBigDecimal(2, adjustmentAmount);
            ps.setInt(3, purchaseId);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            if (ps.executeUpdate() == 0) {
                throw new SQLException("Unable to apply purchase adjustment to invoice " + purchaseId);
            }
        }
    }

    private void syncVendorOutstandingBalance(Connection conn, int vendorId) throws SQLException {
        if (vendorId <= 0) {
            return;
        }
        BigDecimal outstanding = BigDecimal.ZERO;
        String balanceSql = "SELECT COALESCE(SUM(balance_amount), 0) FROM purchase_invoice " +
                "WHERE vendor_id = ? AND balance_amount > 0 AND tenant_id = ?";
        try (PreparedStatement balancePs = conn.prepareStatement(balanceSql)) {
            balancePs.setInt(1, vendorId);
            balancePs.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = balancePs.executeQuery()) {
                if (rs.next() && rs.getBigDecimal(1) != null) {
                    outstanding = rs.getBigDecimal(1);
                }
            }
        }

        String updateSql = "UPDATE vendor SET outstanding_balance = ? WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement updatePs = conn.prepareStatement(updateSql)) {
            updatePs.setBigDecimal(1, outstanding);
            updatePs.setInt(2, vendorId);
            updatePs.setInt(3, TenantContext.getCurrentTenantId());
            if (updatePs.executeUpdate() == 0) {
                throw new SQLException("Unable to sync vendor outstanding balance for vendor " + vendorId);
            }
        }
    }

    static String resolveDocumentType(PurchaseReturn pReturn) {
        if (pReturn != null && pReturn.getDocumentType() != null && !pReturn.getDocumentType().isBlank()) {
            return pReturn.getDocumentType().trim();
        }
        return pReturn != null && pReturn.isUpdateInventory() ? "Purchase Return" : "Debit Note";
    }

    static String resolveIssueType(PurchaseReturn pReturn) {
        if (pReturn != null && pReturn.getIssueType() != null && !pReturn.getIssueType().isBlank()) {
            return pReturn.getIssueType().trim();
        }
        return pReturn != null && pReturn.isUpdateInventory() ? "Physical Return" : "Supplier Claim";
    }

    static String resolveClaimStatus(PurchaseReturn pReturn) {
        if (pReturn != null && pReturn.getClaimStatus() != null && !pReturn.getClaimStatus().isBlank()) {
            return pReturn.getClaimStatus().trim();
        }
        return pReturn != null && pReturn.isUpdateInventory() ? "Processed" : "Open";
    }

    static boolean shouldApplyFinancialImpact(String documentType, String claimStatus, boolean updateInventory) {
        if (updateInventory || "Purchase Return".equalsIgnoreCase(documentType)) {
            return true;
        }
        return isClaimFinanciallySettled(claimStatus);
    }

    public static boolean isClaimFinanciallySettled(String claimStatus) {
        if (claimStatus == null || claimStatus.isBlank()) {
            return false;
        }
        String normalized = claimStatus.trim().toLowerCase();
        return "settled".equals(normalized) || "closed".equals(normalized) || "processed".equals(normalized);
    }

    public static String nextClaimStatus(String currentStatus) {
        if (currentStatus == null || currentStatus.isBlank()) {
            return "Open";
        }
        return switch (currentStatus.trim().toLowerCase()) {
            case "open" -> "Settled";
            case "settled" -> "Closed";
            default -> currentStatus;
        };
    }
}
