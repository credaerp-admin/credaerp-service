package com.saitech.pos.dao;

import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.math.BigDecimal;
import java.sql.*;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DashboardDAO {
    private static final Logger logger = LoggerFactory.getLogger(DashboardDAO.class);

    public DashboardStats getDashboardStats() {
        int totalItems = 0;
        int lowStockItems = 0;
        BigDecimal todaySale = BigDecimal.ZERO;
        BigDecimal todayPurchase = BigDecimal.ZERO;
        BigDecimal monthSale = BigDecimal.ZERO;
        BigDecimal monthPurchase = BigDecimal.ZERO;
        int totalCustomers = 0;
        int totalVendors = 0;
        int heldSalesCount = 0;
        BigDecimal heldSalesValue = BigDecimal.ZERO;
        Map<String, BigDecimal> monthlySales = new LinkedHashMap<>();
        Map<String, BigDecimal> paymentSplit = new LinkedHashMap<>();
        int expiredItems = 0;
        int expiringSoonItems = 0;
        BigDecimal grossProfit = BigDecimal.ZERO;
        int advanceOrdersActive = 0;
        int advanceOrdersReady = 0;

        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();

            // Check in-memory cache first (60s TTL) — avoids all DB queries on repeat loads
            com.saitech.pos.model.DashboardStats cached = com.saitech.pos.util.DashboardCache.get(tenantId);
            if (cached != null) {
                return cached;
            }

            // ── QUERY 1: Materialized View ────────────────────────────────────────────────
            // Fetches pre-aggregated historical stats (counts, JSONB blobs).
            // Explicit columns — not SELECT * — to avoid fetching unused columns.
            String mvwSql =
                "SELECT total_items, low_stock_items, total_customers, total_vendors, " +
                "       held_sales_count, held_sales_value, advance_orders_active, advance_orders_ready, " +
                "       monthly_sales_json, payment_modes_json, expired_items, expiring_soon_items, gross_profit " +
                "FROM mvw_dashboard_stats WHERE tenant_id = ?";

            try (PreparedStatement ps = conn.prepareStatement(mvwSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalItems          = rs.getInt("total_items");
                        lowStockItems       = rs.getInt("low_stock_items");
                        totalCustomers      = rs.getInt("total_customers");
                        totalVendors        = rs.getInt("total_vendors");
                        heldSalesCount      = rs.getInt("held_sales_count");
                        heldSalesValue      = JdbcUtil.safeGetBigDecimal(rs, "held_sales_value");
                        advanceOrdersActive = rs.getInt("advance_orders_active");
                        advanceOrdersReady  = rs.getInt("advance_orders_ready");
                        expiredItems        = rs.getInt("expired_items");
                        expiringSoonItems   = rs.getInt("expiring_soon_items");
                        grossProfit         = JdbcUtil.safeGetBigDecimal(rs, "gross_profit");

                        String monthlyJson = rs.getString("monthly_sales_json");
                        if (monthlyJson != null) monthlySales = parseJsonToMap(monthlyJson);

                        String paymentJson = rs.getString("payment_modes_json");
                        if (paymentJson != null) paymentSplit = parseJsonToMap(paymentJson);
                    }
                }
            }

            // ── QUERY 2 (C1 Fix): Single UNION ALL — replaces 4 sequential month-range scans ─
            // Before: 4 queries × ~5s each = 20–47s total on large datasets.
            // After:  1 query, one index seek per branch = ~0.5–1s total.
            //
            // Each UNION ALL branch tags rows with a source label (src).
            // The outer SELECT pivots them into today/month columns using conditional aggregation.
            //
            // Indexes used:
            //   sales_invoice:    idx_sales_invoice_tenant_date_status  (tenant_id, invoice_date DESC, status)
            //   sales_return:     idx_sales_return_tenant_date          (tenant_id, return_date DESC)
            //   purchase_invoice: idx_purchase_invoice_tenant_date      (tenant_id, invoice_date DESC)
            //   purchase_return:  idx_purchase_return_tenant_date       (tenant_id, return_date DESC)
            String realTimeSql =
                "SELECT " +
                "  COALESCE(SUM(CASE WHEN src = 'SALE'     AND dt >= CURRENT_DATE THEN amt END), 0) AS today_sale_gross,    " +
                "  COALESCE(SUM(CASE WHEN src = 'SALE'                            THEN amt END), 0) AS month_sale_gross,    " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_SALE' AND dt >= CURRENT_DATE THEN amt END), 0) AS today_sale_ret,      " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_SALE'                        THEN amt END), 0) AS month_sale_ret,      " +
                "  COALESCE(SUM(CASE WHEN src = 'PURCHASE' AND dt >= CURRENT_DATE THEN amt END), 0) AS today_purchase_gross, " +
                "  COALESCE(SUM(CASE WHEN src = 'PURCHASE'                        THEN amt END), 0) AS month_purchase_gross, " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_PUR'  AND dt >= CURRENT_DATE THEN amt END), 0) AS today_purchase_ret,  " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_PUR'                         THEN amt END), 0) AS month_purchase_ret   " +
                "FROM (                                                                                                      " +
                "  SELECT 'SALE'     AS src, invoice_date AS dt, net_amount AS amt                                          " +
                "    FROM sales_invoice                                                                                      " +
                "    WHERE tenant_id = ? AND invoice_date >= DATE_TRUNC('month', CURRENT_DATE)                              " +
                "      AND COALESCE(status, '') != 'Cancelled'                                                              " +
                "  UNION ALL                                                                                                " +
                "  SELECT 'RET_SALE', return_date, net_amount                                                               " +
                "    FROM sales_return                                                                                       " +
                "    WHERE tenant_id = ? AND return_date >= DATE_TRUNC('month', CURRENT_DATE)                               " +
                "  UNION ALL                                                                                                " +
                "  SELECT 'PURCHASE', invoice_date, net_amount                                                              " +
                "    FROM purchase_invoice                                                                                   " +
                "    WHERE tenant_id = ? AND invoice_date >= DATE_TRUNC('month', CURRENT_DATE)                              " +
                "  UNION ALL                                                                                                " +
                "  SELECT 'RET_PUR',  return_date, net_amount                                                               " +
                "    FROM purchase_return                                                                                    " +
                "    WHERE tenant_id = ? AND return_date >= DATE_TRUNC('month', CURRENT_DATE)                               " +
                "      AND COALESCE(financial_impact_applied, false) = true                                                 " +
                ") combined";

            try (PreparedStatement ps = conn.prepareStatement(realTimeSql)) {
                ps.setInt(1, tenantId); // SALE
                ps.setInt(2, tenantId); // RET_SALE
                ps.setInt(3, tenantId); // PURCHASE
                ps.setInt(4, tenantId); // RET_PUR
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        BigDecimal todaySaleGross     = JdbcUtil.safeGetBigDecimal(rs, "today_sale_gross");
                        BigDecimal monthSaleGross     = JdbcUtil.safeGetBigDecimal(rs, "month_sale_gross");
                        BigDecimal todaySaleRet       = JdbcUtil.safeGetBigDecimal(rs, "today_sale_ret");
                        BigDecimal monthSaleRet       = JdbcUtil.safeGetBigDecimal(rs, "month_sale_ret");
                        BigDecimal todayPurchaseGross = JdbcUtil.safeGetBigDecimal(rs, "today_purchase_gross");
                        BigDecimal monthPurchaseGross = JdbcUtil.safeGetBigDecimal(rs, "month_purchase_gross");
                        BigDecimal todayPurchaseRet   = JdbcUtil.safeGetBigDecimal(rs, "today_purchase_ret");
                        BigDecimal monthPurchaseRet   = JdbcUtil.safeGetBigDecimal(rs, "month_purchase_ret");

                        // Net = Gross - Returns (floor at zero to avoid negative display)
                        todaySale     = todaySaleGross.subtract(todaySaleRet).max(BigDecimal.ZERO);
                        monthSale     = monthSaleGross.subtract(monthSaleRet).max(BigDecimal.ZERO);
                        todayPurchase = todayPurchaseGross.subtract(todayPurchaseRet).max(BigDecimal.ZERO);
                        monthPurchase = monthPurchaseGross.subtract(monthPurchaseRet).max(BigDecimal.ZERO);
                    }
                }
            }

            DashboardStats stats = new DashboardStats(
                totalItems, lowStockItems, todaySale, todayPurchase, monthSale, monthPurchase,
                BigDecimal.ZERO, BigDecimal.ZERO, totalCustomers, totalVendors,
                monthlySales, paymentSplit, expiredItems, expiringSoonItems,
                grossProfit, BigDecimal.ZERO, heldSalesCount, heldSalesValue,
                advanceOrdersActive, advanceOrdersReady
            );

            com.saitech.pos.util.DashboardCache.put(tenantId, stats);
            return stats;

        } catch (SQLException e) {
            logger.error("Error retrieving dashboard stats", e);
        }
        return new DashboardStats();
    }

    public Map<String, BigDecimal> getTopSellingItems(int limit) {
        Map<String, BigDecimal> topItems = new LinkedHashMap<>();
        String sql = "SELECT top_items_json FROM mvw_dashboard_stats WHERE tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String json = rs.getString("top_items_json");
                    if (json != null && !json.equals("{}")) {
                        com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                        Map<String, Object> map = mapper.readValue(json, Map.class);
                        map.entrySet().stream()
                           .sorted((e1, e2) -> new BigDecimal(e2.getValue().toString()).compareTo(new BigDecimal(e1.getValue().toString())))
                           .limit(limit)
                           .forEach(e -> topItems.put(e.getKey(), new BigDecimal(e.getValue().toString())));
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Error retrieving top selling items from MV", e);
        }
        return topItems;
    }

    public BigDecimal getExpiryValueRisk() {
        String sql = "SELECT expiry_risk_value FROM mvw_dashboard_stats WHERE tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, "expiry_risk_value");
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving expiry value at risk from MV", e);
        }
        return BigDecimal.ZERO;
    }

    public Map<String, Integer> getDoctorPrescriptionStats() {
        Map<String, Integer> stats = new LinkedHashMap<>();
        String sql = "SELECT doctor_stats_json FROM mvw_dashboard_stats WHERE tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    String json = rs.getString("doctor_stats_json");
                    if (json != null && !json.equals("{}")) {
                        Map<String, Object> map = parseJsonToRawMap(json);
                        map.entrySet().stream()
                           .sorted((e1, e2) -> Integer.valueOf(e2.getValue().toString()).compareTo(Integer.valueOf(e1.getValue().toString())))
                           .forEach(e -> stats.put(e.getKey(), Integer.valueOf(e.getValue().toString())));
                    }
                }
            }
        } catch (Exception e) {
            logger.error("Error retrieving doctor prescription stats from MV", e);
        }
        return stats;
    }

    private Map<String, BigDecimal> parseJsonToMap(String json) {
        Map<String, BigDecimal> result = new LinkedHashMap<>();
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            Map<String, Object> rawMap = mapper.readValue(json, Map.class);
            for (Map.Entry<String, Object> entry : rawMap.entrySet()) {
                result.put(entry.getKey(), new BigDecimal(entry.getValue().toString()));
            }
        } catch (Exception e) {
            logger.error("Error parsing dashboard JSON trend data", e);
        }
        return result;
    }

    private Map<String, Object> parseJsonToRawMap(String json) {
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            return mapper.readValue(json, Map.class);
        } catch (Exception e) {
            logger.error("Error parsing dashboard JSON raw data", e);
            return Map.of();
        }
    }
}
