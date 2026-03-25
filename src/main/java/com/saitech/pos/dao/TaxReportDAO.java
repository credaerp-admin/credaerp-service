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
                     "JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                     "WHERE DATE(sinv.invoice_date) BETWEEN ? AND ? " +
                     "AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "GROUP BY si.tax_percent " +
                     "ORDER BY si.tax_percent";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(start));
            ps.setDate(2, Date.valueOf(end));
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

    public List<Map<String, Object>> getGSTR1Report(LocalDate start, LocalDate end) {
        List<Map<String, Object>> reports = new ArrayList<>();
        
        // Use a subquery to get the true Total Invoice Value (Net Amount) which is already rounded in sales_invoice
        String b2bSql = "SELECT " +
                        "  sinv.invoice_no, " +
                        "  sinv.invoice_date, " +
                        "  sinv.net_amount as total_invoice_value, " +
                        "  c.gst_no as gstin, " +
                        "  si.tax_percent as rate, " +
                        "  COALESCE(SUM(si.taxable_value), 0) as taxable_value, " +
                        "  COALESCE(SUM(si.cgst_amount), 0) as total_cgst, " +
                        "  COALESCE(SUM(si.sgst_amount), 0) as total_sgst, " +
                        "  COALESCE(SUM(si.tax_amount), 0) as total_tax " +
                        "FROM sales_item si " +
                        "JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                        "JOIN customer c ON sinv.customer_id = c.id " +
                        "WHERE DATE(sinv.invoice_date) BETWEEN ? AND ? " +
                        "  AND c.gst_no IS NOT NULL AND c.gst_no != '' " +
                        "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                        "  AND sinv.tenant_id = ? AND si.tenant_id = ? AND c.tenant_id = ? " +
                        "GROUP BY sinv.invoice_no, sinv.invoice_date, sinv.net_amount, c.gst_no, si.tax_percent " +
                        "ORDER BY sinv.invoice_date, sinv.invoice_no";

        String b2cSql = "SELECT " +
                        "  sinv.invoice_no, " +
                        "  sinv.invoice_date, " +
                        "  sinv.net_amount as total_invoice_value, " +
                        "  'B2C' as gstin, " +
                        "  si.tax_percent as rate, " +
                        "  COALESCE(SUM(si.taxable_value), 0) as taxable_value, " +
                        "  COALESCE(SUM(si.cgst_amount), 0) as total_cgst, " +
                        "  COALESCE(SUM(si.sgst_amount), 0) as total_sgst, " +
                        "  COALESCE(SUM(si.tax_amount), 0) as total_tax " +
                        "FROM sales_item si " +
                        "JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                        "LEFT JOIN customer c ON sinv.customer_id = c.id " +
                        "WHERE DATE(sinv.invoice_date) BETWEEN ? AND ? " +
                        "  AND (c.id IS NULL OR c.gst_no IS NULL OR c.gst_no = '') " +
                        "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                        "  AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                        "GROUP BY sinv.invoice_no, sinv.invoice_date, sinv.net_amount, si.tax_percent " +
                        "ORDER BY sinv.invoice_date, sinv.invoice_no";

        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(b2bSql)) {
                ps.setDate(1, Date.valueOf(start));
                ps.setDate(2, Date.valueOf(end));
                ps.setInt(3, TenantContext.getCurrentTenantId());
                ps.setInt(4, TenantContext.getCurrentTenantId());
                ps.setInt(5, TenantContext.getCurrentTenantId());
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    reports.add(mapGstResultSet(rs, "B2B"));
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(b2cSql)) {
                ps.setDate(1, Date.valueOf(start));
                ps.setDate(2, Date.valueOf(end));
                ps.setInt(3, TenantContext.getCurrentTenantId());
                ps.setInt(4, TenantContext.getCurrentTenantId());
                ResultSet rs = ps.executeQuery();
                while (rs.next()) {
                    reports.add(mapGstResultSet(rs, "B2C"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-1 report", e);
        }
        return reports;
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
        map.put("invoice_value", totalInvoiceValue); // Use true total net_amount from sales_invoice
        
        return map;
    }
}
