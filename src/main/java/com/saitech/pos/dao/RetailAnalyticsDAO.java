package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Date;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/**
 * Phase 7 — DAO for the retail analytics views created in V110 migration.
 *
 * <p>Queries:
 * <ul>
 *   <li>{@code v_wholesale_retail_sales_summary} — daily Wholesale vs Retail channel split</li>
 *   <li>{@code v_seasonal_category_report}        — monthly category sales for season analysis</li>
 *   <li>{@code v_category_stock_snapshot}         — current stock grouped by category</li>
 * </ul>
 *
 * <p>Returns rows as {@code List<List<String>>} to match the
 * {@link com.saitech.pos.service.ReportGenerationService.ReportResult} pattern.
 */
public class RetailAnalyticsDAO {

    private static final Logger logger = LoggerFactory.getLogger(RetailAnalyticsDAO.class);

    // ── Wholesale vs Retail Summary ───────────────────────────────────────

    /**
     * Column order: Sale Date | Channel | Invoices | Gross Revenue | Discount | Net Revenue | Items | Unique Customers
     */
    public List<List<String>> getWholesaleRetailSummary(LocalDate from, LocalDate to) {
        String sql = """
                SELECT
                    sale_date,
                    channel,
                    invoice_count,
                    gross_revenue,
                    total_discount,
                    net_revenue,
                    total_items_sold,
                    unique_customers
                FROM v_wholesale_retail_sales_summary
                WHERE tenant_id = ?
                  AND sale_date BETWEEN ? AND ?
                ORDER BY sale_date DESC, channel
                """;
        List<List<String>> rows = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(from));
            ps.setDate(3, Date.valueOf(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    List<String> row = new ArrayList<>();
                    row.add(rs.getString("sale_date"));
                    row.add(rs.getString("channel"));
                    row.add(safeInt(rs, "invoice_count"));
                    row.add(safeMoney(rs, "gross_revenue"));
                    row.add(safeMoney(rs, "total_discount"));
                    row.add(safeMoney(rs, "net_revenue"));
                    row.add(safeQuantity(rs, "total_items_sold"));
                    row.add(safeInt(rs, "unique_customers"));
                    rows.add(row);
                }
            }
        } catch (Exception e) {
            logger.error("Error querying v_wholesale_retail_sales_summary", e);
        }
        return rows;
    }

    // ── Seasonal Category Report ──────────────────────────────────────────

    /**
     * Column order: Month | Category | Sub-Category | Invoices | Units | Net Revenue | Gross Profit | Margin %
     */
    public List<List<String>> getSeasonalCategoryReport(LocalDate from, LocalDate to) {
        String sql = """
                SELECT
                    month_label,
                    category,
                    sub_category,
                    invoice_count,
                    units_sold,
                    net_revenue,
                    gross_profit,
                    margin_pct
                FROM v_seasonal_category_report
                WHERE tenant_id = ?
                  AND month_start BETWEEN ? AND ?
                ORDER BY sale_year DESC, sale_month DESC, net_revenue DESC
                """;
        List<List<String>> rows = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(from.withDayOfMonth(1)));
            ps.setDate(3, Date.valueOf(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    List<String> row = new ArrayList<>();
                    row.add(rs.getString("month_label"));
                    row.add(rs.getString("category"));
                    row.add(rs.getString("sub_category"));
                    row.add(safeInt(rs, "invoice_count"));
                    row.add(safeQuantity(rs, "units_sold"));
                    row.add(safeMoney(rs, "net_revenue"));
                    row.add(safeMoney(rs, "gross_profit"));
                    row.add(safePct(rs, "margin_pct"));
                    rows.add(row);
                }
            }
        } catch (Exception e) {
            logger.error("Error querying v_seasonal_category_report", e);
        }
        return rows;
    }

    // ── Stock Snapshot by Category ────────────────────────────────────────

    /**
     * Column order: Category | Sub-Category | SKUs | Total Stock | Value at MRP | Value at Cost
     */
    public List<List<String>> getCategoryStockSnapshot() {
        String sql = """
                SELECT
                    category,
                    sub_category,
                    sku_count,
                    total_stock,
                    stock_value_at_mrp,
                    stock_value_at_cost
                FROM v_category_stock_snapshot
                WHERE tenant_id = ?
                ORDER BY stock_value_at_mrp DESC
                """;
        List<List<String>> rows = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    List<String> row = new ArrayList<>();
                    row.add(rs.getString("category"));
                    row.add(rs.getString("sub_category"));
                    row.add(safeInt(rs, "sku_count"));
                    row.add(safeQuantity(rs, "total_stock"));
                    row.add(safeMoney(rs, "stock_value_at_mrp"));
                    row.add(safeMoney(rs, "stock_value_at_cost"));
                    rows.add(row);
                }
            }
        } catch (Exception e) {
            logger.error("Error querying v_category_stock_snapshot", e);
        }
        return rows;
    }

    // ── Delivery Challan Register ─────────────────────────────────────────

    /**
     * Column order: Challan No | Date | Type | Customer | Status | Total Qty | Total Value | Linked Invoice
     */
    public List<List<String>> getDeliveryChallanRegister(LocalDate from, LocalDate to) {
        String sql = """
                SELECT
                    dc.challan_no,
                    dc.challan_date,
                    dc.challan_type,
                    COALESCE(dc.customer_name, 'Walk-in') AS customer_name,
                    dc.status,
                    COALESCE(dc.total_qty, 0)             AS total_qty,
                    COALESCE(dc.total_value, 0)           AS total_value,
                    COALESCE(si.invoice_no, '-')          AS invoice_no
                FROM delivery_challan dc
                LEFT JOIN sales_invoice si
                       ON dc.sale_id = si.id AND dc.tenant_id = si.tenant_id
                WHERE dc.tenant_id = ?
                  AND dc.challan_date BETWEEN ? AND ?
                ORDER BY dc.challan_date DESC, dc.id DESC
                """;
        List<List<String>> rows = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(from));
            ps.setDate(3, Date.valueOf(to));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    List<String> row = new ArrayList<>();
                    row.add(rs.getString("challan_no"));
                    row.add(rs.getString("challan_date"));
                    row.add(rs.getString("challan_type"));
                    row.add(rs.getString("customer_name"));
                    row.add(rs.getString("status"));
                    row.add(safeMoney(rs, "total_qty"));
                    row.add(safeMoney(rs, "total_value"));
                    row.add(rs.getString("invoice_no"));
                    rows.add(row);
                }
            }
        } catch (Exception e) {
            logger.error("Error querying delivery_challan register", e);
        }
        return rows;
    }

    // ── Helpers ───────────────────────────────────────────────────────────

    private static String safeInt(ResultSet rs, String col) {
        try {
            long v = rs.getLong(col);
            return rs.wasNull() ? "0" : String.valueOf(v);
        } catch (Exception e) { return "0"; }
    }

    private static String safeMoney(ResultSet rs, String col) {
        try {
            BigDecimal v = rs.getBigDecimal(col);
            return v == null ? "0.00" : v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString();
        } catch (Exception e) { return "0.00"; }
    }

    private static String safeQuantity(ResultSet rs, String col) {
        try {
            BigDecimal value = rs.getBigDecimal(col);
            return value == null ? "0" : value.stripTrailingZeros().toPlainString();
        } catch (Exception e) { return "0"; }
    }

    private static String safePct(ResultSet rs, String col) {
        try {
            BigDecimal v = rs.getBigDecimal(col);
            return v == null ? "0.00%" : v.setScale(2, java.math.RoundingMode.HALF_UP).toPlainString() + "%";
        } catch (Exception e) { return "0.00%"; }
    }
}
