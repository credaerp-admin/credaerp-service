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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class InventoryReportService {
    private static final Logger logger = LoggerFactory.getLogger(InventoryReportService.class);

    public BigDecimal calculateHistoricalValuation(LocalDate targetDate) {
        int tenantId = TenantContext.getCurrentTenantId();
        LocalDateTime targetEndOfDay = targetDate.atTime(23, 59, 59);

        // 1. Find the nearest day_closure_stock_snapshot on or before the target date
        String findSnapshotSql = "SELECT dc.id as closure_id, dc.closed_at, SUM(dcss.total_cost_value) as snapshot_value " +
                                 "FROM day_closure dc " +
                                 "JOIN day_closure_stock_snapshot dcss ON dc.id = dcss.closure_id " +
                                 "WHERE dc.closure_date <= ? AND dc.status = 'CLOSED' AND dc.tenant_id = ? " +
                                 "GROUP BY dc.id, dc.closed_at " +
                                 "ORDER BY dc.closure_date DESC LIMIT 1";

        try (Connection conn = DatabaseUtil.getConnection()) {
            Integer closureId = null;
            LocalDateTime closedAt = null;
            BigDecimal baseValue = BigDecimal.ZERO;

            try (PreparedStatement ps = conn.prepareStatement(findSnapshotSql)) {
                ps.setDate(1, java.sql.Date.valueOf(targetDate));
                ps.setInt(2, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        closureId = rs.getInt("closure_id");
                        closedAt = rs.getTimestamp("closed_at").toLocalDateTime();
                        baseValue = rs.getBigDecimal("snapshot_value");
                        if (baseValue == null) baseValue = BigDecimal.ZERO;
                    }
                }
            }

            // 2. Roll forward from snapshot (or from beginning of time if no snapshot)
            String rollForwardSql;
            if (closureId != null) {
                // We have a snapshot, sum ledger after the snapshot until target end of day
                rollForwardSql = "SELECT SUM(total_value) as delta_value FROM inventory_ledger " +
                                 "WHERE tenant_id = ? AND created_at > ? AND created_at <= ?";
                try (PreparedStatement ps = conn.prepareStatement(rollForwardSql)) {
                    ps.setInt(1, tenantId);
                    ps.setTimestamp(2, Timestamp.valueOf(closedAt));
                    ps.setTimestamp(3, Timestamp.valueOf(targetEndOfDay));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            BigDecimal delta = rs.getBigDecimal("delta_value");
                            if (delta != null) {
                                baseValue = baseValue.add(delta);
                            }
                        }
                    }
                }
            } else {
                // No snapshot exists, calculate purely from ledger from beginning of time
                rollForwardSql = "SELECT SUM(total_value) as delta_value FROM inventory_ledger " +
                                 "WHERE tenant_id = ? AND created_at <= ?";
                try (PreparedStatement ps = conn.prepareStatement(rollForwardSql)) {
                    ps.setInt(1, tenantId);
                    ps.setTimestamp(2, Timestamp.valueOf(targetEndOfDay));
                    try (ResultSet rs = ps.executeQuery()) {
                        if (rs.next()) {
                            BigDecimal delta = rs.getBigDecimal("delta_value");
                            if (delta != null) {
                                baseValue = baseValue.add(delta);
                            }
                        }
                    }
                }
            }

            return baseValue.setScale(2, RoundingMode.HALF_UP);

        } catch (SQLException e) {
            logger.error("Error calculating historical valuation for date {}", targetDate, e);
        }
        return BigDecimal.ZERO;
    }
}
