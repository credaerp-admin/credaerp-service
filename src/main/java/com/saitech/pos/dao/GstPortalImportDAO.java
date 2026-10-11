package com.saitech.pos.dao;

import com.saitech.pos.model.GstPortalImportBatch;
import com.saitech.pos.model.GstPortalPurchaseDoc;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.GstPeriodUtil;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstPortalImportDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstPortalImportDAO.class);

    public int createImportBatch(GstPortalImportBatch batch) throws SQLException {
        String sql = "INSERT INTO gst_portal_import_batch (tenant_id, tax_period, import_type, source_filename, source_checksum, status, total_rows, imported_rows, error_rows, error_message, imported_by) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, batch.getTenantId());
            ps.setString(2, batch.getTaxPeriod());
            ps.setString(3, batch.getImportType());
            ps.setString(4, batch.getSourceFilename());
            ps.setString(5, batch.getSourceChecksum());
            ps.setString(6, batch.getStatus());
            ps.setInt(7, batch.getTotalRows());
            ps.setInt(8, batch.getImportedRows());
            ps.setInt(9, batch.getErrorRows());
            ps.setString(10, batch.getErrorMessage());
            ps.setObject(11, batch.getImportedBy());
            ps.executeUpdate();
            try (ResultSet rs = ps.getGeneratedKeys()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        throw new SQLException("Unable to create GST portal import batch.");
    }

    public void deletePortalPurchaseDocsForPeriod(Connection conn, String taxPeriod, String sourceType) throws SQLException {
        String sql = "DELETE FROM gst_portal_purchase_doc WHERE tenant_id = ? AND tax_period = ? AND source_type = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            ps.setString(3, sourceType);
            ps.executeUpdate();
        }
    }

    public int insertPortalPurchaseDocs(Connection conn, List<GstPortalPurchaseDoc> docs) throws SQLException {
        if (docs == null || docs.isEmpty()) {
            return 0;
        }

        String sql = "INSERT INTO gst_portal_purchase_doc (tenant_id, batch_id, tax_period, source_type, portal_section, supplier_gstin, supplier_name, document_type, document_number, document_date, pos_state_code, is_reverse_charge, taxable_value, cgst_amount, sgst_amount, igst_amount, cess_amount, total_tax, total_value, itc_availability, ims_action, raw_payload) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            for (GstPortalPurchaseDoc doc : docs) {
                ps.setInt(1, doc.getTenantId());
                ps.setObject(2, doc.getBatchId());
                ps.setString(3, doc.getTaxPeriod());
                ps.setString(4, doc.getSourceType());
                ps.setString(5, doc.getPortalSection());
                ps.setString(6, doc.getSupplierGstin());
                ps.setString(7, doc.getSupplierName());
                ps.setString(8, doc.getDocumentType());
                ps.setString(9, doc.getDocumentNumber());
                ps.setObject(10, doc.getDocumentDate());
                ps.setString(11, doc.getPosStateCode());
                ps.setBoolean(12, doc.isReverseCharge());
                ps.setBigDecimal(13, zero(doc.getTaxableValue()));
                ps.setBigDecimal(14, zero(doc.getCgstAmount()));
                ps.setBigDecimal(15, zero(doc.getSgstAmount()));
                ps.setBigDecimal(16, zero(doc.getIgstAmount()));
                ps.setBigDecimal(17, zero(doc.getCessAmount()));
                ps.setBigDecimal(18, zero(doc.getTotalTax()));
                ps.setBigDecimal(19, zero(doc.getTotalValue()));
                ps.setString(20, doc.getItcAvailability());
                ps.setString(21, doc.getImsAction());
                ps.setString(22, doc.getRawPayload());
                ps.addBatch();
            }
            int[] counts = ps.executeBatch();
            return counts.length;
        }
    }

    public void upsertPortalImportMetadata(Connection conn, String taxPeriod, LocalDateTime importedAt) throws SQLException {
        String sql = "INSERT INTO gst_filing_period (tenant_id, financial_year, tax_period, portal_2b_imported_at, updated_at) " +
                "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP) " +
                "ON CONFLICT (tenant_id, tax_period) DO UPDATE SET portal_2b_imported_at = EXCLUDED.portal_2b_imported_at, updated_at = CURRENT_TIMESTAMP";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, deriveFinancialYear(taxPeriod));
            ps.setString(3, taxPeriod);
            ps.setTimestamp(4, Timestamp.valueOf(importedAt));
            ps.executeUpdate();
        }
    }

    public void upsertImsImportMetadata(Connection conn, String taxPeriod, LocalDateTime importedAt) throws SQLException {
        String sql = "INSERT INTO gst_filing_period (tenant_id, financial_year, tax_period, ims_imported_at, updated_at) " +
                "VALUES (?, ?, ?, ?, CURRENT_TIMESTAMP) " +
                "ON CONFLICT (tenant_id, tax_period) DO UPDATE SET ims_imported_at = EXCLUDED.ims_imported_at, updated_at = CURRENT_TIMESTAMP";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, deriveFinancialYear(taxPeriod));
            ps.setString(3, taxPeriod);
            ps.setTimestamp(4, Timestamp.valueOf(importedAt));
            ps.executeUpdate();
        }
    }

    public void markBatchCompleted(Connection conn, int batchId, int totalRows, int importedRows, int errorRows) throws SQLException {
        updateBatchStatus(conn, batchId, "COMPLETED", totalRows, importedRows, errorRows, null);
    }

    public void markBatchFailed(int batchId, int totalRows, int importedRows, int errorRows, String errorMessage) {
        String sql = "UPDATE gst_portal_import_batch SET status = ?, total_rows = ?, imported_rows = ?, error_rows = ?, error_message = ?, completed_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "FAILED");
            ps.setInt(2, totalRows);
            ps.setInt(3, importedRows);
            ps.setInt(4, errorRows);
            ps.setString(5, errorMessage);
            ps.setInt(6, batchId);
            ps.setInt(7, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Unable to mark GST portal import batch {} as failed", batchId, e);
        }
    }

    public int countImportedPurchaseDocs(LocalDate startDate, LocalDate endDate) {
        String sql = "SELECT COUNT(*) FROM gst_portal_purchase_doc WHERE tenant_id = ? AND source_type = 'GSTR2B' AND document_date >= ? AND document_date <= ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, startDate);
            ps.setObject(3, endDate);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting imported GST portal purchase documents", e);
        }
        return 0;
    }

    public int countImportedImsDocs(LocalDate startDate, LocalDate endDate) {
        String sql = "SELECT COUNT(*) FROM gst_portal_purchase_doc WHERE tenant_id = ? AND source_type = 'IMS' AND tax_period BETWEEN ? AND ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, formatTaxPeriod(startDate));
            ps.setString(3, formatTaxPeriod(endDate));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting imported IMS purchase documents", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getImportedPurchaseDocs(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT portal_section, supplier_gstin, supplier_name, document_type, document_number, document_date, pos_state_code, is_reverse_charge, taxable_value, cgst_amount, sgst_amount, igst_amount, cess_amount, total_tax, total_value, itc_availability, tax_period " +
                "FROM gst_portal_purchase_doc " +
                "WHERE tenant_id = ? AND source_type = 'GSTR2B' AND document_date >= ? AND document_date <= ? " +
                "ORDER BY tax_period DESC, document_date DESC NULLS LAST, document_number DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setObject(2, startDate);
            ps.setObject(3, endDate);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("portal_section", JdbcUtil.safeGetString(rs, "portal_section"));
                    row.put("supplier_gstin", JdbcUtil.safeGetString(rs, "supplier_gstin"));
                    row.put("supplier_name", JdbcUtil.safeGetString(rs, "supplier_name"));
                    row.put("document_type", JdbcUtil.safeGetString(rs, "document_type"));
                    row.put("document_number", JdbcUtil.safeGetString(rs, "document_number"));
                    row.put("document_date", JdbcUtil.safeGetLocalDate(rs, "document_date"));
                    row.put("pos_state_code", JdbcUtil.safeGetString(rs, "pos_state_code"));
                    row.put("reverse_charge", rs.getBoolean("is_reverse_charge"));
                    row.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    row.put("cgst_amount", JdbcUtil.safeGetBigDecimal(rs, "cgst_amount"));
                    row.put("sgst_amount", JdbcUtil.safeGetBigDecimal(rs, "sgst_amount"));
                    row.put("igst_amount", JdbcUtil.safeGetBigDecimal(rs, "igst_amount"));
                    row.put("cess_amount", JdbcUtil.safeGetBigDecimal(rs, "cess_amount"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    row.put("itc_availability", JdbcUtil.safeGetString(rs, "itc_availability"));
                    row.put("tax_period", JdbcUtil.safeGetString(rs, "tax_period"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading imported GST portal purchase documents", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getImportedImsDocs(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "WITH override_doc AS (" +
                "  SELECT DISTINCT ON (r.portal_purchase_doc_id) r.id AS override_id, r.portal_purchase_doc_id, r.status AS override_status, " +
                "    COALESCE(NULLIF(r.reason_code, ''), '') AS override_bucket " +
                "  FROM gst_reconciliation_result r " +
                "  WHERE r.tenant_id = ? AND r.recon_type = 'PURCHASE_IMS' AND r.portal_purchase_doc_id IS NOT NULL " +
                "  ORDER BY r.portal_purchase_doc_id, r.created_at DESC" +
                "), override_action AS (" +
                "  SELECT DISTINCT ON (a.reconciliation_result_id) a.reconciliation_result_id, a.action_type, a.action_note " +
                "  FROM gst_reconciliation_action a WHERE a.tenant_id = ? " +
                "  ORDER BY a.reconciliation_result_id, a.created_at DESC" +
                ") " +
                "SELECT pd.id AS portal_doc_id, pd.portal_section, pd.supplier_gstin, pd.supplier_name, pd.document_type, pd.document_number, pd.document_date, pd.pos_state_code, pd.is_reverse_charge, " +
                "  pd.taxable_value, pd.total_tax, pd.total_value, pd.itc_availability, pd.ims_action, pd.tax_period, " +
                "  od.override_id, od.override_status, od.override_bucket, oa.action_type, oa.action_note " +
                "FROM gst_portal_purchase_doc " +
                " pd " +
                "LEFT JOIN override_doc od ON od.portal_purchase_doc_id = pd.id " +
                "LEFT JOIN override_action oa ON oa.reconciliation_result_id = od.override_id " +
                "WHERE pd.tenant_id = ? AND pd.source_type = 'IMS' AND pd.tax_period BETWEEN ? AND ? " +
                "ORDER BY pd.tax_period DESC, pd.document_date DESC NULLS LAST, pd.document_number DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            ps.setString(idx++, formatTaxPeriod(startDate));
            ps.setString(idx, formatTaxPeriod(endDate));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("portal_doc_id", JdbcUtil.safeGetLong(rs, "portal_doc_id"));
                    row.put("portal_section", JdbcUtil.safeGetString(rs, "portal_section"));
                    row.put("supplier_gstin", JdbcUtil.safeGetString(rs, "supplier_gstin"));
                    row.put("supplier_name", JdbcUtil.safeGetString(rs, "supplier_name"));
                    row.put("document_type", JdbcUtil.safeGetString(rs, "document_type"));
                    row.put("document_number", JdbcUtil.safeGetString(rs, "document_number"));
                    row.put("document_date", JdbcUtil.safeGetLocalDate(rs, "document_date"));
                    row.put("pos_state_code", JdbcUtil.safeGetString(rs, "pos_state_code"));
                    row.put("reverse_charge", rs.getBoolean("is_reverse_charge"));
                    row.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    row.put("itc_availability", JdbcUtil.safeGetString(rs, "itc_availability"));
                    row.put("ims_action", JdbcUtil.safeGetString(rs, "ims_action"));
                    row.put("override_status", JdbcUtil.safeGetString(rs, "override_status"));
                    row.put("override_bucket", JdbcUtil.safeGetString(rs, "override_bucket"));
                    row.put("override_action_type", JdbcUtil.safeGetString(rs, "action_type"));
                    row.put("override_action_note", JdbcUtil.safeGetString(rs, "action_note"));
                    row.put("tax_period", JdbcUtil.safeGetString(rs, "tax_period"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading imported IMS purchase documents", e);
        }
        return rows;
    }

    private void updateBatchStatus(Connection conn, int batchId, String status, int totalRows, int importedRows, int errorRows, String errorMessage) throws SQLException {
        String sql = "UPDATE gst_portal_import_batch SET status = ?, total_rows = ?, imported_rows = ?, error_rows = ?, error_message = ?, completed_at = CURRENT_TIMESTAMP WHERE id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, totalRows);
            ps.setInt(3, importedRows);
            ps.setInt(4, errorRows);
            ps.setString(5, errorMessage);
            ps.setInt(6, batchId);
            ps.setInt(7, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        }
    }

    private String deriveFinancialYear(String taxPeriod) {
        return GstPeriodUtil.financialYear(taxPeriod);
    }

    private String formatTaxPeriod(LocalDate date) {
        return YearMonth.from(date).toString();
    }

    private BigDecimal zero(BigDecimal value) {
        return value != null ? value : BigDecimal.ZERO;
    }
}
