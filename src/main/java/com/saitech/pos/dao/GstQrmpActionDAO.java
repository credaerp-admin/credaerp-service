package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * QRMP action ledger for real-world portal traceability.
 *
 * <p>Local generation of IFF/PMT-06 workpapers is not proof that the taxpayer
 * completed the action on the GST portal. This DAO records the taxpayer's
 * portal action evidence: ARN for IFF, CPIN/CIN/challan reference for PMT-06,
 * portal expected/target amount, actual paid challan amount, and explicit skip/no-payment
 * decisions.</p>
 */
public class GstQrmpActionDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstQrmpActionDAO.class);

    public void upsertAction(String gstin, String quarterPeriod, String actionMonth, String actionType,
                             String status, String method, BigDecimal calculatedAmount,
                             BigDecimal paidAmount, String referenceNo, LocalDate actionDate, String notes) {
        upsertAction(gstin, quarterPeriod, actionMonth, actionType, status, method,
                calculatedAmount, null, paidAmount, referenceNo, actionDate, notes);
    }

    public void upsertAction(String gstin, String quarterPeriod, String actionMonth, String actionType,
                             String status, String method, BigDecimal calculatedAmount,
                             BigDecimal portalAmount, BigDecimal paidAmount,
                             String referenceNo, LocalDate actionDate, String notes) {
        BigDecimal variance = null;
        if (paidAmount != null && calculatedAmount != null) {
            variance = paidAmount.subtract(calculatedAmount);
        }
        BigDecimal portalVariance = null;
        if (paidAmount != null && portalAmount != null) {
            portalVariance = paidAmount.subtract(portalAmount);
        }

        String sql = """
                INSERT INTO gst_qrmp_action_log
                    (tenant_id, gstin, quarter_period, action_month, action_type, status, method,
                     calculated_amount, portal_amount, paid_amount, variance_amount, portal_variance_amount,
                     reference_no, action_date, notes)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (tenant_id, gstin, quarter_period, action_month, action_type)
                DO UPDATE SET
                    status = EXCLUDED.status,
                    method = EXCLUDED.method,
                    calculated_amount = EXCLUDED.calculated_amount,
                    portal_amount = EXCLUDED.portal_amount,
                    paid_amount = EXCLUDED.paid_amount,
                    variance_amount = EXCLUDED.variance_amount,
                    portal_variance_amount = EXCLUDED.portal_variance_amount,
                    reference_no = EXCLUDED.reference_no,
                    action_date = EXCLUDED.action_date,
                    notes = EXCLUDED.notes,
                    updated_at = CURRENT_TIMESTAMP
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, gstin);
            ps.setString(3, quarterPeriod);
            ps.setString(4, actionMonth);
            ps.setString(5, normalizeType(actionType));
            ps.setString(6, normalizeStatus(status));
            ps.setString(7, method);
            ps.setBigDecimal(8, calculatedAmount);
            ps.setBigDecimal(9, portalAmount);
            ps.setBigDecimal(10, paidAmount);
            ps.setBigDecimal(11, variance);
            ps.setBigDecimal(12, portalVariance);
            ps.setString(13, referenceNo);
            ps.setDate(14, Date.valueOf(actionDate != null ? actionDate : LocalDate.now()));
            ps.setString(15, notes);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to upsert QRMP action {}/{}/{}", quarterPeriod, actionMonth, actionType, e);
            throw new RuntimeException("Could not save QRMP action log.", e);
        }
    }

    public Optional<Map<String, Object>> getAction(String gstin, String quarterPeriod, String actionMonth, String actionType) {
        String sql = """
                SELECT *
                FROM gst_qrmp_action_log
                WHERE tenant_id = ? AND gstin = ? AND quarter_period = ? AND action_month = ? AND action_type = ?
                LIMIT 1
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, gstin);
            ps.setString(3, quarterPeriod);
            ps.setString(4, actionMonth);
            ps.setString(5, normalizeType(actionType));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return Optional.of(mapRow(rs));
            }
        } catch (SQLException e) {
            logger.error("Failed to load QRMP action {}/{}/{}", quarterPeriod, actionMonth, actionType, e);
        }
        return Optional.empty();
    }

    public List<Map<String, Object>> getActions(String gstin, String quarterPeriod) {
        List<Map<String, Object>> out = new ArrayList<>();
        String sql = """
                SELECT *
                FROM gst_qrmp_action_log
                WHERE tenant_id = ? AND gstin = ? AND quarter_period = ?
                ORDER BY action_month, action_type
                """;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, gstin);
            ps.setString(3, quarterPeriod);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) out.add(mapRow(rs));
            }
        } catch (SQLException e) {
            logger.error("Failed to load QRMP actions for {}", quarterPeriod, e);
        }
        return out;
    }

    public boolean isIffFiled(String gstin, String quarterPeriod, String actionMonth) {
        return getAction(gstin, quarterPeriod, actionMonth, "IFF")
                .map(row -> "FILED".equalsIgnoreCase(String.valueOf(row.get("status"))))
                .orElse(false);
    }

    private Map<String, Object> mapRow(ResultSet rs) throws SQLException {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("id", rs.getInt("id"));
        row.put("gstin", rs.getString("gstin"));
        row.put("quarter_period", rs.getString("quarter_period"));
        row.put("action_month", rs.getString("action_month"));
        row.put("action_type", rs.getString("action_type"));
        row.put("status", rs.getString("status"));
        row.put("method", rs.getString("method"));
        row.put("calculated_amount", JdbcUtil.safeGetBigDecimal(rs, "calculated_amount"));
        row.put("portal_amount", JdbcUtil.safeGetBigDecimal(rs, "portal_amount"));
        row.put("paid_amount", JdbcUtil.safeGetBigDecimal(rs, "paid_amount"));
        row.put("variance_amount", JdbcUtil.safeGetBigDecimal(rs, "variance_amount"));
        row.put("portal_variance_amount", JdbcUtil.safeGetBigDecimal(rs, "portal_variance_amount"));
        row.put("reference_no", rs.getString("reference_no"));
        row.put("action_date", JdbcUtil.safeGetLocalDate(rs, "action_date"));
        row.put("notes", rs.getString("notes"));
        row.put("updated_at", JdbcUtil.safeGetLocalDateTime(rs, "updated_at"));
        return row;
    }

    private String normalizeType(String type) {
        return type == null ? "" : type.trim().toUpperCase();
    }

    private String normalizeStatus(String status) {
        return status == null ? "" : status.trim().toUpperCase();
    }
}
