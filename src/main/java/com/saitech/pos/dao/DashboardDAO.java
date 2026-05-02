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

            // OPTIMIZATION: Check in-memory cache first (60s TTL)
            com.saitech.pos.model.DashboardStats cached = com.saitech.pos.util.DashboardCache.get(tenantId);
            if (cached != null) {
                return cached;
            }

            // 1. Fetch pre-calculated stats from Materialized View (FAST)
            String mvwSql = "SELECT * FROM mvw_dashboard_stats WHERE tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(mvwSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalItems = rs.getInt("total_items");
                        lowStockItems = rs.getInt("low_stock_items");
                        totalCustomers = rs.getInt("total_customers");
                        totalVendors = rs.getInt("total_vendors");
                        heldSalesCount = rs.getInt("held_sales_count");
                        heldSalesValue = JdbcUtil.safeGetBigDecimal(rs, "held_sales_value");
                        advanceOrdersActive = rs.getInt("advance_orders_active");
                        advanceOrdersReady = rs.getInt("advance_orders_ready");

                        // Historical data from JSONB
                        String monthlyJson = rs.getString("monthly_sales_json");
                        if (monthlyJson != null) {
                            monthlySales = parseJsonToMap(monthlyJson);
                        }

                        String paymentJson = rs.getString("payment_modes_json");
                        if (paymentJson != null) {
                            paymentSplit = parseJsonToMap(paymentJson);
                        }

                        expiredItems = rs.getInt("expired_items");
                        expiringSoonItems = rs.getInt("expiring_soon_items");
                        grossProfit = JdbcUtil.safeGetBigDecimal(rs, "gross_profit");
                    }
                }
            }

            // 2. Fetch Real-time Sales (Today & Month) - Uses optimized analytics index
            String salesSql = "SELECT " +
                    "  SUM(CASE WHEN invoice_date >= CURRENT_DATE THEN net_amount ELSE 0 END) as today_gross, " +
                    "  SUM(net_amount) as month_gross " +
                    "FROM sales_invoice " +
                    "WHERE tenant_id = ? AND invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND (status IS NULL OR status != 'Cancelled')";
            
            try (PreparedStatement ps = conn.prepareStatement(salesSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        todaySale = JdbcUtil.safeGetBigDecimal(rs, "today_gross");
                        monthSale = JdbcUtil.safeGetBigDecimal(rs, "month_gross");
                    }
                }
            }

            // 3. Fetch Real-time Returns to get Net Sales
            String returnsSql = "SELECT " +
                    "  SUM(CASE WHEN return_date >= CURRENT_DATE THEN net_amount ELSE 0 END) as today_ret, " +
                    "  SUM(net_amount) as month_ret " +
                    "FROM sales_return " +
                    "WHERE tenant_id = ? AND return_date >= DATE_TRUNC('month', CURRENT_DATE)";
            
            try (PreparedStatement ps = conn.prepareStatement(returnsSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        todaySale = todaySale.subtract(JdbcUtil.safeGetBigDecimal(rs, "today_ret"));
                        monthSale = monthSale.subtract(JdbcUtil.safeGetBigDecimal(rs, "month_ret"));
                    }
                }
            }

            // 4. Fetch Real-time Purchases
            String purchaseSql = "SELECT " +
                    "  SUM(CASE WHEN invoice_date >= CURRENT_DATE THEN net_amount ELSE 0 END) as today_p, " +
                    "  SUM(net_amount) as month_p " +
                    "FROM purchase_invoice " +
                    "WHERE tenant_id = ? AND invoice_date >= DATE_TRUNC('month', CURRENT_DATE)";
            
            try (PreparedStatement ps = conn.prepareStatement(purchaseSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        todayPurchase = JdbcUtil.safeGetBigDecimal(rs, "today_p");
                        monthPurchase = JdbcUtil.safeGetBigDecimal(rs, "month_p");
                    }
                }
            }

            // 5. Fetch Real-time Purchase Returns
            String pReturnSql = "SELECT " +
                    "  SUM(CASE WHEN return_date >= CURRENT_DATE THEN net_amount ELSE 0 END) as today_pr, " +
                    "  SUM(net_amount) as month_pr " +
                    "FROM purchase_return " +
                    "WHERE tenant_id = ? AND return_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND COALESCE(financial_impact_applied, false) = true";

            try (PreparedStatement ps = conn.prepareStatement(pReturnSql)) {
                ps.setInt(1, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        todayPurchase = todayPurchase.subtract(JdbcUtil.safeGetBigDecimal(rs, "today_pr"));
                        monthPurchase = monthPurchase.subtract(JdbcUtil.safeGetBigDecimal(rs, "month_pr"));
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
