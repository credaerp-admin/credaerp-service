package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstValidationDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstValidationDAO.class);

    public void saveIssue(Map<String, Object> issue) {
        String checkSql = "SELECT id, status FROM gst_validation_issue " +
                          "WHERE tax_period = ? AND issue_type = ? AND COALESCE(reference_no, '') = COALESCE(?, '') AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement psCheck = conn.prepareStatement(checkSql)) {
                psCheck.setString(1, (String) issue.get("tax_period"));
                psCheck.setString(2, (String) issue.get("issue_type"));
                psCheck.setString(3, (String) issue.get("reference_no"));
                psCheck.setInt(4, TenantContext.getCurrentTenantId());
                try (ResultSet rs = psCheck.executeQuery()) {
                    if (rs.next()) {
                        // Already exists (whether OPEN, RESOLVED, or IGNORED) - do not duplicate
                        return;
                    }
                }
            }

            String sql = "INSERT INTO gst_validation_issue (issue_type, severity, invoice_type, invoice_id, reference_no, message, tax_period, tenant_id) " +
                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, (String) issue.get("issue_type"));
                ps.setString(2, (String) issue.get("severity"));
                ps.setString(3, (String) issue.get("invoice_type"));
                ps.setObject(4, issue.get("invoice_id"));
                ps.setString(5, (String) issue.get("reference_no"));
                ps.setString(6, (String) issue.get("message"));
                ps.setString(7, (String) issue.get("tax_period"));
                ps.setInt(8, TenantContext.getCurrentTenantId());
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Error saving GST validation issue", e);
        }
    }

    public void clearOpenIssues(String taxPeriod) {
        String sql = "DELETE FROM gst_validation_issue WHERE tax_period = ? AND tenant_id = ? AND status = 'OPEN'";
        // Also cleanup any orphaned OPEN issue when a RESOLVED issue for the same reference exists
        String cleanSql = "DELETE FROM gst_validation_issue a USING gst_validation_issue b " +
                          "WHERE a.tax_period = ? AND a.tenant_id = ? " +
                          "  AND a.tax_period = b.tax_period AND a.tenant_id = b.tenant_id " +
                          "  AND a.issue_type = b.issue_type AND COALESCE(a.reference_no, '') = COALESCE(b.reference_no, '') " +
                          "  AND a.status = 'OPEN' AND b.status = 'RESOLVED'";
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement psClean = conn.prepareStatement(cleanSql)) {
                psClean.setString(1, taxPeriod);
                psClean.setInt(2, TenantContext.getCurrentTenantId());
                psClean.executeUpdate();
            }
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                ps.setString(1, taxPeriod);
                ps.setInt(2, TenantContext.getCurrentTenantId());
                ps.executeUpdate();
            }
        } catch (SQLException e) {
            logger.error("Error clearing open issues", e);
        }
    }

    public List<Map<String, Object>> getIssues(String taxPeriod) {
        List<Map<String, Object>> issues = new ArrayList<>();
        String sql = "SELECT * FROM gst_validation_issue WHERE tax_period = ? AND tenant_id = ? ORDER BY severity DESC, created_at DESC";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, taxPeriod);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", rs.getInt("id"));
                    map.put("issue_type", rs.getString("issue_type"));
                    map.put("severity", rs.getString("severity"));
                    map.put("invoice_type", rs.getString("invoice_type"));
                    map.put("invoice_id", rs.getInt("invoice_id"));
                    map.put("reference_no", rs.getString("reference_no"));
                    map.put("message", rs.getString("message"));
                    map.put("status", rs.getString("status"));
                    map.put("tax_period", rs.getString("tax_period"));
                    issues.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching GST validation issues", e);
        }
        return issues;
    }

    public void logCorrectionAction(int issueId, String action, String oldValue, String newValue, int userId) {
        String sql = "INSERT INTO gst_correction_action (issue_id, action_taken, old_value, new_value, user_id, tenant_id) " +
                     "VALUES (?, ?, ?, ?, ?, ?)";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, issueId);
            ps.setString(2, action);
            ps.setString(3, oldValue);
            ps.setString(4, newValue);
            ps.setInt(5, userId);
            ps.setInt(6, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
            
            // Mark issue as resolved if action taken
            updateIssueStatus(conn, issueId, "RESOLVED", userId);
            
        } catch (SQLException e) {
            logger.error("Error logging correction action", e);
        }
    }

    private void updateIssueStatus(Connection conn, int issueId, String status, int userId) throws SQLException {
        String sql = "UPDATE gst_validation_issue SET status = ?, resolved_at = CURRENT_TIMESTAMP, resolved_by = ? WHERE id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, userId);
            ps.setInt(3, issueId);
            ps.executeUpdate();
        }
    }

    public void updateItcClaimStatus(int purchaseId, String status) {
        String sql = "UPDATE purchase_invoice SET itc_claim_status = ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, purchaseId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating ITC claim status", e);
        }
    }
}
