package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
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
                     "  t.percentage as gst_rate, " +
                     "  SUM(si.tax_amount) as total_tax, " +
                     "  SUM(si.net_amount - si.tax_amount) as taxable_value, " +
                     "  SUM(si.net_amount) as total_value " +
                     "FROM sales_item si " +
                     "JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                     "JOIN tax t ON si.tax_id = t.id " +
                     "WHERE DATE(sinv.invoice_date) BETWEEN ? AND ? " +
                     "AND sinv.tenant_id = ? AND t.tenant_id = ? " +
                     "GROUP BY t.percentage " +
                     "ORDER BY t.percentage";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setDate(1, Date.valueOf(start));
            ps.setDate(2, Date.valueOf(end));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                Map<String, Object> map = new HashMap<>();
                BigDecimal rate = rs.getBigDecimal("gst_rate");
                map.put("rate", rate);
                map.put("taxable_value", rs.getBigDecimal("taxable_value"));
                map.put("total_tax", rs.getBigDecimal("total_tax"));
                map.put("cgst", rs.getBigDecimal("total_tax").divide(new BigDecimal(2)));
                map.put("sgst", rs.getBigDecimal("total_tax").divide(new BigDecimal(2)));
                map.put("total_value", rs.getBigDecimal("total_value"));
                reports.add(map);
            }
        } catch (SQLException e) {
            logger.error("Error generating GST summary report", e);
        }
        return reports;
    }

    public List<Map<String, Object>> getGSTR1Report(LocalDate start, LocalDate end) {
        List<Map<String, Object>> reports = new ArrayList<>();
        
        // B2B Sales (Detailed by Invoice)
        String b2bSql = "SELECT " +
                        "  sinv.invoice_no, " +
                        "  sinv.invoice_date, " +
                        "  c.gst_no as gstin, " +
                        "  t.percentage as rate, " +
                        "  SUM(si.net_amount - si.tax_amount) as taxable_value, " +
                        "  SUM(si.tax_amount) as total_tax " +
                        "FROM sales_item si " +
                        "JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                        "JOIN customer c ON sinv.customer_id = c.id " +
                        "JOIN tax t ON si.tax_id = t.id " +
                        "WHERE DATE(sinv.invoice_date) BETWEEN ? AND ? " +
                        "  AND c.gst_no IS NOT NULL AND c.gst_no != '' " +
                        "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                        "  AND sinv.tenant_id = ? AND c.tenant_id = ? AND t.tenant_id = ? " +
                        "GROUP BY sinv.invoice_no, sinv.invoice_date, c.gst_no, t.percentage " +
                        "ORDER BY sinv.invoice_date, sinv.invoice_no";

        // B2C Sales (Grouped by Rate)
        String b2cSql = "SELECT " +
                        "  'B2C-Others' as invoice_no, " +
                        "  MIN(sinv.invoice_date) as invoice_date, " +
                        "  'URD' as gstin, " +
                        "  t.percentage as rate, " +
                        "  SUM(si.net_amount - si.tax_amount) as taxable_value, " +
                        "  SUM(si.tax_amount) as total_tax " +
                        "FROM sales_item si " +
                        "JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                        "LEFT JOIN customer c ON sinv.customer_id = c.id " +
                        "JOIN tax t ON si.tax_id = t.id " +
                        "WHERE DATE(sinv.invoice_date) BETWEEN ? AND ? " +
                        "  AND (c.id IS NULL OR c.gst_no IS NULL OR c.gst_no = '') " +
                        "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                        "  AND sinv.tenant_id = ? AND t.tenant_id = ? " +
                        "GROUP BY t.percentage " +
                        "ORDER BY t.percentage";

        try (Connection conn = DatabaseUtil.getConnection()) {
            // Fetch B2B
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
            
            // Fetch B2C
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
        map.put("invoice_no", rs.getString("invoice_no"));
        map.put("invoice_date", rs.getTimestamp("invoice_date").toLocalDateTime());
        map.put("gstin", rs.getString("gstin"));
        map.put("rate", rs.getBigDecimal("rate"));
        
        BigDecimal taxableValue = rs.getBigDecimal("taxable_value");
        BigDecimal totalTax = rs.getBigDecimal("total_tax");
        
        map.put("taxable_value", taxableValue);
        map.put("total_tax", totalTax);
        map.put("cgst", totalTax.divide(new BigDecimal(2), 2, java.math.RoundingMode.HALF_UP));
        map.put("sgst", totalTax.divide(new BigDecimal(2), 2, java.math.RoundingMode.HALF_UP));
        return map;
    }
}
