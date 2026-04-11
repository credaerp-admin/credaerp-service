package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public class ExtendedReportDAO {
    private static final Logger logger = LoggerFactory.getLogger(ExtendedReportDAO.class);

    public List<Map<String, Object>> getSalesSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(invoice_date) AS report_date, " +
                "COUNT(*) AS invoice_count, " +
                "SUM(COALESCE(total_amount, 0)) AS gross_amount, " +
                "SUM(COALESCE(discount_amount, 0)) AS discount_amount, " +
                "SUM(COALESCE(taxable_amount, 0)) AS taxable_amount, " +
                "SUM(COALESCE(tax_amount, 0)) AS tax_amount, " +
                "SUM(COALESCE(net_amount, 0)) AS net_amount " +
                "FROM sales_invoice " +
                "WHERE invoice_date BETWEEN ? AND ? " +
                "AND tenant_id = ? " +
                "AND (status IS NULL OR status != 'Cancelled') " +
                "GROUP BY DATE(invoice_date) " +
                "ORDER BY report_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_count", JdbcUtil.safeGetInt(rs, "invoice_count"));
                    row.put("gross_amount", JdbcUtil.safeGetBigDecimal(rs, "gross_amount"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("taxable_amount", JdbcUtil.safeGetBigDecimal(rs, "taxable_amount"));
                    row.put("tax_amount", JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    row.put("net_amount", JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating sales summary report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT invoice_date AS report_date, " +
                "COUNT(*) AS invoice_count, " +
                "SUM(COALESCE(total_amount, 0)) AS gross_amount, " +
                "SUM(COALESCE(discount_amount, 0)) AS discount_amount, " +
                "SUM(COALESCE(total_amount, 0) - COALESCE(discount_amount, 0)) AS taxable_amount, " +
                "SUM(COALESCE(tax_amount, 0)) AS tax_amount, " +
                "SUM(COALESCE(net_amount, 0)) AS net_amount " +
                "FROM purchase_invoice " +
                "WHERE invoice_date BETWEEN ? AND ? " +
                "AND tenant_id = ? " +
                "GROUP BY invoice_date " +
                "ORDER BY report_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setObject(1, startDate);
            ps.setObject(2, endDate);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_count", JdbcUtil.safeGetInt(rs, "invoice_count"));
                    row.put("gross_amount", JdbcUtil.safeGetBigDecimal(rs, "gross_amount"));
                    row.put("discount_amount", JdbcUtil.safeGetBigDecimal(rs, "discount_amount"));
                    row.put("taxable_amount", JdbcUtil.safeGetBigDecimal(rs, "taxable_amount"));
                    row.put("tax_amount", JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    row.put("net_amount", JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating purchase summary report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getItemWisePurchaseSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(NULLIF(TRIM(pi.item_name), ''), i.name) AS item_name, " +
                "COUNT(DISTINCT p.id) AS invoice_count, " +
                "SUM(COALESCE(pi.quantity, 0) + COALESCE(pi.loose_quantity, 0)) AS purchased_qty, " +
                "SUM(COALESCE(pi.free_quantity, 0)) AS free_qty, " +
                "AVG(COALESCE(pi.purchase_rate, 0)) AS avg_rate, " +
                "AVG(COALESCE(pi.tax_percent, 0)) AS avg_tax_percent, " +
                "SUM(COALESCE(pi.net_amount, 0)) AS total_net " +
                "FROM purchase_item pi " +
                "JOIN purchase_invoice p ON pi.purchase_id = p.id AND p.tenant_id = pi.tenant_id " +
                "LEFT JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "WHERE p.invoice_date BETWEEN ? AND ? " +
                "AND pi.tenant_id = ? AND p.tenant_id = ? " +
                "GROUP BY COALESCE(NULLIF(TRIM(pi.item_name), ''), i.name) " +
                "ORDER BY total_net DESC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setObject(1, startDate);
            ps.setObject(2, endDate);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("invoice_count", JdbcUtil.safeGetInt(rs, "invoice_count"));
                    row.put("purchased_qty", JdbcUtil.safeGetBigDecimal(rs, "purchased_qty"));
                    row.put("free_qty", JdbcUtil.safeGetBigDecimal(rs, "free_qty"));
                    row.put("avg_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_rate"));
                    row.put("avg_tax_percent", JdbcUtil.safeGetBigDecimal(rs, "avg_tax_percent"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item wise purchase report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getSalesReturnSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(return_date) AS report_date, " +
                "COUNT(*) AS return_count, " +
                "SUM(COALESCE(total_amount, 0)) AS total_amount, " +
                "SUM(COALESCE(tax_amount, 0)) AS tax_amount, " +
                "SUM(COALESCE(net_amount, 0)) AS net_amount, " +
                "SUM(COALESCE(redeemable_amount, 0)) AS redeemable_amount " +
                "FROM sales_return " +
                "WHERE return_date BETWEEN ? AND ? " +
                "AND tenant_id = ? " +
                "GROUP BY DATE(return_date) " +
                "ORDER BY report_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("return_count", JdbcUtil.safeGetInt(rs, "return_count"));
                    row.put("total_amount", JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                    row.put("tax_amount", JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    row.put("net_amount", JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    row.put("redeemable_amount", JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating sales return summary", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseReturnSummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(return_date) AS report_date, " +
                "COUNT(*) AS return_count, " +
                "SUM(COALESCE(total_amount, 0)) AS total_amount, " +
                "SUM(COALESCE(tax_amount, 0)) AS tax_amount, " +
                "SUM(COALESCE(net_amount, 0)) AS net_amount " +
                "FROM purchase_return " +
                "WHERE return_date BETWEEN ? AND ? " +
                "AND tenant_id = ? " +
                "GROUP BY DATE(return_date) " +
                "ORDER BY report_date DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("return_count", JdbcUtil.safeGetInt(rs, "return_count"));
                    row.put("total_amount", JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                    row.put("tax_amount", JdbcUtil.safeGetBigDecimal(rs, "tax_amount"));
                    row.put("net_amount", JdbcUtil.safeGetBigDecimal(rs, "net_amount"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating purchase return summary", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getItemWiseSalesReturn(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT i.name AS item_name, " +
                "COUNT(DISTINCT sr.id) AS return_count, " +
                "SUM(COALESCE(sri.quantity, 0) + COALESCE(sri.loose_quantity, 0)) AS total_qty, " +
                "AVG(COALESCE(sri.rate, 0)) AS avg_rate, " +
                "SUM(COALESCE(sri.net_amount, 0)) AS total_net " +
                "FROM sales_return_item sri " +
                "JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                "LEFT JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id " +
                "WHERE sr.return_date BETWEEN ? AND ? " +
                "AND sri.tenant_id = ? AND sr.tenant_id = ? " +
                "GROUP BY i.name " +
                "ORDER BY total_net DESC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("return_count", JdbcUtil.safeGetInt(rs, "return_count"));
                    row.put("total_qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    row.put("avg_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_rate"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item wise sales return report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getItemWisePurchaseReturn(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT i.name AS item_name, " +
                "COUNT(DISTINCT pr.id) AS return_count, " +
                "SUM(COALESCE(pri.quantity, 0) + COALESCE(pri.loose_quantity, 0)) AS total_qty, " +
                "AVG(COALESCE(pri.rate, 0)) AS avg_rate, " +
                "SUM(COALESCE(pri.net_amount, 0)) AS total_net " +
                "FROM purchase_return_item pri " +
                "JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "LEFT JOIN item i ON pri.item_id = i.id AND i.tenant_id = pri.tenant_id " +
                "WHERE pr.return_date BETWEEN ? AND ? " +
                "AND pri.tenant_id = ? AND pr.tenant_id = ? " +
                "GROUP BY i.name " +
                "ORDER BY total_net DESC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("return_count", JdbcUtil.safeGetInt(rs, "return_count"));
                    row.put("total_qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    row.put("avg_rate", JdbcUtil.safeGetBigDecimal(rs, "avg_rate"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating item wise purchase return report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getFreeQuantitySummary(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT fq.report_date, fq.invoice_no, fq.vendor_name, fq.item_name, fq.batch_no, " +
                "SUM(fq.purchased_qty) AS purchased_qty, " +
                "SUM(fq.free_qty) AS free_qty " +
                "FROM (" +
                "   SELECT p.invoice_date AS report_date, p.invoice_no, COALESCE(v.name, 'Unknown') AS vendor_name, " +
                "          COALESCE(NULLIF(TRIM(pi.item_name), ''), NULLIF(TRIM(i.name), ''), 'Unknown Item') AS item_name, " +
                "          COALESCE(pi.batch_no, '-') AS batch_no, " +
                "          COALESCE(pi.quantity, 0) + COALESCE(pi.loose_quantity, 0) AS purchased_qty, " +
                "          COALESCE(pi.free_quantity, 0) AS free_qty " +
                "   FROM purchase_item pi " +
                "   JOIN purchase_invoice p ON pi.purchase_id = p.id AND p.tenant_id = pi.tenant_id " +
                "   LEFT JOIN vendor v ON p.vendor_id = v.id AND v.tenant_id = p.tenant_id " +
                "   LEFT JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "   WHERE p.invoice_date BETWEEN ? AND ? " +
                "   AND pi.tenant_id = ? AND p.tenant_id = ? " +
                "   AND COALESCE(pi.free_quantity, 0) > 0 " +
                ") fq " +
                "GROUP BY fq.report_date, fq.invoice_no, fq.vendor_name, fq.item_name, fq.batch_no " +
                "ORDER BY fq.report_date DESC, fq.invoice_no DESC, fq.item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setObject(1, startDate);
            ps.setObject(2, endDate);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("purchased_qty", JdbcUtil.safeGetBigDecimal(rs, "purchased_qty"));
                    row.put("free_qty", JdbcUtil.safeGetBigDecimal(rs, "free_qty"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating free quantity report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getGroupwiseStockValue() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(NULLIF(TRIM(g.name), ''), 'Ungrouped') AS group_name, " +
                "COUNT(i.id) AS item_count, " +
                "SUM(COALESCE(i.current_stock, 0)) AS stock_qty, " +
                "SUM((COALESCE(i.current_stock, 0)::numeric / NULLIF(COALESCE(i.ratio, 1), 0)) * COALESCE(i.purchase_rate, 0)) AS cost_value, " +
                "SUM((COALESCE(i.current_stock, 0)::numeric / NULLIF(COALESCE(i.ratio, 1), 0)) * COALESCE(i.mrp, 0)) AS mrp_value " +
                "FROM item i " +
                "LEFT JOIN item_group g ON i.item_group_id = g.id AND g.tenant_id = i.tenant_id " +
                "WHERE i.tenant_id = ? AND COALESCE(i.current_stock, 0) > 0 " +
                "GROUP BY COALESCE(NULLIF(TRIM(g.name), ''), 'Ungrouped') " +
                "ORDER BY cost_value DESC, group_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("group_name", JdbcUtil.safeGetString(rs, "group_name"));
                    row.put("item_count", JdbcUtil.safeGetInt(rs, "item_count"));
                    row.put("stock_qty", JdbcUtil.safeGetBigDecimal(rs, "stock_qty"));
                    row.put("cost_value", JdbcUtil.safeGetBigDecimal(rs, "cost_value"));
                    row.put("mrp_value", JdbcUtil.safeGetBigDecimal(rs, "mrp_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating groupwise stock value report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getVendorwiseStock() {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(v.name, 'Unassigned Legacy Stock') AS vendor_name, " +
                "COALESCE(i.name, 'Unknown Item') AS item_name, " +
                "COALESCE(ib.batch_no, '-') AS batch_no, " +
                "ib.expiry_date AS expiry_date, " +
                "COALESCE(ib.quantity, 0) AS stock_qty, " +
                "COALESCE(ib.purchase_rate, 0) AS purchase_rate, " +
                "COALESCE(ib.mrp, 0) AS mrp, " +
                "(COALESCE(ib.quantity, 0)::numeric * COALESCE(ib.purchase_rate, 0)) AS cost_value, " +
                "(COALESCE(ib.quantity, 0)::numeric * COALESCE(ib.mrp, 0)) AS mrp_value " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id AND i.tenant_id = ib.tenant_id " +
                "LEFT JOIN vendor v ON ib.vendor_id = v.id AND v.tenant_id = ib.tenant_id " +
                "WHERE ib.tenant_id = ? AND COALESCE(ib.quantity, 0) > 0 " +
                "ORDER BY vendor_name ASC, item_name ASC, ib.expiry_date ASC, batch_no ASC, ib.id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("expiry_date", JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    row.put("stock_qty", JdbcUtil.safeGetBigDecimal(rs, "stock_qty"));
                    row.put("purchase_rate", JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    row.put("mrp", JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    row.put("cost_value", JdbcUtil.safeGetBigDecimal(rs, "cost_value"));
                    row.put("mrp_value", JdbcUtil.safeGetBigDecimal(rs, "mrp_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating vendorwise stock report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getVendorWiseExpiryIssue(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(er.return_date) AS report_date, COALESCE(v.name, 'Unknown') AS vendor_name, " +
                "COALESCE(i.name, 'Unknown Item') AS item_name, COALESCE(ib.batch_no, '-') AS batch_no, " +
                "COALESCE(er.quantity, 0) AS quantity, COALESCE(er.mrp, 0) AS mrp, " +
                "COALESCE(er.total_value, 0) AS total_value, COALESCE(er.credit_note_no, '-') AS credit_note_no " +
                "FROM expiry_return er " +
                "LEFT JOIN vendor v ON er.vendor_id = v.id AND v.tenant_id = er.tenant_id " +
                "LEFT JOIN item i ON er.item_id = i.id AND i.tenant_id = er.tenant_id " +
                "LEFT JOIN item_batch ib ON er.batch_id = ib.id AND ib.tenant_id = er.tenant_id " +
                "WHERE er.return_date BETWEEN ? AND ? " +
                "AND er.tenant_id = ? " +
                "ORDER BY report_date DESC, vendor_name ASC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "quantity"));
                    row.put("mrp", JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    row.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    row.put("credit_note_no", JdbcUtil.safeGetString(rs, "credit_note_no"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating vendor wise expiry issue report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getPurchaseOrderAdjustments(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT COALESCE(s.order_ref, 'Direct') AS order_ref, " +
                "COALESCE(DATE(s.ordered_at), DATE(s.created_at)) AS report_date, " +
                "COALESCE(i.name, 'Unknown Item') AS item_name, " +
                "COALESCE(v.name, 'No Vendor') AS vendor_name, " +
                "COALESCE(s.requested_qty, 0) AS requested_qty, " +
                "COALESCE(s.fulfilled_qty, 0) AS fulfilled_qty, " +
                "GREATEST(COALESCE(s.requested_qty, 0) - COALESCE(s.fulfilled_qty, 0), 0) AS pending_qty, " +
                "COALESCE(s.status, 'Pending') AS status, " +
                "COALESCE(pi.invoice_no, '-') AS purchase_invoice_no " +
                "FROM shortage s " +
                "LEFT JOIN item i ON s.item_id = i.id AND i.tenant_id = s.tenant_id " +
                "LEFT JOIN vendor v ON s.vendor_id = v.id AND v.tenant_id = s.tenant_id " +
                "LEFT JOIN purchase_invoice pi ON s.fulfilled_purchase_invoice_id = pi.id AND pi.tenant_id = s.tenant_id " +
                "WHERE COALESCE(s.ordered_at, s.created_at) BETWEEN ? AND ? " +
                "AND s.tenant_id = ? " +
                "ORDER BY report_date DESC, order_ref DESC, item_name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("order_ref", JdbcUtil.safeGetString(rs, "order_ref"));
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("requested_qty", JdbcUtil.safeGetBigDecimal(rs, "requested_qty"));
                    row.put("fulfilled_qty", JdbcUtil.safeGetBigDecimal(rs, "fulfilled_qty"));
                    row.put("pending_qty", JdbcUtil.safeGetBigDecimal(rs, "pending_qty"));
                    row.put("status", JdbcUtil.safeGetString(rs, "status"));
                    row.put("purchase_invoice_no", JdbcUtil.safeGetString(rs, "purchase_invoice_no"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating purchase order adjustment report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getAdvanceOrderFulfillmentReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT ao.order_no, " +
                "COALESCE(aor.received_at::date, DATE(ao.created_at)) AS report_date, " +
                "COALESCE(NULLIF(TRIM(ao.customer_name), ''), 'Walk-in') AS customer_name, " +
                "COALESCE(NULLIF(TRIM(aoi.item_name), ''), i.name, 'Unknown Item') AS item_name, " +
                "COALESCE(v.name, 'No Vendor') AS vendor_name, " +
                "COALESCE(aoi.quantity, 0) AS ordered_qty, " +
                "COALESCE(aoi.reserved_quantity, 0) AS reserved_qty, " +
                "COALESCE(aor.quantity_received, 0) AS received_qty, " +
                "COALESCE(aor.batch_no, '-') AS batch_no, " +
                "aor.expiry_date, " +
                "COALESCE(pi.invoice_no, '-') AS purchase_invoice_no, " +
                "COALESCE(si.invoice_no, '-') AS sale_invoice_no, " +
                "COALESCE(aoi.item_status, 'PENDING') AS item_status, " +
                "COALESCE(ao.status, 'PENDING') AS order_status, " +
                "COALESCE(ao.advance_amount_paid, 0) AS advance_amount_paid, " +
                "COALESCE(ao.estimated_total_amount, 0) AS estimated_total_amount, " +
                "ao.payment_mode " +
                "FROM advance_order_item aoi " +
                "JOIN advance_order ao ON aoi.advance_order_id = ao.id AND ao.tenant_id = aoi.tenant_id " +
                "LEFT JOIN item i ON aoi.item_id = i.id AND i.tenant_id = aoi.tenant_id " +
                "LEFT JOIN shortage s ON aoi.shortage_id = s.id AND s.tenant_id = aoi.tenant_id " +
                "LEFT JOIN advance_order_item_receipt aor ON aor.advance_order_item_id = aoi.id AND aor.tenant_id = aoi.tenant_id " +
                "LEFT JOIN vendor v ON COALESCE(aor.vendor_id, s.vendor_id) = v.id AND v.tenant_id = aoi.tenant_id " +
                "LEFT JOIN purchase_invoice pi ON aor.purchase_invoice_id = pi.id AND pi.tenant_id = aoi.tenant_id " +
                "LEFT JOIN sales_invoice si ON ao.converted_sale_id = si.id AND si.tenant_id = ao.tenant_id " +
                "WHERE COALESCE(aor.received_at, ao.created_at) BETWEEN ? AND ? " +
                "AND aoi.tenant_id = ? AND ao.tenant_id = ? " +
                "ORDER BY report_date DESC, ao.order_no DESC, item_name ASC, batch_no ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("order_no", JdbcUtil.safeGetString(rs, "order_no"));
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("ordered_qty", JdbcUtil.safeGetBigDecimal(rs, "ordered_qty"));
                    row.put("reserved_qty", JdbcUtil.safeGetBigDecimal(rs, "reserved_qty"));
                    row.put("received_qty", JdbcUtil.safeGetBigDecimal(rs, "received_qty"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    java.sql.Date expiryDate = rs.getDate("expiry_date");
                    row.put("expiry_date", expiryDate != null ? expiryDate.toLocalDate() : null);
                    row.put("purchase_invoice_no", JdbcUtil.safeGetString(rs, "purchase_invoice_no"));
                    row.put("sale_invoice_no", JdbcUtil.safeGetString(rs, "sale_invoice_no"));
                    row.put("item_status", JdbcUtil.safeGetString(rs, "item_status"));
                    row.put("order_status", JdbcUtil.safeGetString(rs, "order_status"));
                    row.put("advance_amount_paid", JdbcUtil.safeGetBigDecimal(rs, "advance_amount_paid"));
                    row.put("estimated_total", JdbcUtil.safeGetBigDecimal(rs, "estimated_total_amount"));
                    row.put("payment_mode", JdbcUtil.safeGetString(rs, "payment_mode"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating advance order fulfillment report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getScheduleHRegister(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT DATE(sinv.invoice_date) AS report_date, sinv.invoice_no, i.name AS item_name, " +
                "COALESCE(si.batch_no, '-') AS batch_no, COALESCE(c.name, 'Walk-in') AS customer_name, " +
                "COALESCE(sinv.doctor_name, '-') AS doctor_name, " +
                "SUM((COALESCE(si.quantity, 0) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0)) AS quantity " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "JOIN drug_schedule ds ON i.drug_schedule_id = ds.id AND ds.tenant_id = i.tenant_id " +
                "LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "AND si.tenant_id = ? AND sinv.tenant_id = ? " +
                "AND ds.name = 'H' " +
                "AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "GROUP BY DATE(sinv.invoice_date), sinv.invoice_no, i.name, si.batch_no, c.name, sinv.doctor_name " +
                "ORDER BY report_date DESC, sinv.invoice_no DESC, i.name ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("report_date", JdbcUtil.safeGetLocalDate(rs, "report_date"));
                    row.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("doctor_name", JdbcUtil.safeGetString(rs, "doctor_name"));
                    row.put("quantity", JdbcUtil.safeGetBigDecimal(rs, "quantity"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating Schedule H register", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getTaxIntegrityReport(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT issue_type, reference_no, issue_date, detail, expected_value, actual_value FROM (" +
                "SELECT 'Invoice Net Mismatch' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  'Header net differs from summed line net' AS detail, " +
                "  SUM(COALESCE(si.net_amount, 0)) AS expected_value, COALESCE(sinv.net_amount, 0) AS actual_value " +
                "FROM sales_invoice sinv " +
                "JOIN sales_item si ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND sinv.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "GROUP BY sinv.id, sinv.invoice_no, DATE(sinv.invoice_date), sinv.net_amount " +
                "HAVING ABS(SUM(COALESCE(si.net_amount, 0)) - COALESCE(sinv.net_amount, 0)) > 1 " +
                "UNION ALL " +
                "SELECT 'Invoice Tax Mismatch' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  'Header tax differs from summed line tax' AS detail, " +
                "  SUM(COALESCE(si.tax_amount, 0)) AS expected_value, COALESCE(sinv.tax_amount, 0) AS actual_value " +
                "FROM sales_invoice sinv " +
                "JOIN sales_item si ON si.sales_id = sinv.id AND si.tenant_id = sinv.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND sinv.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "GROUP BY sinv.id, sinv.invoice_no, DATE(sinv.invoice_date), sinv.tax_amount " +
                "HAVING ABS(SUM(COALESCE(si.tax_amount, 0)) - COALESCE(sinv.tax_amount, 0)) > 1 " +
                "UNION ALL " +
                "SELECT 'Missing HSN' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  COALESCE(i.name, 'Unknown Item') AS detail, " +
                "  NULL::numeric AS expected_value, NULL::numeric AS actual_value " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND si.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "  AND COALESCE(NULLIF(TRIM(si.hsn_code), ''), NULLIF(TRIM(i.hsn_code), '')) IS NULL " +
                "UNION ALL " +
                "SELECT 'Line Tax Mismatch' AS issue_type, sinv.invoice_no AS reference_no, DATE(sinv.invoice_date) AS issue_date, " +
                "  COALESCE(i.name, 'Unknown Item') || ' @ line tax mismatch' AS detail, " +
                "  ROUND((COALESCE(si.taxable_value, 0) * COALESCE(si.tax_percent, 0)) / 100.0, 2) AS expected_value, " +
                "  COALESCE(si.tax_amount, 0) AS actual_value " +
                "FROM sales_item si " +
                "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                "LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                "WHERE sinv.invoice_date BETWEEN ? AND ? " +
                "  AND si.tenant_id = ? " +
                "  AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                "  AND ABS(ROUND((COALESCE(si.taxable_value, 0) * COALESCE(si.tax_percent, 0)) / 100.0, 2) - COALESCE(si.tax_amount, 0)) > 0.50 " +
                ") integrity_issues " +
                "ORDER BY issue_date DESC, reference_no DESC, issue_type ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("issue_type", JdbcUtil.safeGetString(rs, "issue_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("issue_date", JdbcUtil.safeGetLocalDate(rs, "issue_date"));
                    row.put("detail", JdbcUtil.safeGetString(rs, "detail"));
                    row.put("expected_value", JdbcUtil.safeGetBigDecimal(rs, "expected_value"));
                    row.put("actual_value", JdbcUtil.safeGetBigDecimal(rs, "actual_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating tax integrity report", e);
        }
        return rows;
    }

    public List<Map<String, Object>> getStockRegister(LocalDate startDate, LocalDate endDate) {
        Map<String, BigDecimal> openingBalances = loadOpeningStockBalances(startDate.atStartOfDay());
        List<Map<String, Object>> movements = loadStockMovements(startDate.atStartOfDay(), endDate.atTime(23, 59, 59));
        List<Map<String, Object>> rows = new ArrayList<>();

        Map<String, BigDecimal> runningBalances = new HashMap<>(openingBalances);
        List<String> openingKeys = new ArrayList<>(openingBalances.keySet());
        openingKeys.sort(Comparator.naturalOrder());

        for (String key : openingKeys) {
            BigDecimal openingQty = openingBalances.get(key);
            if (openingQty == null || openingQty.compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            String[] keyParts = splitLedgerKey(key);
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("txn_date", startDate.atStartOfDay());
            row.put("item_name", keyParts[0]);
            row.put("batch_no", keyParts[1]);
            row.put("entry_type", "Opening Balance");
            row.put("reference_no", "OPENING");
            row.put("in_qty", BigDecimal.ZERO);
            row.put("out_qty", BigDecimal.ZERO);
            row.put("balance_qty", openingQty);
            rows.add(row);
        }

        for (Map<String, Object> movement : movements) {
            String balanceKey = buildLedgerKey(
                    Objects.toString(movement.get("item_name"), ""),
                    Objects.toString(movement.get("batch_no"), ""));
            BigDecimal changeQty = toBigDecimal(movement.get("quantity_change"));
            BigDecimal currentBalance = runningBalances.getOrDefault(balanceKey, BigDecimal.ZERO).add(changeQty);
            runningBalances.put(balanceKey, currentBalance);

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("txn_date", movement.get("txn_date"));
            row.put("item_name", movement.get("item_name"));
            row.put("batch_no", movement.get("batch_no"));
            row.put("entry_type", movement.get("entry_type"));
            row.put("reference_no", movement.get("reference_no"));
            row.put("in_qty", changeQty.compareTo(BigDecimal.ZERO) > 0 ? changeQty : BigDecimal.ZERO);
            row.put("out_qty", changeQty.compareTo(BigDecimal.ZERO) < 0 ? changeQty.abs() : BigDecimal.ZERO);
            row.put("balance_qty", currentBalance);
            rows.add(row);
        }
        return rows;
    }

    public List<Map<String, Object>> getCustomerLedger(LocalDate startDate, LocalDate endDate) {
        Map<Integer, BigDecimal> openingBalances = loadCustomerOpeningBalances(startDate);
        List<Map<String, Object>> transactions = loadCustomerLedgerTransactions(startDate, endDate);
        return buildRunningLedger(
                openingBalances,
                transactions,
                "customer_id",
                "customer_name",
                "running_balance",
                "Opening Balance",
                startDate.atStartOfDay());
    }

    public List<Map<String, Object>> getVendorLedger(LocalDate startDate, LocalDate endDate) {
        Map<Integer, BigDecimal> openingBalances = loadVendorOpeningBalances(startDate);
        List<Map<String, Object>> transactions = loadVendorLedgerTransactions(startDate, endDate);
        return buildRunningLedger(
                openingBalances,
                transactions,
                "vendor_id",
                "vendor_name",
                "running_balance",
                "Opening Balance",
                startDate.atStartOfDay());
    }

    private Map<String, BigDecimal> loadOpeningStockBalances(LocalDateTime reportStart) {
        Map<String, BigDecimal> openingBalances = new HashMap<>();
        String sql = "SELECT i.name AS item_name, COALESCE(l.batch_no, '-') AS batch_no, " +
                "SUM(COALESCE(l.quantity_change, 0)) AS opening_qty " +
                "FROM inventory_ledger l " +
                "JOIN item i ON l.item_id = i.id AND i.tenant_id = l.tenant_id " +
                "WHERE l.created_at < ? AND l.tenant_id = ? " +
                "GROUP BY i.name, COALESCE(l.batch_no, '-')";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(reportStart));
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String key = buildLedgerKey(
                            JdbcUtil.safeGetString(rs, "item_name"),
                            JdbcUtil.safeGetString(rs, "batch_no"));
                    openingBalances.put(key, JdbcUtil.safeGetBigDecimal(rs, "opening_qty"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading opening stock balances", e);
        }
        return openingBalances;
    }

    private List<Map<String, Object>> loadStockMovements(LocalDateTime start, LocalDateTime end) {
        List<Map<String, Object>> movements = new ArrayList<>();
        String sql = "SELECT l.created_at AS txn_date, i.name AS item_name, COALESCE(l.batch_no, '-') AS batch_no, " +
                "COALESCE(l.transaction_type, 'UNKNOWN') AS entry_type, COALESCE(l.reference_no, '-') AS reference_no, " +
                "COALESCE(l.quantity_change, 0) AS quantity_change " +
                "FROM inventory_ledger l " +
                "JOIN item i ON l.item_id = i.id AND i.tenant_id = l.tenant_id " +
                "WHERE l.created_at BETWEEN ? AND ? " +
                "AND l.tenant_id = ? " +
                "ORDER BY l.created_at ASC, i.name ASC, batch_no ASC, l.id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start));
            ps.setTimestamp(2, Timestamp.valueOf(end));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("txn_date", JdbcUtil.safeGetLocalDateTime(rs, "txn_date"));
                    row.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    row.put("batch_no", JdbcUtil.safeGetString(rs, "batch_no"));
                    row.put("entry_type", JdbcUtil.safeGetString(rs, "entry_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("quantity_change", JdbcUtil.safeGetBigDecimal(rs, "quantity_change"));
                    movements.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading stock register movements", e);
        }
        return movements;
    }

    private Map<Integer, BigDecimal> loadCustomerOpeningBalances(LocalDate startDate) {
        Map<Integer, BigDecimal> balances = new HashMap<>();
        String sql = "SELECT c.id AS customer_id, " +
                "COALESCE((SELECT SUM(si.net_amount) FROM sales_invoice si " +
                "          WHERE si.customer_id = c.id AND si.invoice_date < ? " +
                "            AND (si.status IS NULL OR si.status != 'Cancelled') AND si.tenant_id = c.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(cp.amount) FROM customer_payment cp " +
                "            WHERE cp.customer_id = c.id AND cp.payment_date < ? AND cp.tenant_id = c.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(COALESCE(sr.redeemable_amount, sr.net_amount)) FROM sales_return sr " +
                "            JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                "            WHERE si.customer_id = c.id AND sr.return_date < ? AND sr.tenant_id = c.tenant_id), 0) AS opening_balance " +
                "FROM customer c WHERE c.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Timestamp startTs = Timestamp.valueOf(startDate.atStartOfDay());
            ps.setTimestamp(1, startTs);
            ps.setObject(2, startDate);
            ps.setTimestamp(3, startTs);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    balances.put(JdbcUtil.safeGetInt(rs, "customer_id"), JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading customer opening balances", e);
        }
        return balances;
    }

    private List<Map<String, Object>> loadCustomerLedgerTransactions(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT customer_id, customer_name, txn_date, entry_type, reference_no, debit, credit, sort_order FROM (" +
                "SELECT c.id AS customer_id, c.name AS customer_name, si.invoice_date AS txn_date, " +
                "  'Sale Invoice' AS entry_type, si.invoice_no AS reference_no, " +
                "  COALESCE(si.net_amount, 0) AS debit, 0::numeric AS credit, 1 AS sort_order " +
                "FROM sales_invoice si " +
                "JOIN customer c ON si.customer_id = c.id AND c.tenant_id = si.tenant_id " +
                "WHERE si.invoice_date BETWEEN ? AND ? " +
                "  AND (si.status IS NULL OR si.status != 'Cancelled') " +
                "  AND si.tenant_id = ? " +
                "UNION ALL " +
                "SELECT c.id AS customer_id, c.name AS customer_name, cp.payment_date::timestamp AS txn_date, " +
                "  'Customer Receipt' AS entry_type, COALESCE(cp.receipt_no, CONCAT('CPR-', cp.id)) AS reference_no, " +
                "  0::numeric AS debit, COALESCE(cp.amount, 0) AS credit, 2 AS sort_order " +
                "FROM customer_payment cp " +
                "JOIN customer c ON cp.customer_id = c.id AND c.tenant_id = cp.tenant_id " +
                "WHERE cp.payment_date BETWEEN ? AND ? " +
                "  AND cp.tenant_id = ? " +
                "UNION ALL " +
                "SELECT c.id AS customer_id, c.name AS customer_name, sr.return_date AS txn_date, " +
                "  'Sales Return Credit' AS entry_type, sr.return_no AS reference_no, " +
                "  0::numeric AS debit, COALESCE(sr.redeemable_amount, sr.net_amount, 0) AS credit, 3 AS sort_order " +
                "FROM sales_return sr " +
                "JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                "JOIN customer c ON si.customer_id = c.id AND c.tenant_id = sr.tenant_id " +
                "WHERE sr.return_date BETWEEN ? AND ? " +
                "  AND sr.tenant_id = ? " +
                ") ledger_txn ORDER BY customer_name ASC, txn_date ASC, sort_order ASC, reference_no ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("customer_id", JdbcUtil.safeGetInt(rs, "customer_id"));
                    row.put("customer_name", JdbcUtil.safeGetString(rs, "customer_name"));
                    row.put("txn_date", JdbcUtil.safeGetLocalDateTime(rs, "txn_date"));
                    row.put("entry_type", JdbcUtil.safeGetString(rs, "entry_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("debit", JdbcUtil.safeGetBigDecimal(rs, "debit"));
                    row.put("credit", JdbcUtil.safeGetBigDecimal(rs, "credit"));
                    row.put("sort_order", JdbcUtil.safeGetInt(rs, "sort_order"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading customer ledger transactions", e);
        }
        return rows;
    }

    private Map<Integer, BigDecimal> loadVendorOpeningBalances(LocalDate startDate) {
        Map<Integer, BigDecimal> balances = new HashMap<>();
        String sql = "SELECT v.id AS vendor_id, COALESCE(v.opening_balance, 0) " +
                "+ COALESCE((SELECT SUM(pi.net_amount) FROM purchase_invoice pi " +
                "            WHERE pi.vendor_id = v.id AND pi.invoice_date < ? AND pi.tenant_id = v.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(vp.amount) FROM vendor_payment vp " +
                "            WHERE vp.vendor_id = v.id AND vp.payment_date < ? AND vp.tenant_id = v.tenant_id), 0) " +
                "- COALESCE((SELECT SUM(pr.net_amount) FROM purchase_return pr " +
                "            WHERE pr.vendor_id = v.id AND pr.return_date < ? AND pr.tenant_id = v.tenant_id), 0) AS opening_balance " +
                "FROM vendor v WHERE v.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Timestamp startTs = Timestamp.valueOf(startDate.atStartOfDay());
            ps.setObject(1, startDate);
            ps.setObject(2, startDate);
            ps.setTimestamp(3, startTs);
            ps.setInt(4, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    balances.put(JdbcUtil.safeGetInt(rs, "vendor_id"), JdbcUtil.safeGetBigDecimal(rs, "opening_balance"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading vendor opening balances", e);
        }
        return balances;
    }

    private List<Map<String, Object>> loadVendorLedgerTransactions(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> rows = new ArrayList<>();
        String sql = "SELECT vendor_id, vendor_name, txn_date, entry_type, reference_no, debit, credit, sort_order FROM (" +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, pi.invoice_date::timestamp AS txn_date, " +
                "  'Purchase Invoice' AS entry_type, pi.invoice_no AS reference_no, " +
                "  COALESCE(pi.net_amount, 0) AS debit, 0::numeric AS credit, 1 AS sort_order " +
                "FROM purchase_invoice pi " +
                "JOIN vendor v ON pi.vendor_id = v.id AND v.tenant_id = pi.tenant_id " +
                "WHERE pi.invoice_date BETWEEN ? AND ? " +
                "  AND pi.tenant_id = ? " +
                "UNION ALL " +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, vp.payment_date::timestamp AS txn_date, " +
                "  'Vendor Payment' AS entry_type, COALESCE(pi.invoice_no, CONCAT('VP-', vp.id)) AS reference_no, " +
                "  0::numeric AS debit, COALESCE(vp.amount, 0) AS credit, 2 AS sort_order " +
                "FROM vendor_payment vp " +
                "JOIN vendor v ON vp.vendor_id = v.id AND v.tenant_id = vp.tenant_id " +
                "LEFT JOIN purchase_invoice pi ON vp.purchase_invoice_id = pi.id AND pi.tenant_id = vp.tenant_id " +
                "WHERE vp.payment_date BETWEEN ? AND ? " +
                "  AND vp.tenant_id = ? " +
                "UNION ALL " +
                "SELECT v.id AS vendor_id, v.name AS vendor_name, pr.return_date AS txn_date, " +
                "  'Purchase Return' AS entry_type, pr.return_no AS reference_no, " +
                "  0::numeric AS debit, COALESCE(pr.net_amount, 0) AS credit, 3 AS sort_order " +
                "FROM purchase_return pr " +
                "JOIN vendor v ON pr.vendor_id = v.id AND v.tenant_id = pr.tenant_id " +
                "WHERE pr.return_date BETWEEN ? AND ? " +
                "  AND pr.tenant_id = ? " +
                ") ledger_txn ORDER BY vendor_name ASC, txn_date ASC, sort_order ASC, reference_no ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setObject(idx++, startDate);
            ps.setObject(idx++, endDate);
            ps.setInt(idx++, tenantId);
            ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(23, 59, 59)));
            ps.setInt(idx++, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("vendor_id", JdbcUtil.safeGetInt(rs, "vendor_id"));
                    row.put("vendor_name", JdbcUtil.safeGetString(rs, "vendor_name"));
                    row.put("txn_date", JdbcUtil.safeGetLocalDateTime(rs, "txn_date"));
                    row.put("entry_type", JdbcUtil.safeGetString(rs, "entry_type"));
                    row.put("reference_no", JdbcUtil.safeGetString(rs, "reference_no"));
                    row.put("debit", JdbcUtil.safeGetBigDecimal(rs, "debit"));
                    row.put("credit", JdbcUtil.safeGetBigDecimal(rs, "credit"));
                    row.put("sort_order", JdbcUtil.safeGetInt(rs, "sort_order"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading vendor ledger transactions", e);
        }
        return rows;
    }

    private List<Map<String, Object>> buildRunningLedger(Map<Integer, BigDecimal> openingBalances,
                                                         List<Map<String, Object>> transactions,
                                                         String idKey,
                                                         String nameKey,
                                                         String balanceKey,
                                                         String openingLabel,
                                                         LocalDateTime openingTimestamp) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Map<Integer, BigDecimal> runningBalances = new HashMap<>(openingBalances);
        Map<Integer, Boolean> openingAdded = new HashMap<>();

        for (Map<String, Object> txn : transactions) {
            int entityId = ((Number) txn.get(idKey)).intValue();
            BigDecimal openingBalance = runningBalances.getOrDefault(entityId, BigDecimal.ZERO);
            if (!openingAdded.getOrDefault(entityId, false) && openingBalance.compareTo(BigDecimal.ZERO) != 0) {
                rows.add(buildOpeningLedgerRow(nameKey, txn.get(nameKey), balanceKey, openingBalance, openingLabel, openingTimestamp));
                openingAdded.put(entityId, true);
            }
            BigDecimal debit = toBigDecimal(txn.get("debit"));
            BigDecimal credit = toBigDecimal(txn.get("credit"));
            BigDecimal balance = openingBalance.add(debit).subtract(credit);
            runningBalances.put(entityId, balance);
            txn.put(balanceKey, balance);
            rows.add(txn);
        }

        for (Map.Entry<Integer, BigDecimal> entry : runningBalances.entrySet()) {
            if (openingAdded.getOrDefault(entry.getKey(), false) || entry.getValue().compareTo(BigDecimal.ZERO) == 0) {
                continue;
            }
            String entityName = resolveEntityName(transactions, idKey, nameKey, entry.getKey());
            if (entityName == null || entityName.isBlank()) {
                continue;
            }
            rows.add(buildOpeningLedgerRow(nameKey, entityName, balanceKey, entry.getValue(), openingLabel, openingTimestamp));
        }

        rows.sort(Comparator
                .comparing((Map<String, Object> row) -> Objects.toString(row.get(nameKey), ""))
                .thenComparing(row -> (LocalDateTime) row.get("txn_date"))
                .thenComparing(row -> Objects.toString(row.get("entry_type"), ""))
                .thenComparing(row -> Objects.toString(row.get("reference_no"), "")));
        return rows;
    }

    private Map<String, Object> buildOpeningLedgerRow(String nameKey,
                                                      Object entityName,
                                                      String balanceKey,
                                                      BigDecimal balance,
                                                      String openingLabel,
                                                      LocalDateTime openingTimestamp) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(nameKey, entityName);
        row.put("txn_date", openingTimestamp);
        row.put("entry_type", openingLabel);
        row.put("reference_no", "OPENING");
        row.put("debit", BigDecimal.ZERO);
        row.put("credit", BigDecimal.ZERO);
        row.put(balanceKey, balance);
        return row;
    }

    private String resolveEntityName(List<Map<String, Object>> transactions, String idKey, String nameKey, int entityId) {
        for (Map<String, Object> txn : transactions) {
            if (((Number) txn.get(idKey)).intValue() == entityId) {
                return Objects.toString(txn.get(nameKey), "");
            }
        }
        return "";
    }

    private String buildLedgerKey(String itemName, String batchNo) {
        return itemName + "||" + batchNo;
    }

    private String[] splitLedgerKey(String key) {
        String[] parts = key.split("\\|\\|", 2);
        if (parts.length == 2) {
            return parts;
        }
        return new String[]{key, "-"};
    }

    private BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal) {
            return (BigDecimal) value;
        }
        if (value instanceof Number) {
            return BigDecimal.valueOf(((Number) value).doubleValue()).setScale(2, RoundingMode.HALF_UP);
        }
        if (value == null) {
            return BigDecimal.ZERO;
        }
        try {
            return new BigDecimal(value.toString());
        } catch (NumberFormatException e) {
            return BigDecimal.ZERO;
        }
    }
}
