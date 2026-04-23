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

    private void insertAction(Connection conn, int tenantId, long resultId, OverrideAction action, String note, Integer userId) throws SQLException {
        String sql = "INSERT INTO gst_reconciliation_action (tenant_id, reconciliation_result_id, action_type, action_note, action_by) " +
                "VALUES (?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setLong(2, resultId);
            ps.setString(3, action.name());
            ps.setString(4, note);
            ps.setObject(5, userId);
            ps.executeUpdate();
        }
    }
}
