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
            // Total items and low stock
            String itemSql = "SELECT COUNT(*) as total, SUM(CASE WHEN current_stock <= reorder_level THEN 1 ELSE 0 END) as low_stock " +
                    "FROM item WHERE is_active = true AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(itemSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTotalItems(rs.getInt("total"));
                        stats.setLowStockItems(rs.getInt("low_stock"));
                    }
                }
            }

            // Today's net sale (gross sales minus sales returns for today)
            String todaySaleSql = 
                "SELECT COALESCE(" +
                "  (SELECT SUM(si.net_amount) FROM sales_invoice si" +
                "   WHERE si.invoice_date >= CURRENT_DATE AND si.invoice_date < CURRENT_DATE + INTERVAL '1 day'" +
                "   AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled'))" +
                "-" +
                "  COALESCE((SELECT SUM(sr.net_amount) FROM sales_return sr" +
                "   WHERE sr.return_date >= CURRENT_DATE AND sr.return_date < CURRENT_DATE + INTERVAL '1 day'" +
                "   AND sr.tenant_id = ?), 0)" +
                ", 0) AS total";
            try (PreparedStatement ps = conn.prepareStatement(todaySaleSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTodaySale(JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }

            // Today's purchase
            String todayPurchaseSql = "SELECT COALESCE(SUM(net_amount), 0) as total FROM purchase_invoice " +
                    "WHERE invoice_date >= CURRENT_DATE AND invoice_date < CURRENT_DATE + INTERVAL '1 day' AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(todayPurchaseSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTodayPurchase(JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }

            // Month sale
            String monthSaleSql = "SELECT COALESCE(SUM(net_amount), 0) as total FROM sales_invoice " +
                    "WHERE invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' AND tenant_id = ? " +
                    "AND (status IS NULL OR status != 'Cancelled')";
            try (PreparedStatement ps = conn.prepareStatement(monthSaleSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setMonthSale(JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }

            // Month purchase
            String monthPurchaseSql = "SELECT COALESCE(SUM(net_amount), 0) as total FROM purchase_invoice " +
                    "WHERE invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(monthPurchaseSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setMonthPurchase(JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }

            // Total customers
            String customerSql = "SELECT COUNT(*) as total FROM customer WHERE tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(customerSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTotalCustomers(rs.getInt("total"));
                    }
                }
            }

            // Total active vendors
            String vendorSql = "SELECT COUNT(*) as total FROM vendor WHERE is_active = true AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(vendorSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setTotalVendors(rs.getInt("total"));
                    }
                }
            }

            // Monthly sales chart data
            Map<String, BigDecimal> monthlySales = new LinkedHashMap<>();
            String monthlySql = "SELECT TO_CHAR(DATE_TRUNC('month', invoice_date), 'Mon YY') as month, " +
                    "COALESCE(SUM(net_amount), 0) as total " +
                    "FROM sales_invoice " +
                    "WHERE invoice_date >= (DATE_TRUNC('month', CURRENT_DATE) - INTERVAL '11 months') AND tenant_id = ? " +
                    "AND (status IS NULL OR status != 'Cancelled') " +
                    "GROUP BY DATE_TRUNC('month', invoice_date) " +
                    "ORDER BY DATE_TRUNC('month', invoice_date)";
            try (PreparedStatement ps = conn.prepareStatement(monthlySql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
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
                ps.setInt(1, TenantContext.getCurrentTenantId());
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        paymentSplit.put(JdbcUtil.safeGetString(rs, "payment_mode"), JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
            }
            stats.setPaymentModeSplit(paymentSplit);

            // Expired items
            String expiredSql = "SELECT COUNT(DISTINCT ib.item_id) as total FROM item_batch ib " +
                    "JOIN item i ON ib.item_id = i.id " +
                    "WHERE ib.expiry_date < CURRENT_DATE AND ib.quantity > 0 AND i.tenant_id = ? AND ib.tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(expiredSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setExpiredItems(rs.getInt("total"));
                    }
                }
            }

            // Expiring soon items (next 30 days)
            String expiringSql = "SELECT COUNT(DISTINCT ib.item_id) as total FROM item_batch ib " +
                    "JOIN item i ON ib.item_id = i.id " +
                    "WHERE ib.expiry_date BETWEEN CURRENT_DATE AND (CURRENT_DATE + INTERVAL '30 days') " +
                    "AND ib.quantity > 0 AND i.tenant_id = ? AND ib.tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(expiringSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                ps.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setExpiringSoonItems(rs.getInt("total"));
                    }
                }
            }

            // Gross Profit (This Month): net_amount - (purchase_rate * quantity) per item
            try {
                String profitSql =
                    "SELECT COALESCE(SUM(si_item.net_amount - (COALESCE(si_item.purchase_rate, 0) * " +
                    " (si_item.quantity + COALESCE(si_item.loose_quantity, 0)::numeric / NULLIF(COALESCE(si_item.unit_ratio, 1), 0)))), 0) AS profit " +
                    "FROM sales_invoice si " +
                    "JOIN sales_item si_item ON si.id = si_item.sales_id " +
                    "WHERE si.invoice_date >= DATE_TRUNC('month', CURRENT_DATE) " +
                    "AND si.invoice_date < DATE_TRUNC('month', CURRENT_DATE) + INTERVAL '1 month' " +
                    "AND si.tenant_id = ? AND si_item.tenant_id = ? " +
                    "AND (si.status IS NULL OR si.status != 'Cancelled')";

                try (PreparedStatement ps = conn.prepareStatement(profitSql)) {
                    ps.setInt(1, TenantContext.getCurrentTenantId());
                    ps.setInt(2, TenantContext.getCurrentTenantId());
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

            // Held Sales Stats
            String heldSql = "SELECT COUNT(*) as count, COALESCE(SUM(total_amount), 0) as total " +
                             "FROM held_sale WHERE tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(heldSql)) {
                ps.setInt(1, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        stats.setHeldSalesCount(rs.getInt("count"));
                        stats.setHeldSalesValue(JdbcUtil.safeGetBigDecimal(rs, "total"));
                    }
                }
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
            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                topItems.put(JdbcUtil.safeGetString(rs, "name"), JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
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
