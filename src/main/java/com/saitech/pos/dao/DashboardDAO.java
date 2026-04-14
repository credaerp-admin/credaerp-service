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
        DashboardStats stats = new DashboardStats();

        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();

            String summarySql = "SELECT " +
                    "(SELECT COUNT(*) FROM item WHERE is_active = true AND tenant_id = ?) AS total_items, " +
                    "(SELECT COALESCE(SUM(CASE WHEN current_stock <= reorder_level THEN 1 ELSE 0 END), 0) FROM item WHERE is_active = true AND tenant_id = ?) AS low_stock_items, " +
                    "COALESCE((SELECT SUM(si.net_amount) FROM sales_invoice si " +
                    "  WHERE si.invoice_date >= CURRENT_DATE AND si.invoice_date < CURRENT_DATE + INTERVAL '1 day' " +
                    "  AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled')), 0) - " +
                    "COALESCE((SELECT SUM(sr.net_amount) FROM sales_return sr " +
                    "  JOIN sales_invoice si ON si.id = sr.sales_id AND si.tenant_id = sr.tenant_id " +
                    "  WHERE sr.return_date >= CURRENT_DATE AND sr.return_date < CURRENT_DATE + INTERVAL '1 day' " +
                    "  AND sr.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled')), 0) AS today_sale, " +
                    "COALESCE((SELECT SUM(pi.net_amount) FROM purchase_invoice pi " +
                    "  WHERE pi.invoice_date >= CURRENT_DATE AND pi.invoice_date < CURRENT_DATE + INTERVAL '1 day' " +
                    "  AND pi.tenant_id = ?), 0) - " +
                    "COALESCE((SELECT SUM(pr.net_amount) FROM purchase_return pr " +
                    "  WHERE pr.return_date >= CURRENT_DATE AND pr.return_date < CURRENT_DATE + INTERVAL '1 day' " +
                    "  AND pr.tenant_id = ? AND COALESCE(pr.financial_impact_applied, false) = true), 0) AS today_purchase, " +
                    "COALESCE((SELECT SUM(si.net_amount) FROM sales_invoice si " +
                    "  WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "  AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "  AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled')), 0) - " +
                    "COALESCE((SELECT SUM(sr.net_amount) FROM sales_return sr " +
                    "  JOIN sales_invoice si ON si.id = sr.sales_id AND si.tenant_id = sr.tenant_id " +
                    "  WHERE sr.return_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "  AND sr.return_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "  AND sr.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled')), 0) AS month_sale, " +
                    "COALESCE((SELECT SUM(pi.net_amount) FROM purchase_invoice pi " +
                    "  WHERE pi.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "  AND pi.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "  AND pi.tenant_id = ?), 0) - " +
                    "COALESCE((SELECT SUM(pr.net_amount) FROM purchase_return pr " +
                    "  WHERE pr.return_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "  AND pr.return_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "  AND pr.tenant_id = ? AND COALESCE(pr.financial_impact_applied, false) = true), 0) AS month_purchase, " +
                    "(SELECT COUNT(*) FROM customer WHERE tenant_id = ?) AS total_customers, " +
                    "(SELECT COUNT(*) FROM vendor WHERE is_active = true AND tenant_id = ?) AS total_vendors, " +
                    "(SELECT COUNT(*) FROM held_sale WHERE tenant_id = ?) AS held_sales_count, " +
                    "(SELECT COALESCE(SUM(total_amount), 0) FROM held_sale WHERE tenant_id = ?) AS held_sales_value";
            try (PreparedStatement ps = conn.prepareStatement(summarySql)) {
                for (int index = 1; index <= 14; index++) {
                    ps.setInt(index, tenantId);
                }
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTotalItems(rs.getInt("total_items"));
                        stats.setLowStockItems(rs.getInt("low_stock_items"));
                        stats.setTodaySale(JdbcUtil.safeGetBigDecimal(rs, "today_sale"));
                        stats.setTodayPurchase(JdbcUtil.safeGetBigDecimal(rs, "today_purchase"));
                        stats.setMonthSale(JdbcUtil.safeGetBigDecimal(rs, "month_sale"));
                        stats.setMonthPurchase(JdbcUtil.safeGetBigDecimal(rs, "month_purchase"));
                        stats.setTotalCustomers(rs.getInt("total_customers"));
                        stats.setTotalVendors(rs.getInt("total_vendors"));
                        stats.setHeldSalesCount(rs.getInt("held_sales_count"));
                        stats.setHeldSalesValue(JdbcUtil.safeGetBigDecimal(rs, "held_sales_value"));
                    }
                }
            }

            // Monthly sales chart data
            Map<String, BigDecimal> monthlySales = new LinkedHashMap<>();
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
                    "  JOIN sales_invoice si ON si.id = sr.sales_id AND si.tenant_id = sr.tenant_id " +
                    "  WHERE sr.return_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '11 months') " +
                    "  AND sr.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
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
            stats.setMonthlySales(monthlySales);

            // Payment mode split
            Map<String, BigDecimal> paymentSplit = new LinkedHashMap<>();
            String paymentSql = "SELECT payment_mode, COALESCE(SUM(amount), 0) as total FROM (" +
                    "SELECT sip.payment_mode, sip.amount " +
                    "FROM sales_invoice_payment sip " +
                    "JOIN sales_invoice si ON si.id = sip.sales_invoice_id AND si.tenant_id = sip.tenant_id " +
                    "WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                    "UNION ALL " +
                    "SELECT si.payment_mode, si.net_amount AS amount " +
                    "FROM sales_invoice si " +
                    "WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                    "AND NOT EXISTS (SELECT 1 FROM sales_invoice_payment sip WHERE sip.sales_invoice_id = si.id AND sip.tenant_id = si.tenant_id)" +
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
            stats.setPaymentModeSplit(paymentSplit);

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
                        stats.setExpiredItems(rs.getInt("expired_items"));
                        stats.setExpiringSoonItems(rs.getInt("expiring_soon_items"));
                    }
                }
            }

            // Gross Profit (This Month): net_amount - (purchase_rate * quantity) per item
            try {
                String profitSql =
                    "SELECT " +
                    "COALESCE((SELECT SUM(si_item.net_amount - (COALESCE(si_item.purchase_rate, 0) * " +
                    " (si_item.quantity + COALESCE(si_item.loose_quantity, 0)::numeric / NULLIF(COALESCE(si_item.unit_ratio, 1), 0)))) " +
                    "FROM sales_invoice si " +
                    "JOIN sales_item si_item ON si.id = si_item.sales_id " +
                    "WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "AND si.tenant_id = ? AND si_item.tenant_id = ? " +
                    "AND (si.status IS NULL OR si.status != 'Cancelled')), 0) - " +
                    "COALESCE((SELECT SUM(sri.net_amount - (COALESCE(osi.purchase_rate, 0) * " +
                    " (sri.quantity + COALESCE(sri.loose_quantity, 0)::numeric / NULLIF(COALESCE(sri.unit_ratio, 1), 0)))) " +
                    "FROM sales_return sr " +
                    "JOIN sales_return_item sri ON sr.id = sri.return_id AND sr.tenant_id = sri.tenant_id " +
                    "LEFT JOIN sales_item osi ON sri.sales_item_id = osi.id AND osi.tenant_id = sri.tenant_id " +
                    "JOIN sales_invoice si ON si.id = sr.sales_id AND si.tenant_id = sr.tenant_id " +
                    "WHERE sr.return_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND sr.return_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "AND sr.tenant_id = ? AND sri.tenant_id = ? " +
                    "AND (si.status IS NULL OR si.status != 'Cancelled')), 0) AS profit";

                try (PreparedStatement ps = conn.prepareStatement(profitSql)) {
                    ps.setInt(1, tenantId);
                    ps.setInt(2, tenantId);
                    ps.setInt(3, tenantId);
                    ps.setInt(4, tenantId);
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            stats.setGrossProfit(JdbcUtil.safeGetBigDecimal(rs, "profit"));
                        }
                    }
                }
            } catch (SQLException e) {
                logger.warn("Profit calculation failed. Check schema for purchase_rate/loose_quantity.", e);
                stats.setGrossProfit(BigDecimal.ZERO);
            }

            // Advance Orders stats
            try {
                AdvanceOrderDAO aoDAO = new AdvanceOrderDAO();
                int[] aoStats = aoDAO.getAdvanceOrderStats();
                stats.setAdvanceOrdersActive(aoStats[0]);
                stats.setAdvanceOrdersReady(aoStats[1]);
            } catch (Exception e) {
                logger.warn("Could not fetch advance order stats for dashboard", e);
            }

        } catch (SQLException e) {
            logger.error("Error retrieving dashboard stats", e);
        }

        return stats;
    }

    public Map<String, BigDecimal> getTopSellingItems(int limit) {
        Map<String, BigDecimal> topItems = new LinkedHashMap<>();
        String sql = "SELECT i.name, SUM(si.quantity) as total_qty " +
                     "FROM sales_item si " +
                     "JOIN item i ON si.item_id = i.id " +
                     "JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "WHERE sinv.invoice_date >= (CURRENT_DATE - INTERVAL '30 days') " +
                     "AND sinv.tenant_id = ? AND si.tenant_id = ? AND i.tenant_id = ? " +
                     "AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "GROUP BY i.name " +
                     "ORDER BY total_qty DESC " +
                     "LIMIT ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, limit);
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
