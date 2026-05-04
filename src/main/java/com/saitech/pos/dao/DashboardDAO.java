package com.saitech.pos.dao;

import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DashboardDAO {
    private static final Logger logger = LoggerFactory.getLogger(DashboardDAO.class);

    public DashboardStats getDashboardStats() {
        int tenantId = TenantContext.getCurrentTenantId();

        // 1. Check in-memory cache first (with Stale-While-Revalidate)
        com.saitech.pos.model.DashboardStats cached = com.saitech.pos.util.DashboardCache.get(tenantId);
        if (cached != null) {
            // Trigger background refresh if we haven't already
            triggerAsyncRefresh(tenantId);
            return cached;
        }

        logger.info("Dashboard cold start: Aggregating stats for tenant {}...", tenantId);
        return performAggregation(tenantId);
    }

    private void triggerAsyncRefresh(int tenantId) {
        // Use a virtual thread or AppExecutor for background refresh
        com.saitech.pos.util.AppExecutor.execute(() -> {
            logger.debug("Background refreshing dashboard for tenant {}...", tenantId);
            performAggregation(tenantId);
        });
    }

    private DashboardStats performAggregation(int tenantId) {
        long startTime = System.currentTimeMillis();
        // Task 1: Fetch from Materialized View (Historical/Static Stats)
        java.util.concurrent.CompletableFuture<DashboardStats> mvwFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            DashboardStats stats = new DashboardStats();
            String mvwSql =
                "SELECT total_items, low_stock_items, total_customers, total_vendors, " +
                "       held_sales_count, held_sales_value, advance_orders_active, advance_orders_ready, " +
                "       monthly_sales_json, payment_modes_json, expired_items, expiring_soon_items, gross_profit " +
                "FROM mvw_dashboard_stats WHERE tenant_id = ?";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(mvwSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTotalItems(rs.getInt("total_items"));
                        stats.setLowStockItems(rs.getInt("low_stock_items"));
                        stats.setTotalCustomers(rs.getInt("total_customers"));
                        stats.setTotalVendors(rs.getInt("total_vendors"));
                        stats.setHeldSalesCount(rs.getInt("held_sales_count"));
                        stats.setHeldSalesValue(JdbcUtil.safeGetBigDecimal(rs, "held_sales_value"));
                        stats.setAdvanceOrdersActive(rs.getInt("advance_orders_active"));
                        stats.setAdvanceOrdersReady(rs.getInt("advance_orders_ready"));
                        stats.setExpiredItems(rs.getInt("expired_items"));
                        stats.setExpiringSoonItems(rs.getInt("expiring_soon_items"));
                        stats.setGrossProfit(JdbcUtil.safeGetBigDecimal(rs, "gross_profit"));

                        String monthlyJson = rs.getString("monthly_sales_json");
                        if (monthlyJson != null) stats.setMonthlySales(parseJsonToMap(monthlyJson));

                        String paymentJson = rs.getString("payment_modes_json");
                        if (paymentJson != null) stats.setPaymentModeSplit(parseJsonToMap(paymentJson));
                    }
                }
            } catch (SQLException e) {
                logger.error("Error fetching MVW dashboard stats", e);
            }
            return stats;
        }, com.saitech.pos.util.AppExecutor.getExecutorService());

        // Task 2: Fetch Real-time Aggregates (Today/Month Net Sales & Purchases)
        java.util.concurrent.CompletableFuture<Map<String, BigDecimal>> realTimeFuture = java.util.concurrent.CompletableFuture.supplyAsync(() -> {
            Map<String, BigDecimal> results = new java.util.HashMap<>();
            String realTimeSql =
                "WITH today_cutoff AS (SELECT CURRENT_DATE AS d), " +
                "     month_cutoff AS (SELECT DATE_TRUNC('month', CURRENT_DATE) AS d) " +
                "SELECT " +
                "  COALESCE(SUM(CASE WHEN src = 'SALE'     AND dt >= (SELECT d FROM today_cutoff) THEN amt END), 0) AS today_sale, " +
                "  COALESCE(SUM(CASE WHEN src = 'SALE'                            THEN amt END), 0) AS month_sale, " +
                "  COALESCE(SUM(CASE WHEN src = 'PURCHASE' AND dt >= (SELECT d FROM today_cutoff) THEN amt END), 0) AS today_purchase, " +
                "  COALESCE(SUM(CASE WHEN src = 'PURCHASE'                        THEN amt END), 0) AS month_purchase, " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_SALE' AND dt >= (SELECT d FROM today_cutoff) THEN amt END), 0) AS today_ret_sale, " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_SALE'                        THEN amt END), 0) AS month_ret_sale, " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_PUR'  AND dt >= (SELECT d FROM today_cutoff) THEN amt END), 0) AS today_ret_pur, " +
                "  COALESCE(SUM(CASE WHEN src = 'RET_PUR'                         THEN amt END), 0) AS month_ret_pur " +
                "FROM ( " +
                "  SELECT 'SALE'     AS src, invoice_date AS dt, net_amount AS amt FROM sales_invoice " +
                "    WHERE tenant_id = ? AND invoice_date >= (SELECT d FROM month_cutoff) AND COALESCE(status, '') != 'Cancelled' " +
                "  UNION ALL " +
                "  SELECT 'PURCHASE', invoice_date, net_amount FROM purchase_invoice " +
                "    WHERE tenant_id = ? AND invoice_date >= (SELECT d FROM month_cutoff) " +
                "  UNION ALL " +
                "  SELECT 'RET_SALE', return_date, net_amount FROM sales_return " +
                "    WHERE tenant_id = ? AND return_date >= (SELECT d FROM month_cutoff) " +
                "  UNION ALL " +
                "  SELECT 'RET_PUR',  return_date, net_amount FROM purchase_return " +
                "    WHERE tenant_id = ? AND return_date >= (SELECT d FROM month_cutoff) " +
                "      AND COALESCE(financial_impact_applied, false) = true " +
                ") combined";

            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(realTimeSql)) {
                ps.setInt(1, tenantId); ps.setInt(2, tenantId); ps.setInt(3, tenantId); ps.setInt(4, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        BigDecimal todaySale     = JdbcUtil.safeGetBigDecimal(rs, "today_sale");
                        BigDecimal monthSale     = JdbcUtil.safeGetBigDecimal(rs, "month_sale");
                        BigDecimal todayPurchase = JdbcUtil.safeGetBigDecimal(rs, "today_purchase");
                        BigDecimal monthPurchase = JdbcUtil.safeGetBigDecimal(rs, "month_purchase");
                        BigDecimal todayRetSale  = JdbcUtil.safeGetBigDecimal(rs, "today_ret_sale");
                        BigDecimal monthRetSale  = JdbcUtil.safeGetBigDecimal(rs, "month_ret_sale");
                        BigDecimal todayRetPur   = JdbcUtil.safeGetBigDecimal(rs, "today_ret_pur");
                        BigDecimal monthRetPur   = JdbcUtil.safeGetBigDecimal(rs, "month_ret_pur");

                        results.put("todaySale", todaySale.subtract(todayRetSale).max(BigDecimal.ZERO));
                        results.put("monthSale", monthSale.subtract(monthRetSale).max(BigDecimal.ZERO));
                        results.put("todayPurchase", todayPurchase.subtract(todayRetPur).max(BigDecimal.ZERO));
                        results.put("monthPurchase", monthPurchase.subtract(monthRetPur).max(BigDecimal.ZERO));
                    }
                }
            } catch (SQLException e) {
                logger.error("Error fetching real-time dashboard stats", e);
            }
            return results;
        }, com.saitech.pos.util.AppExecutor.getExecutorService());

        try {
            // Wait for both tasks to complete (max 30s timeout)
            DashboardStats stats = mvwFuture.get(30, java.util.concurrent.TimeUnit.SECONDS);
            Map<String, BigDecimal> rtResults = realTimeFuture.get(30, java.util.concurrent.TimeUnit.SECONDS);

            // Merge results
            stats.setTodaySale(rtResults.getOrDefault("todaySale", BigDecimal.ZERO));
            stats.setMonthSale(rtResults.getOrDefault("monthSale", BigDecimal.ZERO));
            stats.setTodayPurchase(rtResults.getOrDefault("todayPurchase", BigDecimal.ZERO));
            stats.setMonthPurchase(rtResults.getOrDefault("monthPurchase", BigDecimal.ZERO));

            long duration = System.currentTimeMillis() - startTime;
            if (duration > 500) {
                logger.warn("PERF: Dashboard aggregation took {} ms for tenant {}", duration, tenantId);
            } else {
                logger.debug("Dashboard aggregation completed in {} ms.", duration);
            }
            
            com.saitech.pos.util.DashboardCache.put(tenantId, stats);
            return stats;

        } catch (Exception e) {
            logger.error("Parallel dashboard aggregation failed for tenant {}", tenantId, e);
            return new DashboardStats();
        }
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
