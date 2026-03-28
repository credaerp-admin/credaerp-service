package com.saitech.pos.dao;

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
    private final HsnMasterDAO hsnMasterDAO = new HsnMasterDAO();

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
            ResultSet rs = ps.executeQuery();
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
        } catch (SQLException e) {
            logger.error("Error generating GST summary report", e);
        }
        return reports;
    }

    public int getGSTR1ReportCount(LocalDate start, LocalDate end) {
        String sql = "SELECT COUNT(*) FROM (" +
                     "  SELECT sinv.invoice_no " +
                     "  FROM sales_item si " +
                     "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "  GROUP BY sinv.invoice_no, sinv.invoice_date, sinv.net_amount, si.tax_percent" +
                     ") AS combined_count";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ResultSet rs = ps.executeQuery();
            if (rs.next()) return rs.getInt(1);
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
        String sql = "SELECT * FROM (" +
                     "  SELECT sinv.invoice_no, sinv.invoice_date, sinv.net_amount as total_invoice_value, " +
                     "    c.gst_no as gstin, si.tax_percent as rate, " +
                     "    SUM(si.taxable_value) as taxable_value, SUM(si.cgst_amount) as total_cgst, " +
                     "    SUM(si.sgst_amount) as total_sgst, SUM(si.tax_amount) as total_tax, 'B2B' as doc_type " +
                     "  FROM sales_item si " +
                     "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "  JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                     "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "    AND c.gst_no IS NOT NULL AND c.gst_no != '' " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ? AND c.tenant_id = ? " +
                     "  GROUP BY sinv.invoice_no, sinv.invoice_date, sinv.net_amount, c.gst_no, si.tax_percent " +
                     "  UNION ALL " +
                     "  SELECT sinv.invoice_no, sinv.invoice_date, sinv.net_amount as total_invoice_value, " +
                     "    'B2C' as gstin, si.tax_percent as rate, " +
                     "    SUM(si.taxable_value) as taxable_value, SUM(si.cgst_amount) as total_cgst, " +
                     "    SUM(si.sgst_amount) as total_sgst, SUM(si.tax_amount) as total_tax, 'B2C' as doc_type " +
                     "  FROM sales_item si " +
                     "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "  LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                     "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "    AND (c.id IS NULL OR c.gst_no IS NULL OR c.gst_no = '') " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "  GROUP BY sinv.invoice_no, sinv.invoice_date, sinv.net_amount, si.tax_percent " +
                     ") AS combined " +
                     "ORDER BY invoice_date DESC, invoice_no DESC " +
                     "LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));

            // B2B params
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setInt(5, tenantId);

            // B2C params
            ps.setTimestamp(6, startTs);
            ps.setTimestamp(7, endTs);
            ps.setInt(8, tenantId);
            ps.setInt(9, tenantId);

            ps.setInt(10, limit);
            ps.setInt(11, offset);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                reports.add(mapGstResultSet(rs, rs.getString("doc_type")));
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-1 report page", e);
        }
        return reports;
    }

    public int getHSNSummaryCount(LocalDate start, LocalDate end) {
        String hsnExpr = "COALESCE(NULLIF(regexp_replace(COALESCE(si.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED')";
        String sql = "SELECT COUNT(*) FROM (" +
                     "  SELECT " + hsnExpr + " " +
                     "  FROM sales_item si " +
                     "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "  GROUP BY " + hsnExpr +
                     ") AS hsn_count";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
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
        String hsnExpr = "COALESCE(NULLIF(regexp_replace(COALESCE(si.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED')";
        String sql = "SELECT " + hsnExpr + " as hsn_code, " +
                     "  COUNT(DISTINCT si.item_id) as item_count, " +
                     "  SUM((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0)) as total_qty, " +
                     "  SUM(si.taxable_value) as total_taxable, " +
                     "  SUM(si.cgst_amount) as total_cgst, " +
                     "  SUM(si.sgst_amount) as total_sgst, " +
                     "  0 as total_igst, " +
                     "  SUM(si.net_amount) as total_value " +
                     "FROM sales_item si " +
                     "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "  AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "GROUP BY " + hsnExpr + " " +
                     "ORDER BY hsn_code ASC " +
                     "LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.setInt(5, limit);
            ps.setInt(6, offset);
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> map = new HashMap<>();
                String rawHsn = JdbcUtil.safeGetString(rs, "hsn_code");
                String normalizedHsn = HsnMasterDAO.normalizeHsnCode(rawHsn);
                String reportHsn = normalizedHsn.isBlank() ? "UNSPECIFIED" : normalizedHsn;
                map.put("hsn", reportHsn);
                map.put("description", resolveHsnDescription(reportHsn, rs.getInt("item_count")));
                map.put("item_count", rs.getInt("item_count"));
                map.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
                map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
                map.put("igst", JdbcUtil.safeGetBigDecimal(rs, "total_igst"));
                map.put("total", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                reports.add(map);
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

    private Map<String, Object> mapGstResultSet(ResultSet rs, String type) throws SQLException {
        Map<String, Object> map = new HashMap<>();
        map.put("type", type);
        map.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
        map.put("invoice_date", JdbcUtil.safeGetLocalDateTime(rs, "invoice_date"));
        map.put("gstin", JdbcUtil.safeGetString(rs, "gstin"));
        map.put("rate", JdbcUtil.safeGetBigDecimal(rs, "rate"));
        
        BigDecimal taxableValue = JdbcUtil.safeGetBigDecimal(rs, "taxable_value");
        BigDecimal totalTax = JdbcUtil.safeGetBigDecimal(rs, "total_tax");
        BigDecimal totalInvoiceValue = JdbcUtil.safeGetBigDecimal(rs, "total_invoice_value");
        
        map.put("taxable_value", taxableValue);
        map.put("total_tax", totalTax);
        map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
        map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
        map.put("total_cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
        map.put("total_sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
        map.put("invoice_value", totalInvoiceValue); // Use true total net_amount from sales_invoice
        map.put("total_invoice_value", totalInvoiceValue);
        
        return map;
    }
}
