package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstPeriodUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.LocalDate;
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
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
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
                try {
                    conn.rollback();
                } catch (SQLException rollbackEx) {
                    logger.error("Failed to rollback GST reconciliation override", rollbackEx);
                }
                throw e;
            } finally {
                try {
                    conn.setAutoCommit(originalAutoCommit);
                } catch (SQLException autoCommitEx) {
                    logger.error("Failed to restore auto-commit", autoCommitEx);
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
         if (GstPeriodUtil.isQuarter(taxPeriod) || GstPeriodUtil.isFinancialYear(taxPeriod)) {
             GstPeriodUtil.DateRange range = GstPeriodUtil.parseRange(taxPeriod);
             return getGstr2bReconciliation(taxPeriod, range.start(), range.end());
         }
         String sql = "WITH books AS (" +
                 "  SELECT pi.id as book_id, UPPER(COALESCE(v.gst_no, '')) as supplier_gstin, pi.invoice_no, " +
                 "         regexp_replace(UPPER(COALESCE(pi.invoice_no, '')), '[^A-Z0-9]', '', 'g') as invoice_key, pi.invoice_date, " +
                 "         (pi.net_amount - COALESCE(pi.cgst_amount,0) - COALESCE(pi.sgst_amount,0) - COALESCE(pi.igst_amount,0)) as taxable_value, " +
                 "         COALESCE(pi.discount_amount, 0) as discount_amount, " +
                 "         pi.cgst_amount as cgst, pi.sgst_amount as sgst, pi.igst_amount as igst " +
                 "  FROM purchase_invoice pi " +
                 "  LEFT JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id " +
                 "  WHERE pi.tenant_id = ? AND (" +
                 "    TO_CHAR(pi.invoice_date, 'YYYY-MM') = ? OR " +
                 "    EXISTS (SELECT 1 FROM gst_portal_purchase_doc g WHERE g.tenant_id = pi.tenant_id AND UPPER(g.supplier_gstin) = UPPER(COALESCE(v.gst_no, '')) AND regexp_replace(UPPER(COALESCE(g.document_number, '')), '[^A-Z0-9]', '', 'g') = regexp_replace(UPPER(COALESCE(pi.invoice_no, '')), '[^A-Z0-9]', '', 'g') AND g.tax_period = ?) " +
                 "  ) " +
                 "), portal AS (" +
                 "  SELECT DISTINCT ON (UPPER(g2b.supplier_gstin), regexp_replace(UPPER(COALESCE(g2b.document_number, '')), '[^A-Z0-9]', '', 'g')) " +
                 "         g2b.id as portal_id, UPPER(g2b.supplier_gstin) as supplier_gstin, g2b.document_number as invoice_no, " +
                 "         regexp_replace(UPPER(COALESCE(g2b.document_number, '')), '[^A-Z0-9]', '', 'g') as invoice_key, g2b.document_date as invoice_date, " +
                 "         g2b.taxable_value, g2b.cgst_amount as cgst, g2b.sgst_amount as sgst, g2b.igst_amount as igst " +
                 "  FROM gst_portal_purchase_doc g2b " +
                 "  WHERE g2b.tenant_id = ? AND g2b.tax_period = ? AND g2b.source_type = 'GSTR2B'" +
                 "  ORDER BY UPPER(g2b.supplier_gstin), regexp_replace(UPPER(COALESCE(g2b.document_number, '')), '[^A-Z0-9]', '', 'g'), g2b.id DESC" +
                 ") " +
                 "SELECT " +
                 "  b.book_id, " +
                 "  COALESCE(b.supplier_gstin, p.supplier_gstin) as gstin, " +
                 "  COALESCE(b.invoice_no, p.invoice_no) as inv_no, " +
                 "  b.invoice_date as book_date, p.invoice_date as portal_date, " +
                 "  b.taxable_value as book_txval, p.taxable_value as portal_txval, " +
                 "  b.igst as book_igst, p.igst as portal_igst, " +
                 "  COALESCE(b.taxable_value, 0) - COALESCE(p.taxable_value, 0) AS difference, " +
                 "  CASE WHEN COALESCE(p.taxable_value, 0) = 0 THEN NULL " +
                 "       ELSE ROUND(((COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) / COALESCE(p.taxable_value,1)) * 100, 2) END AS difference_pct, " +
                 "  CASE " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) < 0.01 THEN 'Fully Matched' " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL AND b.discount_amount > 0 " +
                 "         AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) BETWEEN 0.01 AND b.discount_amount + 0.01 " +
                 "         THEN 'Trade Discount Applied in Books' " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL " +
                 "         AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) < 1.0 " +
                 "         THEN 'Rounding Difference' " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NULL THEN 'Supplier not filed in GSTR-2B' " +
                 "    WHEN b.book_id IS NULL AND p.portal_id IS NOT NULL THEN 'Invoice not in Books' " +
                 "    ELSE 'Genuine Value Discrepancy - Verify with Supplier' " +
                 "  END as mismatch_reason, " +
                 "  CASE " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL THEN " +
                 "      CASE " +
                 "        WHEN ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) < 1.0 THEN 'MATCHED' " +
                 "        WHEN b.discount_amount > 0 " +
                 "             AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) <= b.discount_amount + 0.01 " +
                 "             THEN 'TOLERABLE_MISMATCH' " +
                 "        WHEN ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) / NULLIF(COALESCE(p.taxable_value,b.taxable_value), 0) <= 0.02 " +
                 "             THEN 'TOLERABLE_MISMATCH' " +
                 "        ELSE 'VALUE_MISMATCH' " +
                 "      END " +
                 "    WHEN b.book_id IS NOT NULL THEN 'MISSING_IN_2B' " +
                 "    ELSE 'MISSING_IN_BOOKS' " +
                 "  END as status " +
                 "FROM books b " +
                 "FULL OUTER JOIN portal p ON b.supplier_gstin = p.supplier_gstin AND b.invoice_key = p.invoice_key";
        
        List<Map<String, Object>> results = new java.util.ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setString(2, taxPeriod);
            ps.setString(3, taxPeriod);
            ps.setInt(4, tenantId);
            ps.setString(5, taxPeriod);
            
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new java.util.HashMap<>();
                    row.put("purchase_id", rs.getObject("book_id") != null ? rs.getInt("book_id") : null);
                    row.put("gstin", rs.getString("gstin"));
                    row.put("inv_no", rs.getString("inv_no"));
                    row.put("book_date", rs.getDate("book_date") != null ? rs.getDate("book_date").toLocalDate() : null);
                    row.put("portal_date", rs.getDate("portal_date") != null ? rs.getDate("portal_date").toLocalDate() : null);
                    row.put("book_txval", rs.getBigDecimal("book_txval"));
                    row.put("portal_txval", rs.getBigDecimal("portal_txval"));
                    row.put("book_igst", rs.getBigDecimal("book_igst"));
                    row.put("portal_igst", rs.getBigDecimal("portal_igst"));
                    row.put("difference", rs.getBigDecimal("difference"));
                    row.put("difference_pct", rs.getBigDecimal("difference_pct"));
                    row.put("mismatch_reason", rs.getString("mismatch_reason"));
                    row.put("status", rs.getString("status"));
                    results.add(row);
                }
            }
        }
         return results;
     }

     public List<Map<String, Object>> getGstr2bReconciliation(String periodKey, LocalDate start, LocalDate end) throws SQLException {
         List<String> portalPeriods = GstPeriodUtil.monthKeys(periodKey);
         String periodPlaceholders = String.join(",", java.util.Collections.nCopies(portalPeriods.size(), "?"));
         String sql = "WITH books AS (" +
                 "  SELECT pi.id as book_id, UPPER(COALESCE(v.gst_no, '')) as supplier_gstin, pi.invoice_no, " +
                 "         regexp_replace(UPPER(COALESCE(pi.invoice_no, '')), '[^A-Z0-9]', '', 'g') as invoice_key, pi.invoice_date, " +
                 "         (pi.net_amount - COALESCE(pi.cgst_amount,0) - COALESCE(pi.sgst_amount,0) - COALESCE(pi.igst_amount,0)) as taxable_value, " +
                 "         COALESCE(pi.discount_amount, 0) as discount_amount, " +
                 "         pi.cgst_amount as cgst, pi.sgst_amount as sgst, pi.igst_amount as igst " +
                 "  FROM purchase_invoice pi " +
                 "  LEFT JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id " +
                 "  WHERE pi.tenant_id = ? AND pi.invoice_date >= ? AND pi.invoice_date <= ? " +
                 "), portal AS (" +
                 "  SELECT DISTINCT ON (UPPER(g2b.supplier_gstin), regexp_replace(UPPER(COALESCE(g2b.document_number, '')), '[^A-Z0-9]', '', 'g')) " +
                 "         g2b.id as portal_id, UPPER(g2b.supplier_gstin) as supplier_gstin, g2b.document_number as invoice_no, " +
                 "         regexp_replace(UPPER(COALESCE(g2b.document_number, '')), '[^A-Z0-9]', '', 'g') as invoice_key, g2b.document_date as invoice_date, " +
                 "         g2b.taxable_value, g2b.cgst_amount as cgst, g2b.sgst_amount as sgst, g2b.igst_amount as igst " +
                 "  FROM gst_portal_purchase_doc g2b " +
                 "  WHERE g2b.tenant_id = ? AND g2b.tax_period IN (" + periodPlaceholders + ") AND g2b.source_type = 'GSTR2B'" +
                 "  ORDER BY UPPER(g2b.supplier_gstin), regexp_replace(UPPER(COALESCE(g2b.document_number, '')), '[^A-Z0-9]', '', 'g'), g2b.id DESC" +
                 ") " +
                 baseReconSelect();

         List<Map<String, Object>> results = new java.util.ArrayList<>();
         try (Connection conn = DatabaseUtil.getConnection();
              PreparedStatement ps = conn.prepareStatement(sql)) {
             int tenantId = TenantContext.getCurrentTenantId();
             ps.setInt(1, tenantId);
             ps.setTimestamp(2, Timestamp.valueOf(start.atStartOfDay()));
             ps.setTimestamp(3, Timestamp.valueOf(end.atTime(23, 59, 59)));
             ps.setInt(4, tenantId);
             for (int i = 0; i < portalPeriods.size(); i++) {
                 ps.setString(5 + i, portalPeriods.get(i));
             }

             try (ResultSet rs = ps.executeQuery()) {
                 while (rs.next()) {
                     results.add(mapReconRow(rs));
                 }
             }
         }
         logger.info("Loaded {} GSTR-2B reconciliation rows for {} ({} to {})", results.size(), periodKey, start, end);
         return results;
     }

     private String baseReconSelect() {
         return "SELECT " +
                 "  b.book_id, " +
                 "  COALESCE(b.supplier_gstin, p.supplier_gstin) as gstin, " +
                 "  COALESCE(b.invoice_no, p.invoice_no) as inv_no, " +
                 "  b.invoice_date as book_date, p.invoice_date as portal_date, " +
                 "  b.taxable_value as book_txval, p.taxable_value as portal_txval, " +
                 "  b.igst as book_igst, p.igst as portal_igst, " +
                 "  COALESCE(b.taxable_value, 0) - COALESCE(p.taxable_value, 0) AS difference, " +
                 "  CASE WHEN COALESCE(p.taxable_value, 0) = 0 THEN NULL " +
                 "       ELSE ROUND(((COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) / COALESCE(p.taxable_value,1)) * 100, 2) END AS difference_pct, " +
                 "  CASE " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) < 0.01 THEN 'Fully Matched' " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL AND b.discount_amount > 0 " +
                 "         AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) BETWEEN 0.01 AND b.discount_amount + 0.01 " +
                 "         THEN 'Trade Discount Applied in Books' " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL " +
                 "         AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) < 1.0 " +
                 "         THEN 'Rounding Difference' " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NULL THEN 'Supplier not filed in GSTR-2B' " +
                 "    WHEN b.book_id IS NULL AND p.portal_id IS NOT NULL THEN 'Invoice not in Books' " +
                 "    ELSE 'Genuine Value Discrepancy - Verify with Supplier' " +
                 "  END as mismatch_reason, " +
                 "  CASE " +
                 "    WHEN b.book_id IS NOT NULL AND p.portal_id IS NOT NULL THEN " +
                 "      CASE " +
                 "        WHEN ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) < 1.0 THEN 'MATCHED' " +
                 "        WHEN b.discount_amount > 0 " +
                 "             AND ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) <= b.discount_amount + 0.01 " +
                 "             THEN 'TOLERABLE_MISMATCH' " +
                 "        WHEN ABS(COALESCE(b.taxable_value,0) - COALESCE(p.taxable_value,0)) / NULLIF(COALESCE(p.taxable_value,b.taxable_value), 0) <= 0.02 " +
                 "             THEN 'TOLERABLE_MISMATCH' " +
                 "        ELSE 'VALUE_MISMATCH' " +
                 "      END " +
                 "    WHEN b.book_id IS NOT NULL THEN 'MISSING_IN_2B' " +
                 "    ELSE 'MISSING_IN_BOOKS' " +
                 "  END as status " +
                 "FROM books b " +
                 "FULL OUTER JOIN portal p ON b.supplier_gstin = p.supplier_gstin AND b.invoice_key = p.invoice_key";
     }

     private Map<String, Object> mapReconRow(ResultSet rs) throws SQLException {
         Map<String, Object> row = new java.util.HashMap<>();
         row.put("purchase_id", rs.getObject("book_id") != null ? rs.getInt("book_id") : null);
         row.put("gstin", rs.getString("gstin"));
         row.put("inv_no", rs.getString("inv_no"));
         row.put("book_date", rs.getDate("book_date") != null ? rs.getDate("book_date").toLocalDate() : null);
         row.put("portal_date", rs.getDate("portal_date") != null ? rs.getDate("portal_date").toLocalDate() : null);
         row.put("book_txval", rs.getBigDecimal("book_txval"));
         row.put("portal_txval", rs.getBigDecimal("portal_txval"));
         row.put("book_igst", rs.getBigDecimal("book_igst"));
         row.put("portal_igst", rs.getBigDecimal("portal_igst"));
         row.put("difference", rs.getBigDecimal("difference"));
         row.put("difference_pct", rs.getBigDecimal("difference_pct"));
         row.put("mismatch_reason", rs.getString("mismatch_reason"));
         row.put("status", rs.getString("status"));
         return row;
     }
}
