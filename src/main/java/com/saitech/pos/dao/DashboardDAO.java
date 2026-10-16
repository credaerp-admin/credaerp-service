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
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class DashboardDAO {
    private static final Logger logger = LoggerFactory.getLogger(DashboardDAO.class);

    /**
     * Guards to ensure only one background refresh runs at a time per tenant.
     * Prevents thundering-herd from Stale-While-Revalidate cache hits.
     */
    private static final java.util.concurrent.ConcurrentHashMap<Integer, AtomicBoolean> refreshGuards = new java.util.concurrent.ConcurrentHashMap<>();
    /** Single-flight guard for cold loads; a cache miss must not fan out into N identical DB reads. */
    private static final java.util.concurrent.ConcurrentHashMap<Integer, CompletableFuture<DashboardStats>> coldLoads = new java.util.concurrent.ConcurrentHashMap<>();

    public DashboardStats getDashboardStats() {
        int tenantId = TenantContext.getCurrentTenantId();

        // 1. Return cached value immediately (Stale-While-Revalidate)
        DashboardStats cached = DashboardCache.get(tenantId);
        if (cached != null) {
            triggerAsyncRefresh(tenantId);
            return cached;
        }

        // Writes and MV refreshes deliberately preserve the last snapshot.
        // Serve it immediately while one bounded refresh runs in the
        // background; only a tenant with no recent snapshot does a cold load.
        DashboardStats stale = DashboardCache.getStale(tenantId);
        if (stale != null) {
            triggerAsyncRefresh(tenantId);
            return stale;
        }

        // 2. Cold start — allow only one aggregation per tenant. Dashboard
        // screens can initialize more than once during navigation and a cold
        // miss must not turn into a database connection/query storm.
        CompletableFuture<DashboardStats> load = new CompletableFuture<>();
        CompletableFuture<DashboardStats> existing = coldLoads.putIfAbsent(tenantId, load);
        if (existing != null) {
            try {
                return existing.join();
            } catch (CompletionException e) {
                return new DashboardStats();
            }
        }

        try {
            logger.info("Dashboard cold start: Aggregating stats for tenant {}...", tenantId);
            DashboardStats stats = performAggregation(tenantId);
            load.complete(stats);
            return stats;
        } catch (RuntimeException e) {
            load.completeExceptionally(e);
            throw e;
        } finally {
            coldLoads.remove(tenantId, load);
        }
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
            boolean querySucceeded = fetchMvwStats(conn, tenantId, stats);
            // A successful query with no row is a valid empty-tenant result.
            // Cache it too; otherwise a new/empty tenant causes a cold-load
            // storm on every dashboard refresh.
            if (querySucceeded) {
                DashboardCache.put(tenantId, stats);
            }

        } catch (SQLException e) {
            logger.error("Dashboard aggregation failed for tenant {}", tenantId, e);
            // Keep a bounded stale/empty snapshot so a transient lock or pool
            // failure does not turn every navigation into another cold,
            // synchronous retry. A cache hit still triggers the guarded
            // asynchronous refresh path.
            DashboardCache.putIfAbsent(tenantId, stats);
            // Return whatever partial data was collected
        }

        long duration = System.currentTimeMillis() - startTime;
        if (duration > 500) {
            logger.warn("PERF: Dashboard aggregation took {} ms for tenant {}", duration, tenantId);
        } else {
            logger.debug("Dashboard aggregation completed in {} ms.", duration);
        }

        return stats;
    }

    /**
     * Reads all pre-aggregated stats from the materialized view mvw_dashboard_stats.
     * This is always fast since it reads a single pre-computed row.
     */
    private boolean fetchMvwStats(Connection conn, int tenantId, DashboardStats stats) throws SQLException {
        String mvwSql =
            "SELECT total_items, low_stock_items, total_customers, total_vendors, " +
            "       held_sales_count, held_sales_value, advance_orders_active, advance_orders_ready, " +
            "       monthly_sales_json, payment_modes_json, expired_items, expiring_soon_items, gross_profit, " +
            "       today_sale, today_sale_net, today_purchase, " +
            "       month_sale, month_sale_net, month_purchase " +
            "FROM mvw_dashboard_stats WHERE tenant_id = ?";
 
        try (PreparedStatement ps = conn.prepareStatement(mvwSql)) {
            // Dashboard reads should fail fast under database contention and
            // leave the UI responsive; the next refresh can retry.
            ps.setQueryTimeout(Math.min(5, Math.max(1, com.saitech.pos.util.Constants.DB_STATEMENT_TIMEOUT_MS / 1000)));
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    mapMvwRow(rs, stats);
                    return true;
                } else {
                    // MV refresh is maintenance work and must never run in a
                    // user-facing dashboard read transaction. A maintenance
                    // job/event will populate the row asynchronously.
                    logger.warn("Dashboard MV has no row for tenant {}; returning empty dashboard snapshot", tenantId);
                    return true;
                }
            }
        }
    }

    /**
     * Maps a single ResultSet row from mvw_dashboard_stats into DashboardStats.
     * Centralised to avoid duplication between the primary and fallback read paths.
     */
    private void mapMvwRow(ResultSet rs, DashboardStats stats) throws SQLException {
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
        // today_sale = taxable (ex-GST) — kept for internal profit % logic
        stats.setTodaySale(JdbcUtil.safeGetBigDecimal(rs, "today_sale"));
        // today_sale_net = GST-inclusive — what the pharmacist billed today; shown on card
        stats.setTodaySaleNet(JdbcUtil.safeGetBigDecimal(rs, "today_sale_net"));
        // today_purchase = GST-inclusive — what was paid to vendors today; shown on card
        stats.setTodayPurchase(JdbcUtil.safeGetBigDecimal(rs, "today_purchase"));
        stats.setMonthSale(JdbcUtil.safeGetBigDecimal(rs, "month_sale"));
        stats.setMonthSaleNet(JdbcUtil.safeGetBigDecimal(rs, "month_sale_net"));
        stats.setMonthPurchase(JdbcUtil.safeGetBigDecimal(rs, "month_purchase"));

        String monthlyJson = rs.getString("monthly_sales_json");
        if (monthlyJson != null) stats.setMonthlySales(parseJsonToMap(monthlyJson));

        String paymentJson = rs.getString("payment_modes_json");
        if (paymentJson != null) stats.setPaymentModeSplit(parseJsonToMap(paymentJson));
    }

    public Map<String, BigDecimal> getTopSellingItems(int limit) {
        Map<String, BigDecimal> topItems = new LinkedHashMap<>();
        String sql = "SELECT top_items_json FROM mvw_dashboard_stats WHERE tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dashboardQueryTimeoutSeconds());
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
        // Industry Standard Pharmacy Expiry Valuation:
        // Quantity in item_batch is stored in net base units (e.g. tablets/pieces).
        // Rate (purchase_rate / mrp) is per pack (strip/box).
        // Valuation = (quantity / pack_size) * purchase_rate (fallback to mrp).
        String liveSql = "SELECT COALESCE(SUM(" +
                "    (ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * " +
                "    COALESCE(NULLIF(ib.purchase_rate, 0), NULLIF(i.purchase_rate, 0), ib.mrp, i.mrp, 0)" +
                "), 0) AS risk_value " +
                "FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id " +
                "WHERE ib.tenant_id = ? " +
                "  AND ib.expiry_date <= (CURRENT_DATE + INTERVAL '90 days') " +
                "  AND ib.quantity > 0";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(liveSql)) {
            ps.setQueryTimeout(dashboardQueryTimeoutSeconds());
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, "risk_value");
                }
            }
        } catch (SQLException e) {
            logger.warn("Live expiry risk calculation failed, falling back to MV: {}", e.getMessage());
            String mvSql = "SELECT expiry_risk_value FROM mvw_dashboard_stats WHERE tenant_id = ?";
            try (Connection conn = DatabaseUtil.getConnection();
                 PreparedStatement ps = conn.prepareStatement(mvSql)) {
                ps.setQueryTimeout(dashboardQueryTimeoutSeconds());
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        return JdbcUtil.safeGetBigDecimal(rs, "expiry_risk_value");
                    }
                }
            } catch (SQLException ex) {
                logger.error("Error retrieving expiry value at risk from MV", ex);
            }
        }
        return BigDecimal.ZERO;
    }

    public Map<String, Integer> getDoctorPrescriptionStats() {
        Map<String, Integer> stats = new LinkedHashMap<>();
        String sql = "SELECT doctor_stats_json FROM mvw_dashboard_stats WHERE tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setQueryTimeout(dashboardQueryTimeoutSeconds());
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

    private int dashboardQueryTimeoutSeconds() {
        return Math.min(5, Math.max(1, com.saitech.pos.util.Constants.DB_STATEMENT_TIMEOUT_MS / 1000));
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
