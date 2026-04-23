package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class TaxReportDAO {
    private static final Logger logger = LoggerFactory.getLogger(TaxReportDAO.class);
    private static final LocalDate B2CL_THRESHOLD_CHANGE_DATE = LocalDate.of(2024, 8, 1);
    private static final BigDecimal B2CL_THRESHOLD_OLD = new BigDecimal("250000");
    private static final BigDecimal B2CL_THRESHOLD_CURRENT = new BigDecimal("100000");
    private final HsnMasterDAO hsnMasterDAO = new HsnMasterDAO();
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();

    public List<Map<String, Object>> getGSTSummaryReport(LocalDate start, LocalDate end) {
        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = "SELECT " +
                     "  si.tax_percent as gst_rate, " +
                     "  COALESCE(SUM(si.cgst_amount), 0) as total_cgst, " +
                     "  COALESCE(SUM(si.sgst_amount), 0) as total_sgst, " +
                     "  COALESCE(SUM(si.tax_amount), 0) as total_tax, " +
                     "  COALESCE(SUM(si.taxable_value), 0) as taxable_value, " +
                     "  COALESCE(SUM(si.net_amount), 0) as total_value " +
                     "FROM sales_item si " +
                     "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "GROUP BY si.tax_percent " +
                     "ORDER BY si.tax_percent";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    BigDecimal rate = JdbcUtil.safeGetBigDecimal(rs, "gst_rate");
                    map.put("rate", rate);
                    map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
                    map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
                    map.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    reports.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GST summary report", e);
        }
        return reports;
    }

    public int getGSTR1ReportCount(LocalDate start, LocalDate end) {
        String sql = "SELECT COUNT(*) FROM (" + buildGstr1PreparedRowsQuery() + ") AS gstr1_rows";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bindGstr1QueryParameters(ps, start, end);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting GSTR-1 records", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getGSTR1Report(LocalDate start, LocalDate end) {
        int totalCount = getGSTR1ReportCount(start, end);
        if (totalCount <= 0) {
            return new ArrayList<>();
        }
        return getGSTR1ReportPage(start, end, 0, totalCount);
    }

    public List<Map<String, Object>> getGSTR1ReportPage(LocalDate start, LocalDate end, int offset, int limit) {
        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = buildGstr1PreparedRowsQuery() +
                " ORDER BY CASE section " +
                "   WHEN 'B2B' THEN 1 WHEN 'B2CL' THEN 2 WHEN 'B2CS' THEN 3 " +
                "   WHEN 'CDNR' THEN 4 WHEN 'CDNUR' THEN 5 " +
                "   WHEN 'NIL_RATED' THEN 6 WHEN 'EXEMPT' THEN 7 WHEN 'NON_GST' THEN 8 " +
                "   WHEN 'DOC' THEN 9 ELSE 10 END, " +
                " invoice_date DESC NULLS LAST, invoice_no DESC, pos_state_code, rate " +
                " LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = bindGstr1QueryParameters(ps, start, end);
            ps.setInt(idx++, limit);
            ps.setInt(idx, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    reports.add(mapGstResultSet(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-1 report page", e);
        }
        return reports;
    }

    public int getHSNSummaryCount(LocalDate start, LocalDate end) {
        String sql = "SELECT COUNT(*) FROM (" + buildHsnSummaryQuery() + ") AS hsn_count";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            bindBasicDateRange(ps, start, end);
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getInt(1);
        } catch (SQLException e) {
            logger.error("Error counting HSN summary records", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getHSNSummary(LocalDate start, LocalDate end) {
        int totalCount = getHSNSummaryCount(start, end);
        if (totalCount <= 0) {
            return new ArrayList<>();
        }
        return getHSNSummaryPage(start, end, 0, totalCount);
    }

    public List<Map<String, Object>> getHSNSummaryPage(LocalDate start, LocalDate end, int offset, int limit) {
        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = buildHsnSummaryQuery() + " ORDER BY classification ASC, hsn_code ASC LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = bindBasicDateRange(ps, start, end);
            ps.setInt(idx++, limit);
            ps.setInt(idx, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    String rawHsn = JdbcUtil.safeGetString(rs, "hsn_code");
                    String normalizedHsn = HsnMasterDAO.normalizeHsnCode(rawHsn);
                    String reportHsn = normalizedHsn.isBlank() ? "UNSPECIFIED" : normalizedHsn;
                    map.put("classification", JdbcUtil.safeGetString(rs, "classification"));
                    map.put("hsn", reportHsn);
                    map.put("uqc", JdbcUtil.safeGetString(rs, "uqc"));
                    map.put("description", resolveHsnDescription(reportHsn, rs.getInt("item_count")));
                    map.put("item_count", rs.getInt("item_count"));
                    map.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
                    map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
                    map.put("igst", JdbcUtil.safeGetBigDecimal(rs, "total_igst"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("total", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    reports.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating HSN summary page", e);
        }
        return reports;
    }

    private String resolveHsnDescription(String reportHsn, int itemCount) {
        if (reportHsn == null || reportHsn.isBlank() || "UNSPECIFIED".equalsIgnoreCase(reportHsn)) {
            return "HSN not maintained in item master";
        }

        HsnMasterDAO.HsnCode match = hsnMasterDAO.findByCode(reportHsn);
        if (match != null && match.getDescription() != null && !match.getDescription().isBlank()) {
            return match.getDescription().trim();
        }

        return itemCount > 1
                ? "Multiple items mapped under HSN " + reportHsn + " - verify exact classification"
                : "Goods mapped under HSN " + reportHsn + " - verify exact classification";
    }

    private Map<String, Object> mapGstResultSet(ResultSet rs) throws SQLException {
        Map<String, Object> map = new HashMap<>();
        map.put("type", JdbcUtil.safeGetString(rs, "section"));
        map.put("section", JdbcUtil.safeGetString(rs, "section"));
        map.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
        map.put("invoice_date", rs.getDate("invoice_date") != null ? rs.getDate("invoice_date").toLocalDate() : null);
        map.put("gstin", JdbcUtil.safeGetString(rs, "gstin"));
        map.put("recipient_name", JdbcUtil.safeGetString(rs, "recipient_name"));
        map.put("pos_state_code", JdbcUtil.safeGetString(rs, "pos_state_code"));
        map.put("supply_nature", JdbcUtil.safeGetString(rs, "supply_nature"));
        map.put("document_count", JdbcUtil.safeGetInt(rs, "document_count"));
        map.put("rate", JdbcUtil.safeGetBigDecimal(rs, "rate"));
        map.put("reverse_charge", JdbcUtil.safeGetBoolean(rs, "reverse_charge"));
        map.put("document_type", JdbcUtil.safeGetString(rs, "document_type"));
        map.put("invoice_type", JdbcUtil.safeGetString(rs, "invoice_type"));
        map.put("original_invoice_no", JdbcUtil.safeGetString(rs, "original_invoice_no"));
        map.put("original_invoice_date", JdbcUtil.safeGetLocalDate(rs, "original_invoice_date"));
        
        BigDecimal taxableValue = JdbcUtil.safeGetBigDecimal(rs, "taxable_value");
        BigDecimal totalTax = JdbcUtil.safeGetBigDecimal(rs, "total_tax");
        BigDecimal totalValue = JdbcUtil.safeGetBigDecimal(rs, "total_value");
        
        map.put("taxable_value", taxableValue);
        map.put("total_tax", totalTax);
        map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
        map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
        map.put("total_cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
        map.put("total_sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
        map.put("invoice_value", totalValue);
        map.put("total_invoice_value", totalValue);
        map.put("total_value", totalValue);
        
        return map;
    }

    private int bindBasicDateRange(PreparedStatement ps, LocalDate start, LocalDate end) throws SQLException {
        ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
        ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
        ps.setInt(3, TenantContext.getCurrentTenantId());
        ps.setInt(4, TenantContext.getCurrentTenantId());
        return 5;
    }

    private int bindGstr1QueryParameters(PreparedStatement ps, LocalDate start, LocalDate end) throws SQLException {
        CompanySettings settings = companySettingsDAO.getSettings();
        String companyStateCode = settings != null && settings.getStateCode() != null ? settings.getStateCode().trim() : "";

        int idx = 1;
        Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
        Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
        int tenantId = TenantContext.getCurrentTenantId();
        ps.setString(idx++, companyStateCode);
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);
        ps.setString(idx++, companyStateCode);
        ps.setString(idx++, companyStateCode);
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);
        ps.setString(idx++, companyStateCode);
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        return idx;
    }

    private String buildGstr1PreparedRowsQuery() {
        return "WITH invoice_source AS (" +
                " SELECT sinv.id AS sales_invoice_id, sinv.invoice_no, sinv.invoice_date::date AS invoice_date, sinv.net_amount, " +
                "   COALESCE(NULLIF(sinv.supply_type, ''), 'REGULAR') AS supply_type, " +
                "   COALESCE(sinv.is_reverse_charge, FALSE) AS reverse_charge, " +
                "   COALESCE(NULLIF(sinv.document_type, ''), 'INV') AS document_type, " +
                "   COALESCE(NULLIF(c.gst_no, ''), '') AS gstin, " +
                "   COALESCE(NULLIF(c.legal_name, ''), NULLIF(c.name, ''), 'Unregistered Customer') AS recipient_name, " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "       CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END) AS pos_state_code, " +
                "   COALESCE(si.tax_percent, 0) AS rate, " +
                "   COALESCE(NULLIF(si.gst_supply_category, ''), NULLIF(t.tax_type, ''), 'TAXABLE') AS gst_supply_category, " +
                "   COALESCE(si.taxable_value, 0) AS taxable_value, " +
                "   COALESCE(si.cgst_amount, 0) AS cgst_amount, COALESCE(si.sgst_amount, 0) AS sgst_amount, COALESCE(si.tax_amount, 0) AS tax_amount " +
                " FROM sales_item si " +
                " JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                " LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                " LEFT JOIN tax t ON i.tax_id = t.id AND t.tenant_id = i.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "   AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "   AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                "), invoice_rate_base AS (" +
                " SELECT sales_invoice_id, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, gst_supply_category, " +
                "   CASE WHEN COALESCE(pos_state_code, '') = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   MAX(reverse_charge) AS reverse_charge, MAX(document_type) AS document_type, MAX(supply_type) AS supply_type, " +
                "   rate, COALESCE(SUM(taxable_value), 0) AS taxable_value, COALESCE(SUM(cgst_amount), 0) AS total_cgst, " +
                "   COALESCE(SUM(sgst_amount), 0) AS total_sgst, COALESCE(SUM(tax_amount), 0) AS total_tax, " +
                "   COALESCE(SUM(taxable_value + tax_amount), 0) AS row_total_value, COALESCE(MAX(net_amount), 0) AS total_invoice_value " +
                " FROM invoice_source " +
                " GROUP BY sales_invoice_id, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, gst_supply_category, rate" +
                "), prepared_rows AS (" +
                " SELECT sales_invoice_id, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "   taxable_value, total_cgst, total_sgst, total_tax, row_total_value, total_invoice_value, reverse_charge, document_type, " +
                "   CASE " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('SEZ_WP','SEZWP','SEZ_WITH_PAYMENT','SEZ WITH PAYMENT') THEN 'SEZWP' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('SEZ_WOP','SEZWOP','SEZ_WITHOUT_PAYMENT','SEZ WITHOUT PAYMENT') THEN 'SEZWOP' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('DE','DEEMED_EXPORT','DEEMED EXPORT') THEN 'DE' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('EXPORT_WP','EXPORTWP','EXPWP','EXPORT_WITH_PAYMENT','EXPORT WITH PAYMENT') THEN 'EXPWP' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('EXPORT_WOP','EXPORTWOP','EXPWOP','EXPORT_WITHOUT_PAYMENT','EXPORT WITHOUT PAYMENT') THEN 'EXPWOP' " +
                "     ELSE 'REGULAR' END AS invoice_type, " +
                "   CASE " +
                "     WHEN gstin <> '' THEN 'B2B' " +
                "     WHEN supply_nature = 'INTER' AND total_invoice_value > " +
                "       CASE WHEN invoice_date >= DATE '" + B2CL_THRESHOLD_CHANGE_DATE + "' THEN " + B2CL_THRESHOLD_CURRENT.toPlainString() +
                "            ELSE " + B2CL_THRESHOLD_OLD.toPlainString() + " END THEN 'B2CL' " +
                "     ELSE 'B2CS' " +
                "   END AS section " +
                " FROM invoice_rate_base WHERE gst_supply_category = 'TAXABLE'" +
                "), non_taxable_summary AS (" +
                " SELECT CASE gst_supply_category " +
                "     WHEN 'NIL_RATED' THEN 'NIL_RATED' " +
                "     WHEN 'EXEMPT' THEN 'EXEMPT' " +
                "     ELSE 'NON_GST' END AS section, " +
                "   pos_state_code, supply_nature, COUNT(DISTINCT sales_invoice_id) AS document_count, " +
                "   COALESCE(SUM(taxable_value), 0) AS taxable_value, COALESCE(SUM(row_total_value), 0) AS total_value " +
                " FROM invoice_rate_base " +
                " WHERE gst_supply_category <> 'TAXABLE' " +
                " GROUP BY gst_supply_category, pos_state_code, supply_nature" +
                "), invoice_document_profile AS (" +
                " SELECT sales_invoice_id, " +
                "   SUM(CASE WHEN gst_supply_category = 'TAXABLE' THEN 1 ELSE 0 END) AS taxable_lines, " +
                "   SUM(CASE WHEN gst_supply_category <> 'TAXABLE' THEN 1 ELSE 0 END) AS non_taxable_lines " +
                " FROM invoice_rate_base " +
                " GROUP BY sales_invoice_id" +
                "), return_note_base AS (" +
                " SELECT sr.id AS sales_return_id, sr.return_no AS note_no, sr.return_date::date AS note_date, " +
                "   sinv.invoice_no AS original_invoice_no, sinv.invoice_date::date AS original_invoice_date, " +
                "   COALESCE(NULLIF(sinv.supply_type, ''), 'REGULAR') AS supply_type, " +
                "   COALESCE(sinv.is_reverse_charge, FALSE) AS reverse_charge, " +
                "   COALESCE(NULLIF(sinv.document_type, ''), 'INV') AS document_type, " +
                "   COALESCE(NULLIF(c.gst_no, ''), '') AS gstin, " +
                "   COALESCE(NULLIF(c.legal_name, ''), NULLIF(c.name, ''), 'Unregistered Customer') AS recipient_name, " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "       CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END) AS pos_state_code, " +
                "   COALESCE(sri.tax_percent, 0) AS rate, " +
                "   COALESCE(NULLIF(sri.gst_supply_category, ''), NULLIF(t.tax_type, ''), 'TAXABLE') AS gst_supply_category, " +
                "   COALESCE(SUM(sri.taxable_value), 0) AS taxable_value, " +
                "   COALESCE(SUM(sri.cgst_amount), 0) AS total_cgst, COALESCE(SUM(sri.sgst_amount), 0) AS total_sgst, " +
                "   COALESCE(SUM(sri.tax_amount), 0) AS total_tax, COALESCE(SUM(sri.net_amount), 0) AS total_value " +
                " FROM sales_return_item sri " +
                " JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                " JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id " +
                " LEFT JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id " +
                " LEFT JOIN tax t ON i.tax_id = t.id AND t.tenant_id = i.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sr.return_date >= ? AND sr.return_date <= ? " +
                "   AND sr.tenant_id = ? AND sri.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                " GROUP BY sr.id, sr.return_no, sr.return_date::date, sinv.invoice_no, sinv.invoice_date::date, sinv.supply_type, sinv.is_reverse_charge, sinv.document_type, " +
                "   COALESCE(NULLIF(c.gst_no, ''), ''), " +
                "   COALESCE(NULLIF(c.legal_name, ''), NULLIF(c.name, ''), 'Unregistered Customer'), " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "       CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END), " +
                "   COALESCE(sri.tax_percent, 0), COALESCE(NULLIF(sri.gst_supply_category, ''), NULLIF(t.tax_type, ''), 'TAXABLE')" +
                "), prepared_notes AS (" +
                " SELECT sales_return_id, note_no, note_date, original_invoice_no, original_invoice_date, reverse_charge, document_type, " +
                "   CASE " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('SEZ_WP','SEZWP','SEZ_WITH_PAYMENT','SEZ WITH PAYMENT') THEN 'SEZWP' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('SEZ_WOP','SEZWOP','SEZ_WITHOUT_PAYMENT','SEZ WITHOUT PAYMENT') THEN 'SEZWOP' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('DE','DEEMED_EXPORT','DEEMED EXPORT') THEN 'DE' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('EXPORT_WP','EXPORTWP','EXPWP','EXPORT_WITH_PAYMENT','EXPORT WITH PAYMENT') THEN 'EXPWP' " +
                "     WHEN UPPER(COALESCE(supply_type, '')) IN ('EXPORT_WOP','EXPORTWOP','EXPWOP','EXPORT_WITHOUT_PAYMENT','EXPORT WITHOUT PAYMENT') THEN 'EXPWOP' " +
                "     ELSE 'REGULAR' END AS invoice_type, " +
                "   gstin, recipient_name, pos_state_code, " +
                "   CASE WHEN COALESCE(pos_state_code, '') = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   rate, taxable_value, total_cgst, total_sgst, total_tax, total_value, " +
                "   CASE WHEN gstin <> '' THEN 'CDNR' ELSE 'CDNUR' END AS section " +
                " FROM return_note_base" +
                "), document_summary AS (" +
                " SELECT CASE " +
                "     WHEN COALESCE(idp.taxable_lines, 0) = 0 AND COALESCE(idp.non_taxable_lines, 0) > 0 THEN 'Bill of Supply' " +
                "     ELSE 'Tax Invoice' END AS document_category, " +
                "   MIN(sinv.invoice_no) AS from_no, MAX(sinv.invoice_no) AS to_no, " +
                "   COUNT(*) AS total_docs, " +
                "   SUM(CASE WHEN COALESCE(sinv.status, 'Active') = 'Cancelled' THEN 1 ELSE 0 END) AS cancelled_docs, " +
                "   COUNT(*) - SUM(CASE WHEN COALESCE(sinv.status, 'Active') = 'Cancelled' THEN 1 ELSE 0 END) AS net_docs " +
                " FROM sales_invoice sinv " +
                " LEFT JOIN invoice_document_profile idp ON idp.sales_invoice_id = sinv.id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? AND sinv.tenant_id = ? " +
                " GROUP BY CASE " +
                "     WHEN COALESCE(idp.taxable_lines, 0) = 0 AND COALESCE(idp.non_taxable_lines, 0) > 0 THEN 'Bill of Supply' " +
                "     ELSE 'Tax Invoice' END " +
                " UNION ALL " +
                " SELECT 'Credit Note' AS document_category, MIN(return_no) AS from_no, MAX(return_no) AS to_no, " +
                "   COUNT(*) AS total_docs, 0 AS cancelled_docs, COUNT(*) AS net_docs " +
                " FROM sales_return " +
                " WHERE return_date >= ? AND return_date <= ? AND tenant_id = ? " +
                ") " +
                "SELECT section, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "       taxable_value, total_cgst, total_sgst, total_tax, row_total_value AS total_value, 1 AS document_count, " +
                "       reverse_charge, document_type, invoice_type, NULL::text AS original_invoice_no, NULL::date AS original_invoice_date " +
                "FROM prepared_rows WHERE section IN ('B2B', 'B2CL') " +
                "UNION ALL " +
                "SELECT 'B2CS' AS section, 'CONSOLIDATED' AS invoice_no, NULL::date AS invoice_date, 'URP' AS gstin, " +
                "       'Unregistered Customer' AS recipient_name, pos_state_code, supply_nature, rate, " +
                "       COALESCE(SUM(taxable_value), 0) AS taxable_value, COALESCE(SUM(total_cgst), 0) AS total_cgst, " +
                "       COALESCE(SUM(total_sgst), 0) AS total_sgst, COALESCE(SUM(total_tax), 0) AS total_tax, " +
                "       COALESCE(SUM(row_total_value), 0) AS total_value, COUNT(DISTINCT sales_invoice_id) AS document_count, " +
                "       FALSE AS reverse_charge, 'INV' AS document_type, 'REGULAR' AS invoice_type, NULL::text AS original_invoice_no, NULL::date AS original_invoice_date " +
                "FROM prepared_rows WHERE section = 'B2CS' " +
                "GROUP BY pos_state_code, supply_nature, rate " +
                "UNION ALL " +
                "SELECT section, note_no AS invoice_no, note_date AS invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "       taxable_value, total_cgst, total_sgst, total_tax, total_value, 1 AS document_count, " +
                "       reverse_charge, document_type, invoice_type, original_invoice_no, original_invoice_date " +
                "FROM prepared_notes " +
                "UNION ALL " +
                "SELECT section, 'SUMMARY' AS invoice_no, NULL::date AS invoice_date, '' AS gstin, " +
                "       CASE section WHEN 'NIL_RATED' THEN 'Nil Rated Supplies' WHEN 'EXEMPT' THEN 'Exempt Supplies' ELSE 'Non-GST Supplies' END AS recipient_name, " +
                "       pos_state_code, supply_nature, 0::numeric AS rate, taxable_value, 0::numeric AS total_cgst, 0::numeric AS total_sgst, 0::numeric AS total_tax, total_value, document_count " +
                "       , FALSE AS reverse_charge, 'INV' AS document_type, 'REGULAR' AS invoice_type, NULL::text AS original_invoice_no, NULL::date AS original_invoice_date " +
                "FROM non_taxable_summary " +
                "UNION ALL " +
                "SELECT 'DOC' AS section, document_category AS invoice_no, NULL::date AS invoice_date, '' AS gstin, " +
                "       COALESCE(from_no, '-') || ' -> ' || COALESCE(to_no, '-') AS recipient_name, '' AS pos_state_code, " +
                "       'Total ' || total_docs || ' | Cancelled ' || cancelled_docs AS supply_nature, 0::numeric AS rate, " +
                "       0::numeric AS taxable_value, 0::numeric AS total_cgst, 0::numeric AS total_sgst, 0::numeric AS total_tax, 0::numeric AS total_value, " +
                "       net_docs AS document_count, FALSE AS reverse_charge, 'INV' AS document_type, 'REGULAR' AS invoice_type, NULL::text AS original_invoice_no, NULL::date AS original_invoice_date " +
                "FROM document_summary WHERE total_docs > 0";
    }

    private String buildHsnSummaryQuery() {
        String hsnExpr = "COALESCE(NULLIF(regexp_replace(COALESCE(si.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED')";
        String classificationExpr = "CASE WHEN COALESCE(NULLIF(c.gst_no, ''), '') <> '' THEN 'B2B' ELSE 'B2C' END";
        String uqcExpr = "COALESCE(NULLIF(u.unit_code, ''), 'OTH')";
        return "SELECT " +
                "  " + classificationExpr + " AS classification, " +
                "  " + hsnExpr + " AS hsn_code, " +
                "  " + uqcExpr + " AS uqc, " +
                "  COUNT(DISTINCT si.item_id) AS item_count, " +
                "  COALESCE(SUM((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0)), 0) AS total_qty, " +
                "  COALESCE(SUM(si.taxable_value), 0) AS total_taxable, " +
                "  COALESCE(SUM(si.cgst_amount), 0) AS total_cgst, " +
                "  COALESCE(SUM(si.sgst_amount), 0) AS total_sgst, " +
                "  COALESCE(SUM(si.igst_amount), 0) AS total_igst, " +
                "  COALESCE(SUM(si.tax_amount), 0) AS total_tax, " +
                "  COALESCE(SUM(si.net_amount), 0) AS total_value " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                "LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "  AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "GROUP BY " + classificationExpr + ", " + hsnExpr + ", " + uqcExpr;
    }

    /**
     * Offline-tool EXEMP summary rows: INTER/INTRA x REG/UNREG with NIL/EXEMPT/NON_GST values.
     */
    public List<Map<String, Object>> getGstr1ExempSummary(LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = new ArrayList<>();
        CompanySettings settings = companySettingsDAO.getSettings();
        String companyStateCode = settings != null && settings.getStateCode() != null ? settings.getStateCode().trim() : "";

        String sql = "WITH invoice_lines AS (" +
                " SELECT " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "     CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END" +
                "   ) AS pos_state_code, " +
                "   CASE WHEN COALESCE(NULLIF(c.gst_no, ''), '') <> '' THEN 'REG' ELSE 'UNREG' END AS recipient_type, " +
                "   CASE WHEN COALESCE(NULLIF(COALESCE(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "     CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END" +
                "   ), ''), '' ) = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   COALESCE(NULLIF(si.gst_supply_category, ''), 'TAXABLE') AS gst_supply_category, " +
                "   COALESCE(si.taxable_value, 0) AS taxable_value " +
                " FROM sales_item si " +
                " JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "   AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "   AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                "), bucketed AS (" +
                " SELECT supply_nature, recipient_type, " +
                "   SUM(CASE WHEN gst_supply_category = 'NIL_RATED' THEN taxable_value ELSE 0 END) AS nil_value, " +
                "   SUM(CASE WHEN gst_supply_category = 'EXEMPT' THEN taxable_value ELSE 0 END) AS exempt_value, " +
                "   SUM(CASE WHEN gst_supply_category NOT IN ('TAXABLE','NIL_RATED','EXEMPT') THEN taxable_value ELSE 0 END) AS non_gst_value " +
                " FROM invoice_lines " +
                " GROUP BY supply_nature, recipient_type" +
                ") " +
                "SELECT supply_nature, recipient_type, nil_value, exempt_value, non_gst_value FROM bucketed";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
            int idx = 1;
            ps.setString(idx++, companyStateCode);
            ps.setString(idx++, companyStateCode);
            ps.setString(idx++, companyStateCode);
            ps.setTimestamp(idx++, startTs);
            ps.setTimestamp(idx++, endTs);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<>();
                    row.put("supply_nature", JdbcUtil.safeGetString(rs, "supply_nature"));
                    row.put("recipient_type", JdbcUtil.safeGetString(rs, "recipient_type"));
                    row.put("nil_value", JdbcUtil.safeGetBigDecimal(rs, "nil_value"));
                    row.put("exempt_value", JdbcUtil.safeGetBigDecimal(rs, "exempt_value"));
                    row.put("non_gst_value", JdbcUtil.safeGetBigDecimal(rs, "non_gst_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-1 EXEMP summary", e);
        }
        return rows;
    }
}
