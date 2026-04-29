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

            String summarySql = "WITH date_ranges AS (" +
                    "  SELECT CURRENT_DATE as today_start, CURRENT_DATE + INTERVAL '1 day' as today_end, " +
                    "    DATE_TRUNC('month', CURRENT_DATE) as month_start, DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' as month_end " +
                    "), " +
                    "item_counts AS (" +
                    "  SELECT " +
                    "    COUNT(*) as total_items, " +
                    "    SUM(CASE WHEN current_stock <= reorder_level THEN 1 ELSE 0 END) as low_stock_items " +
                    "  FROM item WHERE is_active = true AND tenant_id = ?" +
                    "), " +
                    "sales_revenue AS (" +
                    "  SELECT " +
                    "    SUM(CASE WHEN si.invoice_date >= dr.today_start THEN si.net_amount ELSE 0 END) as ts_val, " +
                    "    SUM(si.net_amount) as ms_val " +
                    "  FROM date_ranges dr, sales_invoice si " +
                    "  WHERE si.tenant_id = ? AND si.invoice_date >= dr.month_start " +
                    "  AND (si.status IS NULL OR si.status != 'Cancelled')" +
                    "), " +
                    "sales_returns AS (" +
                    "  SELECT " +
                    "    SUM(CASE WHEN sr.return_date >= dr.today_start THEN sr.net_amount ELSE 0 END) as tr_val, " +
                    "    SUM(sr.net_amount) as mr_val " +
                    "  FROM date_ranges dr, sales_return sr " +
                    "  WHERE sr.tenant_id = ? AND sr.return_date >= dr.month_start" +
                    "), " +
                    "purchase_costs AS (" +
                    "  SELECT " +
                    "    SUM(CASE WHEN pi.invoice_date >= dr.today_start THEN pi.net_amount ELSE 0 END) as tp_val, " +
                    "    SUM(pi.net_amount) as mp_val " +
                    "  FROM date_ranges dr, purchase_invoice pi " +
                    "  WHERE pi.tenant_id = ? AND pi.invoice_date >= dr.month_start" +
                    "), " +
                    "purchase_returns AS (" +
                    "  SELECT " +
                    "    SUM(CASE WHEN pr.return_date >= dr.today_start THEN pr.net_amount ELSE 0 END) as tpr_val, " +
                    "    SUM(pr.net_amount) as mpr_val " +
                    "  FROM date_ranges dr, purchase_return pr " +
                    "  WHERE pr.tenant_id = ? AND pr.return_date >= dr.month_start AND COALESCE(pr.financial_impact_applied, false) = true" +
                    "), " +
                    "misc_counts AS (" +
                    "  SELECT " +
                    "    (SELECT COUNT(*) FROM customer WHERE tenant_id = ?) as total_customers, " +
                    "    (SELECT COUNT(*) FROM vendor WHERE is_active = true AND tenant_id = ?) as total_vendors, " +
                    "    (SELECT COUNT(*) FROM held_sale WHERE tenant_id = ?) as held_sales_count, " +
                    "    (SELECT SUM(total_amount) FROM held_sale WHERE tenant_id = ?) as held_sales_value" +
                    ") " +
                    "SELECT " +
                    "  ic.total_items, COALESCE(ic.low_stock_items, 0) as low_stock_items, " +
                    "  (COALESCE(sr.ts_val, 0) - COALESCE(srt.tr_val, 0)) as today_sale, " +
                    "  (COALESCE(pc.tp_val, 0) - COALESCE(prt.tpr_val, 0)) as today_purchase, " +
                    "  (COALESCE(sr.ms_val, 0) - COALESCE(srt.mr_val, 0)) as month_sale, " +
                    "  (COALESCE(pc.mp_val, 0) - COALESCE(prt.mpr_val, 0)) as month_purchase, " +
                    "  mc.total_customers, mc.total_vendors, mc.held_sales_count, COALESCE(mc.held_sales_value, 0) as held_sales_value " +
                    "FROM item_counts ic, sales_revenue sr, sales_returns srt, purchase_costs pc, purchase_returns prt, misc_counts mc";

            try (PreparedStatement ps = conn.prepareStatement(summarySql)) {
                int paramIndex = 1;
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);
                ps.setInt(paramIndex++, tenantId);

                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalItems = rs.getInt("total_items");
                        lowStockItems = rs.getInt("low_stock_items");
                        todaySale = JdbcUtil.safeGetBigDecimal(rs, "today_sale");
                        todayPurchase = JdbcUtil.safeGetBigDecimal(rs, "today_purchase");
                        monthSale = JdbcUtil.safeGetBigDecimal(rs, "month_sale");
                        monthPurchase = JdbcUtil.safeGetBigDecimal(rs, "month_purchase");
                        totalCustomers = rs.getInt("total_customers");
                        totalVendors = rs.getInt("total_vendors");
                        heldSalesCount = rs.getInt("held_sales_count");
                        heldSalesValue = JdbcUtil.safeGetBigDecimal(rs, "held_sales_value");
                    }
                }
            }

            String monthlySql = "SELECT TO_CHAR(month_bucket, 'Mon YY') as month, " +
                    "COALESCE(SUM(amount), 0) as total " +
                    "FROM (" +
                    "  SELECT DATE_TRUNC('month', si.invoice_date) AS month_bucket, si.net_amount AS amount " +
                    "  FROM sales_invoice si " +
                    "  WHERE si.invoice_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '11 months') " +
                    "  AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                    "  UNION ALL " +
                    "  SELECT DATE_TRUNC('month', sr.return_date) AS month_bucket, -sr.net_amount AS amount " +
                    "  FROM sales_return sr " +
                    "  WHERE sr.return_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '11 months') " +
                    "  AND sr.tenant_id = ? " +
                    "  AND EXISTS (SELECT 1 FROM sales_invoice si WHERE si.id = sr.sales_id AND (si.status IS NULL OR si.status != 'Cancelled')) " +
                    ") monthly_net " +
                    "GROUP BY month_bucket " +
                    "ORDER BY month_bucket";
            try (PreparedStatement ps = conn.prepareStatement(monthlySql)) {
                ps.setInt(1, tenantId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        monthlySales.put(JdbcUtil.safeGetString(rs, "month"), JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }
            
            // Ensure all 12 months are present even if they have 0 sales
            Map<String, BigDecimal> fullMonthlySales = new LinkedHashMap<>();
            java.time.LocalDate now = java.time.LocalDate.now();
            java.time.format.DateTimeFormatter monthFormatter = java.time.format.DateTimeFormatter.ofPattern("MMM yy", java.util.Locale.ENGLISH);
            for (int i = 11; i >= 0; i--) {
                String monthLabel = now.minusMonths(i).format(monthFormatter);
                fullMonthlySales.put(monthLabel, monthlySales.getOrDefault(monthLabel, BigDecimal.ZERO));
            }
            monthlySales = fullMonthlySales;

            String paymentSql = "SELECT payment_mode, COALESCE(SUM(amount), 0) as total FROM (" +
                    "SELECT si.payment_mode, si.net_amount AS amount " +
                    "FROM sales_invoice si " +
                    "WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                    "AND NOT EXISTS (SELECT 1 FROM sales_invoice_payment sip WHERE sip.sales_invoice_id = si.id AND sip.tenant_id = si.tenant_id) " +
                    "UNION ALL " +
                    "SELECT sip.payment_mode, sip.amount " +
                    "FROM sales_invoice_payment sip " +
                    "WHERE sip.tenant_id = ? " +
                    "AND EXISTS (SELECT 1 FROM sales_invoice si WHERE si.id = sip.sales_invoice_id " +
                    "  AND si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "  AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "  AND (si.status IS NULL OR si.status != 'Cancelled')) " +
                    ") payment_ledger GROUP BY payment_mode";
            try (PreparedStatement ps = conn.prepareStatement(paymentSql)) {
                ps.setInt(1, tenantId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        paymentSplit.put(JdbcUtil.safeGetString(rs, "payment_mode"), JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }

            String expiryStatsSql = "SELECT " +
                    "COUNT(DISTINCT CASE WHEN ib.expiry_date < CURRENT_DATE AND ib.quantity > 0 THEN ib.item_id END) AS expired_items, " +
                    "COUNT(DISTINCT CASE WHEN ib.expiry_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + INTERVAL '30 days') " +
                    "AND ib.quantity > 0 THEN ib.item_id END) AS expiring_soon_items " +
                    "FROM item_batch ib " +
                    "JOIN item i ON ib.item_id = i.id " +
                    "WHERE i.tenant_id = ? AND ib.tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(expiryStatsSql)) {
                ps.setInt(1, tenantId);
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        expiredItems = rs.getInt("expired_items");
                        expiringSoonItems = rs.getInt("expiring_soon_items");
                    }
                }
            }

            try {
                String profitSql = "WITH monthly_sales AS (" +
                        "  SELECT si.id, si.net_amount, si.status, si.tenant_id, si.invoice_date " +
                        "  FROM sales_invoice si " +
                        "  WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                        "  AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                        "  AND si.tenant_id = ? " +
                        "  AND (si.status IS NULL OR si.status != 'Cancelled')" +
                        "), " +
                        "sales_costs AS (" +
                        "  SELECT ms.tenant_id, " +
                        "    SUM(si_item.net_amount) as total_revenue, " +
                        "    SUM(COALESCE(si_item.purchase_rate, 0) * (si_item.quantity * COALESCE(si_item.unit_ratio, 1) + COALESCE(si_item.loose_quantity, 0))) as total_cost " +
                        "  FROM monthly_sales ms " +
                        "  JOIN sales_item si_item ON ms.id = si_item.sales_id AND ms.tenant_id = si_item.tenant_id " +
                        "  GROUP BY ms.tenant_id" +
                        "), " +
                        "return_costs AS (" +
                        "  SELECT sr.tenant_id, " +
                        "    SUM(sri.net_amount) as total_return_revenue, " +
                        "    SUM(COALESCE(osi.purchase_rate, 0) * (sri.quantity * COALESCE(sri.unit_ratio, 1) + COALESCE(sri.loose_quantity, 0))) as total_return_cost " +
                        "  FROM sales_return sr " +
                        "  JOIN sales_return_item sri ON sr.id = sri.return_id AND sr.tenant_id = sri.tenant_id " +
                        "  LEFT JOIN sales_item osi ON sri.sales_item_id = osi.id AND osi.tenant_id = sri.tenant_id " +
                        "  WHERE sr.return_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                        "  AND sr.return_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                        "  AND sr.tenant_id = ? " +
                        "  AND EXISTS (SELECT 1 FROM sales_invoice si WHERE si.id = sr.sales_id AND (si.status IS NULL OR si.status != 'Cancelled')) " +
                        "  GROUP BY sr.tenant_id" +
                        ") " +
                        "SELECT (COALESCE(sc.total_revenue, 0) - COALESCE(sc.total_cost, 0)) - " +
                        "       (COALESCE(rc.total_return_revenue, 0) - COALESCE(rc.total_return_cost, 0)) as profit " +
                        "FROM (SELECT ?) as t " +
                        "LEFT JOIN sales_costs sc ON true " +
                        "LEFT JOIN return_costs rc ON true";

                try (PreparedStatement ps = conn.prepareStatement(profitSql)) {
                    ps.setInt(1, tenantId);
                    ps.setInt(2, tenantId);
                    ps.setInt(3, tenantId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            grossProfit = JdbcUtil.safeGetBigDecimal(rs, "profit");
                        }
                    }
                }
            } catch (SQLException e) {
                logger.warn("Profit calculation failed. Check schema for purchase_rate/loose_quantity.", e);
            }

            try {
                AdvanceOrderDAO aoDAO = new AdvanceOrderDAO();
                int[] aoStats = aoDAO.getAdvanceOrderStats();
                advanceOrdersActive = aoStats[0];
                advanceOrdersReady = aoStats[1];
            } catch (Exception e) {
                logger.warn("Could not fetch advance order stats for dashboard", e);
            }

        } catch (SQLException e) {
            logger.error("Error retrieving dashboard stats", e);
        }

        return new DashboardStats(
            totalItems, lowStockItems, todaySale, todayPurchase, monthSale, monthPurchase,
            BigDecimal.ZERO, BigDecimal.ZERO, totalCustomers, totalVendors,
            monthlySales, paymentSplit, expiredItems, expiringSoonItems,
            grossProfit, BigDecimal.ZERO, heldSalesCount, heldSalesValue,
            advanceOrdersActive, advanceOrdersReady
        );
    }

    public Map<String, BigDecimal> getTopSellingItems(int limit) {
        Map<String, BigDecimal> topItems = new LinkedHashMap<>();
        // CRITICAL OPTIMIZATION: Use pre-filtered subquery to reduce JOIN size
        // Original query was 821ms due to large result set before GROUP BY
        // Solution: Filter by date in subquery first, then aggregate
        String sql = "WITH recent_sales AS (" +
                     "  SELECT si.item_id, si.quantity " +
                     "  FROM sales_item si " +
                     "  WHERE EXISTS (" +
                     "    SELECT 1 FROM sales_invoice sinv " +
                     "    WHERE sinv.id = si.sales_id " +
                     "    AND sinv.invoice_date >= (CURRENT_DATE - INTERVAL '30 days') " +
                     "    AND sinv.tenant_id = ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled')" +
                     "  )" +
                     ") " +
                     "SELECT i.name, SUM(rs.quantity) as total_qty " +
                     "FROM recent_sales rs " +
                     "JOIN item i ON rs.item_id = i.id AND i.tenant_id = ? " +
                     "GROUP BY i.id, i.name " +
                     "ORDER BY total_qty DESC " +
                     "LIMIT ?";

         try (Connection conn = DatabaseUtil.getConnection();
              PreparedStatement ps = conn.prepareStatement(sql)) {
             int tenantId = TenantContext.getCurrentTenantId();
             ps.setInt(1, tenantId);
             ps.setInt(2, tenantId);
             ps.setInt(3, limit);
             try (ResultSet rs = ps.executeQuery()) {
                 while (rs.next()) {
                     topItems.put(JdbcUtil.safeGetString(rs, "name"), JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                 }
             }
         } catch (SQLException e) {
             logger.error("Error retrieving top selling items", e);
         }
         return topItems;
    }

    public BigDecimal getExpiryValueRisk() {
        String sql = "SELECT SUM(ib.quantity * ib.purchase_rate) as risk_value " +
                     "FROM item_batch ib " +
                     "JOIN item i ON ib.item_id = i.id " +
                     "WHERE ib.expiry_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + INTERVAL '90 days') " +
                     "AND ib.quantity > 0 AND i.tenant_id = ? AND ib.tenant_id = ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return JdbcUtil.safeGetBigDecimal(rs, "risk_value");
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating expiry value at risk", e);
        }
        return BigDecimal.ZERO;
    }

    public Map<String, Integer> getDoctorPrescriptionStats() {
        Map<String, Integer> stats = new LinkedHashMap<>();
        String sql = "SELECT doctor_name, COUNT(*) as count " +
                     "FROM sales_invoice " +
                     "WHERE doctor_name IS NOT NULL AND doctor_name != '' " +
                     "AND invoice_date >= (CURRENT_DATE - INTERVAL '30 days') AND tenant_id = ? " +
                     "AND (status IS NULL OR status != 'Cancelled') " +
                     "GROUP BY doctor_name " +
                     "ORDER BY count DESC LIMIT 5";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    stats.put(rs.getString("doctor_name"), rs.getInt("count"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving doctor prescription stats", e);
        }
        return stats;
    }
}
