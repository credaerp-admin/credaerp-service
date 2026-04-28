package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstReconciliationDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstReconciliationDAO.class);

    public enum ReconType {
        PURCHASE_2B,
        PURCHASE_IMS
    }

    public enum OverrideAction {
        MARK_MATCHED,
        IGNORE,
        SUPPLIER_FOLLOWUP,
        BOOKS_FIX_REQUIRED,
        SET_IMS_ACTION
    }

    public int saveOverride(String taxPeriod,
                            ReconType reconType,
                            Integer purchaseInvoiceId,
                            Long portalPurchaseDocId,
                            String matchKey,
                            String status,
                            String bucketLabel,
                            OverrideAction action,
                            String actionNote) throws SQLException {
        Connection conn = null;
        boolean originalAutoCommit = true;
        try {
            conn = DatabaseUtil.getConnection();
            originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            int tenantId = TenantContext.getCurrentTenantId();
            Integer userId = SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : null;
            LocalDateTime now = LocalDateTime.now();

            long resultId = insertResult(conn, tenantId, taxPeriod, reconType, purchaseInvoiceId, portalPurchaseDocId, matchKey,
                    status, bucketLabel, action != null ? action.name() : null, userId, now);

            if (action != null) {
                insertAction(conn, tenantId, resultId, action, actionNote, userId);
            }

            conn.commit();
            return (int) resultId;
        } catch (SQLException e) {
            if (conn != null) {
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    logger.error("Failed to rollback GST reconciliation override", rollbackEx);
                }
            }
            throw e;
        } finally {
            if (conn != null) {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                    conn.close();
                } catch (SQLException closeEx) {
                    logger.error("Failed to close connection after GST override save", closeEx);
                }
            }
        }
    }

    public int clearOverride(String taxPeriod, ReconType reconType, Integer purchaseInvoiceId, Long portalPurchaseDocId, String matchKey) throws SQLException {
        String sql = "DELETE FROM gst_reconciliation_result " +
                "WHERE tenant_id = ? AND tax_period = ? AND recon_type = ? " +
                "  AND ( (? IS NOT NULL AND purchase_invoice_id = ?) " +
                "     OR (? IS NOT NULL AND portal_purchase_doc_id = ?) " +
                "     OR (? IS NOT NULL AND match_key = ?) )";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setInt(idx++, tenantId);
            ps.setString(idx++, taxPeriod);
            ps.setString(idx++, reconType.name());
            ps.setObject(idx++, purchaseInvoiceId);
            ps.setObject(idx++, purchaseInvoiceId);
            ps.setObject(idx++, portalPurchaseDocId);
            ps.setObject(idx++, portalPurchaseDocId);
            ps.setString(idx++, matchKey);
            ps.setString(idx, matchKey);
            return ps.executeUpdate();
        }
    }

    private long insertResult(Connection conn,
                              int tenantId,
                              String taxPeriod,
                              ReconType reconType,
                              Integer purchaseInvoiceId,
                              Long portalPurchaseDocId,
                              String matchKey,
                              String status,
                              String reasonCode,
                              String actionRequired,
                              Integer reviewedBy,
                              LocalDateTime reviewedAt) throws SQLException {
        String sql = "INSERT INTO gst_reconciliation_result (tenant_id, tax_period, recon_type, purchase_invoice_id, portal_purchase_doc_id, match_key, status, reason_code, action_required, reviewed_by, reviewed_at) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            int idx = 1;
            ps.setInt(idx++, tenantId);
            ps.setString(idx++, taxPeriod);
            ps.setString(idx++, reconType.name());
            ps.setObject(idx++, purchaseInvoiceId);
            ps.setObject(idx++, portalPurchaseDocId);
            ps.setString(idx++, matchKey);
            ps.setString(idx++, status);
            ps.setString(idx++, reasonCode);
            ps.setString(idx++, actionRequired);
            ps.setObject(idx++, reviewedBy);
            ps.setTimestamp(idx, reviewedAt != null ? Timestamp.valueOf(reviewedAt) : null);
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getLong(1);
                }
            }
        }
        throw new SQLException("Unable to insert reconciliation result override.");
    }

    private void insertAction(Connection conn, int tenant_id, long resultId, OverrideAction action, String note, Integer userId) throws SQLException {
        String sql = "INSERT INTO gst_reconciliation_action (tenant_id, reconciliation_result_id, action_type, action_note, action_by) " +
                "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenant_id);
            ps.setLong(2, resultId);
            ps.setString(3, action.name());
            ps.setString(4, note);
            ps.setObject(5, userId);
            ps.executeUpdate();
        }
    }

    public List<Map<String, Object>> getGstr2bReconciliation(String taxPeriod) throws SQLException {
        String sql = "WITH books AS (" +
                "  SELECT pi.id as book_id, pi.supplier_gstin, pi.invoice_no, pi.invoice_date, " +
                "         pi.taxable_value, pi.cgst, pi.sgst, pi.igst " +
                "  FROM purchase_invoice pi " +
                "  WHERE pi.tenant_id = ? AND TO_CHAR(pi.invoice_date, 'YYYY-MM') = ?" +
                "), portal AS (" +
                "  SELECT g2b.id as portal_id, g2b.supplier_gstin, g2b.invoice_no, g2b.invoice_date, " +
                "         g2b.taxable_value, g2b.cgst, g2b.sgst, g2b.igst " +
                "  FROM gst_2b_import g2b " +
                "  WHERE g2b.tenant_id = ? AND TO_CHAR(g2b.invoice_date, 'YYYY-MM') = ?" +
                ") " +
                "SELECT " +
                "  COALESCE(b.supplier_gstin, p.supplier_gstin) as gstin, " +
                "  COALESCE(b.invoice_no, p.invoice_no) as inv_no, " +
                "  b.invoice_date as book_date, p.invoice_date as portal_date, " +
                "  b.taxable_value as book_txval, p.taxable_value as portal_txval, " +
                "  b.igst as book_igst, p.igst as portal_igst, " +
                "  CASE " +
                "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL THEN " +
                "      CASE WHEN ABS(b.taxable_value - p.taxable_value) < 1.0 THEN 'MATCHED' ELSE 'VALUE_MISMATCH' END " +
                "    WHEN b.book_id IS NOT NULL THEN 'MISSING_IN_2B' " +
                "    ELSE 'MISSING_IN_BOOKS' " +
                "  END as status " +
                "FROM books b " +
                "FULL OUTER JOIN portal p ON b.supplier_gstin = p.supplier_gstin AND b.invoice_no = p.invoice_no";
        
        List<Map<String, Object>> results = new java.util.ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setString(2, taxPeriod);
            ps.setInt(3, tenantId);
            ps.setString(4, taxPeriod);
            
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new java.util.HashMap<>();
                    row.put("gstin", rs.getString("gstin"));
                    row.put("inv_no", rs.getString("inv_no"));
                    row.put("book_date", rs.getDate("book_date") != null ? rs.getDate("book_date").toLocalDate() : null);
                    row.put("portal_date", rs.getDate("portal_date") != null ? rs.getDate("portal_date").toLocalDate() : null);
                    row.put("book_txval", rs.getBigDecimal("book_txval"));
                    row.put("portal_txval", rs.getBigDecimal("portal_txval"));
                    row.put("book_igst", rs.getBigDecimal("book_igst"));
                    row.put("portal_igst", rs.getBigDecimal("portal_igst"));
                    row.put("status", rs.getString("status"));
                    results.add(row);
                }
            }
        }
        return results;
    }
}
