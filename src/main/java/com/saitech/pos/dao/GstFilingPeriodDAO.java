package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class GstFilingPeriodDAO {
    private static final Logger logger = LoggerFactory.getLogger(GstFilingPeriodDAO.class);

    public void upsertPeriod(String taxPeriod) {
        String sql = "INSERT INTO gst_filing_period (tenant_id, financial_year, tax_period, updated_at) " +
                "VALUES (?, ?, ?, CURRENT_TIMESTAMP) " +
                "ON CONFLICT (tenant_id, tax_period) DO UPDATE SET updated_at = CURRENT_TIMESTAMP";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, deriveFinancialYear(taxPeriod));
            ps.setString(3, taxPeriod);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to upsert GST filing period {}", taxPeriod, e);
        }
    }

    public void updateStatuses(String taxPeriod, String gstr1Status, String gstr3bStatus) {
        String sql = "UPDATE gst_filing_period SET gstr1_status = COALESCE(?, gstr1_status), gstr3b_status = COALESCE(?, gstr3b_status), updated_at = CURRENT_TIMESTAMP " +
                "WHERE tenant_id = ? AND tax_period = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, gstr1Status);
            ps.setString(2, gstr3bStatus);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setString(4, taxPeriod);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to update GST filing period status {}", taxPeriod, e);
        }
    }

    public void setSnapshotLocked(String taxPeriod, boolean locked) {
        String sql = "UPDATE gst_filing_period SET snapshot_locked = ?, updated_at = CURRENT_TIMESTAMP WHERE tenant_id = ? AND tax_period = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, locked);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.setString(3, taxPeriod);
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Failed to set snapshot lock for {}", taxPeriod, e);
        }
    }

    public Map<String, Object> getPeriod(String taxPeriod) {
        String sql = "SELECT tax_period, financial_year, return_frequency, gstr1_status, gstr3b_status, portal_2b_imported_at, ims_imported_at, snapshot_locked, created_at, updated_at " +
                "FROM gst_filing_period WHERE tenant_id = ? AND tax_period = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, taxPeriod);
            try (ResultSet rs = ps.executeQuery()) {
                if (!rs.next()) {
                    return null;
                }
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("tax_period", JdbcUtil.safeGetString(rs, "tax_period"));
                row.put("financial_year", JdbcUtil.safeGetString(rs, "financial_year"));
                row.put("return_frequency", JdbcUtil.safeGetString(rs, "return_frequency"));
                row.put("gstr1_status", JdbcUtil.safeGetString(rs, "gstr1_status"));
                row.put("gstr3b_status", JdbcUtil.safeGetString(rs, "gstr3b_status"));
                row.put("portal_2b_imported_at", JdbcUtil.safeGetLocalDateTime(rs, "portal_2b_imported_at"));
                row.put("ims_imported_at", JdbcUtil.safeGetLocalDateTime(rs, "ims_imported_at"));
                row.put("snapshot_locked", JdbcUtil.safeGetBoolean(rs, "snapshot_locked"));
                row.put("created_at", JdbcUtil.safeGetLocalDateTime(rs, "created_at"));
                row.put("updated_at", JdbcUtil.safeGetLocalDateTime(rs, "updated_at"));
                return row;
            }
        } catch (SQLException e) {
            logger.error("Failed to load GST filing period {}", taxPeriod, e);
            return null;
        }
    }

    public void touchPortalPackExported(String taxPeriod) {
        upsertPeriod(taxPeriod);
        updateStatuses(taxPeriod, "EXPORTED", null);
    }

    public void touchAccountantPackExported(String taxPeriod) {
        upsertPeriod(taxPeriod);
        updateStatuses(taxPeriod, "EXPORTED", "WORKING");
    }

    public void lockTransactions(java.time.LocalDate start, java.time.LocalDate end) {
        String[] tables = {"sales_invoice", "purchase_invoice", "sales_return", "purchase_return"};
        String dateCol = "invoice_date";
        
        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                for (String table : tables) {
                    String currentDataCol = table.contains("return") ? "return_date" : "invoice_date";
                    String sql = "UPDATE " + table + " SET locked = TRUE WHERE tenant_id = ? AND " + currentDataCol + " >= ? AND " + currentDataCol + " <= ?";
                    try (PreparedStatement ps = conn.prepareStatement(sql)) {
                        ps.setInt(1, TenantContext.getCurrentTenantId());
                        ps.setDate(2, java.sql.Date.valueOf(start));
                        ps.setDate(3, java.sql.Date.valueOf(end));
                        ps.executeUpdate();
                    }
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                throw e;
            }
        } catch (SQLException e) {
            logger.error("Failed to lock transactions for range {} to {}", start, end, e);
        }
    }

    private String deriveFinancialYear(String taxPeriod) {
        YearMonth ym = YearMonth.parse(taxPeriod);
        int startYear = ym.getMonthValue() >= 4 ? ym.getYear() : ym.getYear() - 1;
        int endYear = startYear + 1;
        return startYear + "-" + endYear;
    }

    public boolean isPeriodLocked(java.time.LocalDate date) {
        String period = date.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM"));
        String sql = "SELECT snapshot_locked, status FROM gst_filing_period WHERE tenant_id = ? AND tax_period = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, period);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    boolean snapLocked = rs.getBoolean("snapshot_locked");
                    String status = rs.getString("status");
                    return snapLocked || "FILED".equalsIgnoreCase(status);
                }
            }
        } catch (SQLException e) {
            logger.error("Error checking lock status for {}", period, e);
        }
        return false;
    }
}

