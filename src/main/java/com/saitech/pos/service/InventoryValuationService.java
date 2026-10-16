package com.saitech.pos.service;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import com.saitech.pos.dao.ExtendedReportDAO;
import java.time.LocalDate;

public class InventoryValuationService {
    private static final Logger logger = LoggerFactory.getLogger(InventoryValuationService.class);

    public static class ValuationResult {
        private final BigDecimal totalValue;
        private final int totalQuantity;

        public ValuationResult(BigDecimal totalValue, int totalQuantity) {
            this.totalValue = totalValue;
            this.totalQuantity = totalQuantity;
        }

        public BigDecimal getTotalValue() {
            return totalValue;
        }

        public int getTotalQuantity() {
            return totalQuantity;
        }
    }

    /**
     * Calculates the inventory valuation for a specific item based on the current active batches.
     * Uses FIFO by default (summing active batch quantities * purchase rate).
     * Valuation formula: (quantity / effective_pack_size) * purchase_rate
     * so that tablet quantities stored in base units are converted to strip/pack counts first.
     */
    public ValuationResult calculateItemValuation(int itemId) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT SUM(ib.quantity) as total_qty, " +
                     "SUM((ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0)) as total_value " +
                     "FROM item_batch ib " +
                     "JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id " +
                     "WHERE ib.item_id = ? AND ib.tenant_id = ? AND ib.quantity > 0";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    int qty = rs.getInt("total_qty");
                    BigDecimal value = rs.getBigDecimal("total_value");
                    return new ValuationResult(value != null ? value : BigDecimal.ZERO, qty);
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating valuation for item {}", itemId, e);
        }
        return new ValuationResult(BigDecimal.ZERO, 0);
    }

    /**
     * Calculates the total inventory valuation across the entire tenant.
     * Valuation formula: (quantity / effective_pack_size) * purchase_rate
     */
    public BigDecimal calculateTotalInventoryValuation() {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT SUM((ib.quantity::numeric / " + ExtendedReportDAO.EFFECTIVE_PACK_SIZE_SQL + ") * COALESCE(ib.purchase_rate, 0)) as total_value " +
                     "FROM item_batch ib " +
                     "JOIN item i ON ib.item_id = i.id AND ib.tenant_id = i.tenant_id " +
                     "WHERE ib.tenant_id = ? AND ib.quantity > 0";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            
            ps.setInt(1, tenantId);
            
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal value = rs.getBigDecimal("total_value");
                    return value != null ? value.setScale(2, RoundingMode.HALF_UP) : BigDecimal.ZERO;
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating total inventory valuation", e);
        }
        return BigDecimal.ZERO;
    }
}
