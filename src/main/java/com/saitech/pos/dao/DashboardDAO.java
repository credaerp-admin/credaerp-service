package com.saitech.pos.dao;

import com.saitech.pos.model.DashboardStats;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.DashboardCache;
import com.saitech.pos.util.AppExecutor;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DashboardDAO {
    private static final Logger logger = LoggerFactory.getLogger(DashboardDAO.class);

    /**
     * Guards to ensure only one background refresh runs at a time per tenant.
     * Prevents thundering-herd from Stale-While-Revalidate cache hits.
     */
    private static final java.util.concurrent.ConcurrentHashMap<Integer, AtomicBoolean> refreshGuards = new java.util.concurrent.ConcurrentHashMap<>();

    public DashboardStats getDashboardStats() {
        int tenantId = TenantContext.getCurrentTenantId();

        // 1. Return cached value immediately (Stale-While-Revalidate)
        DashboardStats cached = DashboardCache.get(tenantId);
        if (cached != null) {
            triggerAsyncRefresh(tenantId);
            return cached;
        }

        // 2. Cold start — blocking aggregation
        logger.info("Dashboard cold start: Aggregating stats for tenant {}...", tenantId);
        return performAggregation(tenantId);
    }

    /**
     * Fires a single background refresh, guarded by AtomicBoolean to prevent
     * concurrent refresh storms when the cache is hit many times before expiry.
     */
    private void triggerAsyncRefresh(int tenantId) {
        AtomicBoolean guard = refreshGuards.computeIfAbsent(tenantId, k -> new AtomicBoolean(false));
        if (!guard.compareAndSet(false, true)) {
            return; // Another refresh is already in progress for this tenant
        }
        
        // Use the DB-bounded executor to respect the semaphore concurrency limit
        AppExecutor.executeDbTask(() -> {
            try {
                logger.debug("Background refreshing dashboard for tenant {}...", tenantId);
                performAggregation(tenantId);
            } finally {
                guard.set(false);
            }
        });
    }

    /**
     * Performs dashboard aggregation using a SINGLE connection for both the
     * materialized view read and the real-time aggregation.
     *
     * <p>Previous design fired 2 nested CompletableFutures (each consuming a
     * pool connection), causing up to 8 simultaneous connections per dashboard
     * load. This design uses 1 connection, sequentially.</p>
     */
    private DashboardStats performAggregation(int tenantId) {
        long startTime = System.currentTimeMillis();
        DashboardStats stats = new DashboardStats();

        try (Connection conn = DatabaseUtil.getConnection()) {
            // Step 1: Read historical/static stats from materialized view (fast, <100ms)
            fetchMvwStats(conn, tenantId, stats);

            // Step 2: Read today/month real-time aggregates (optimized, indexed queries)
            fetchRealTimeStats(conn, tenantId, stats);

        } catch (SQLException e) {
            logger.error("Dashboard aggregation failed for tenant {}", tenantId, e);
            // Return whatever partial data was collected
        }

        long duration = System.currentTimeMillis() - startTime;
        if (duration > 500) {
            logger.warn("PERF: Dashboard aggregation took {} ms for tenant {}", duration, tenantId);
        } else {
            logger.debug("Dashboard aggregation completed in {} ms.", duration);
        }

        // Only cache if we actually have some data (avoid caching zeros from a failed fetch)
        if (stats.getTotalItems() > 0 || stats.getTodaySale().compareTo(BigDecimal.ZERO) > 0) {
            DashboardCache.put(tenantId, stats);
        }
        return stats;
    }

    /**
     * Reads all pre-aggregated stats from the materialized view mvw_dashboard_stats.
     * This is always fast since it reads a single pre-computed row.
     */
    private void fetchMvwStats(Connection conn, int tenantId, DashboardStats stats) throws SQLException {
        String mvwSql =
            "SELECT total_items, low_stock_items, total_customers, total_vendors, " +
            "       held_sales_count, held_sales_value, advance_orders_active, advance_orders_ready, " +
            "       monthly_sales_json, payment_modes_json, expired_items, expiring_soon_items, gross_profit " +
            "FROM mvw_dashboard_stats WHERE tenant_id = ?";
 
        try (PreparedStatement ps = conn.prepareStatement(mvwSql)) {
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
                } else {
                    // FALLBACK: If MV is empty for this tenant (e.g. fresh install), trigger a synchronous refresh
                    // for the first load to ensure charts are populated.
                    logger.warn("Dashboard MV is empty for tenant {}. Performing urgent synchronous refresh...", tenantId);
                    DatabaseUtil.refreshDashboardMaterializedView(false);
                    
                    // Re-try once
                    try (PreparedStatement ps2 = conn.prepareStatement(mvwSql)) {
                        ps2.setInt(1, tenantId);
                        try (ResultSet rs2 = ps2.executeQuery()) {
                            if (rs2.next()) {
                                stats.setTotalItems(rs2.getInt("total_items"));
                                stats.setLowStockItems(rs2.getInt("low_stock_items"));
                                stats.setTotalCustomers(rs2.getInt("total_customers"));
                                stats.setTotalVendors(rs2.getInt("total_vendors"));
                                stats.setHeldSalesCount(rs2.getInt("held_sales_count"));
                                stats.setHeldSalesValue(JdbcUtil.safeGetBigDecimal(rs2, "held_sales_value"));
                                stats.setAdvanceOrdersActive(rs2.getInt("advance_orders_active"));
                                stats.setAdvanceOrdersReady(rs2.getInt("advance_orders_ready"));
                                stats.setExpiredItems(rs2.getInt("expired_items"));
                                stats.setExpiringSoonItems(rs2.getInt("expiring_soon_items"));
                                stats.setGrossProfit(JdbcUtil.safeGetBigDecimal(rs2, "gross_profit"));
                                
                                String monthlyJson = rs2.getString("monthly_sales_json");
                                if (monthlyJson != null) stats.setMonthlySales(parseJsonToMap(monthlyJson));
                                
                                String paymentJson = rs2.getString("payment_modes_json");
                                if (paymentJson != null) stats.setPaymentModeSplit(parseJsonToMap(paymentJson));
                            }
                        }
                    }
                }
            }
        }
    }

    /**
     * Fetches today's and this month's net sales and purchases using four simple,
     * individually indexed queries.
     *
     * <p>Previous design used a nested CTE with UNION ALL which forced full table
     * scans and materialization of intermediate results (10–42s under load).
     * This design issues 4 simple queries that each hit a covering index
     * directly (&lt;200ms total).</p>
     *
     * <p>Key fix: {@code status IS DISTINCT FROM 'Cancelled'} is sargable
     * (unlike the previous {@code COALESCE(status, '') != 'Cancelled'} which
     * prevented index usage on the status column).</p>
     */
    private void fetchRealTimeStats(Connection conn, int tenantId, DashboardStats stats) throws SQLException {
        // Calculate date boundaries in Java to avoid dynamic database function evaluation & cast issues
        java.time.LocalDate today = java.time.LocalDate.now();
        java.time.LocalDateTime startOfToday = today.atStartOfDay();
        java.time.LocalDateTime startOfMonth = today.withDayOfMonth(1).atStartOfDay();

        // Query 1: Sales (today + month)  — hits idx_sales_invoice_tenant_date_status
        String salesSql =
            "SELECT " +
            "  COALESCE(SUM(CASE WHEN invoice_date >= ? THEN net_amount END), 0) AS today_sale, " +
            "  COALESCE(SUM(net_amount), 0) AS month_sale " +
            "FROM sales_invoice " +
            "WHERE tenant_id = ? " +
            "  AND invoice_date >= ? " +
            "  AND status IS DISTINCT FROM 'Cancelled'";

        BigDecimal todaySale = BigDecimal.ZERO;
        BigDecimal monthSale = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(salesSql)) {
            ps.setTimestamp(1, java.sql.Timestamp.valueOf(startOfToday));
            ps.setInt(2, tenantId);
            ps.setTimestamp(3, java.sql.Timestamp.valueOf(startOfMonth));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    todaySale  = JdbcUtil.safeGetBigDecimal(rs, "today_sale");
                    monthSale  = JdbcUtil.safeGetBigDecimal(rs, "month_sale");
                }
            }
        }

        // Query 2: Purchases (today + month) — hits idx_purchase_invoice_tenant_date
        // purchase_invoice.invoice_date is of type DATE in PostgreSQL
        String purchaseSql =
            "SELECT " +
            "  COALESCE(SUM(CASE WHEN invoice_date >= ? THEN net_amount END), 0) AS today_purchase, " +
            "  COALESCE(SUM(net_amount), 0) AS month_purchase " +
            "FROM purchase_invoice " +
            "WHERE tenant_id = ? " +
            "  AND invoice_date >= ?";

        BigDecimal todayPurchase = BigDecimal.ZERO;
        BigDecimal monthPurchase = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(purchaseSql)) {
            ps.setDate(1, java.sql.Date.valueOf(today));
            ps.setInt(2, tenantId);
            ps.setDate(3, java.sql.Date.valueOf(today.withDayOfMonth(1)));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    todayPurchase  = JdbcUtil.safeGetBigDecimal(rs, "today_purchase");
                    monthPurchase  = JdbcUtil.safeGetBigDecimal(rs, "month_purchase");
                }
            }
        }

        // Query 3: Sales returns (today + month) — hits idx_sales_return_tenant_date
        String sReturnSql =
            "SELECT " +
            "  COALESCE(SUM(CASE WHEN return_date >= ? THEN net_amount END), 0) AS today_ret_sale, " +
            "  COALESCE(SUM(net_amount), 0) AS month_ret_sale " +
            "FROM sales_return " +
            "WHERE tenant_id = ? " +
            "  AND return_date >= ?";

        BigDecimal todayRetSale = BigDecimal.ZERO;
        BigDecimal monthRetSale = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(sReturnSql)) {
            ps.setTimestamp(1, java.sql.Timestamp.valueOf(startOfToday));
            ps.setInt(2, tenantId);
            ps.setTimestamp(3, java.sql.Timestamp.valueOf(startOfMonth));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    todayRetSale  = JdbcUtil.safeGetBigDecimal(rs, "today_ret_sale");
                    monthRetSale  = JdbcUtil.safeGetBigDecimal(rs, "month_ret_sale");
                }
            }
        }

        // Query 4: Purchase returns (today + month) — hits idx_purchase_return_tenant_date
        String pReturnSql =
            "SELECT " +
            "  COALESCE(SUM(CASE WHEN return_date >= ? THEN net_amount END), 0) AS today_ret_pur, " +
            "  COALESCE(SUM(net_amount), 0) AS month_ret_pur " +
            "FROM purchase_return " +
            "WHERE tenant_id = ? " +
            "  AND return_date >= ? " +
            "  AND COALESCE(financial_impact_applied, false) = true";

        BigDecimal todayRetPur = BigDecimal.ZERO;
        BigDecimal monthRetPur = BigDecimal.ZERO;
        try (PreparedStatement ps = conn.prepareStatement(pReturnSql)) {
            ps.setTimestamp(1, java.sql.Timestamp.valueOf(startOfToday));
            ps.setInt(2, tenantId);
            ps.setTimestamp(3, java.sql.Timestamp.valueOf(startOfMonth));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    todayRetPur  = JdbcUtil.safeGetBigDecimal(rs, "today_ret_pur");
                    monthRetPur  = JdbcUtil.safeGetBigDecimal(rs, "month_ret_pur");
                }
            }
        }

        // Compute net values (sales minus returns, clamped to zero)
        stats.setTodaySale(todaySale.subtract(todayRetSale).max(BigDecimal.ZERO));
        stats.setMonthSale(monthSale.subtract(monthRetSale).max(BigDecimal.ZERO));
        stats.setTodayPurchase(todayPurchase.subtract(todayRetPur).max(BigDecimal.ZERO));
        stats.setMonthPurchase(monthPurchase.subtract(monthRetPur).max(BigDecimal.ZERO));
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
