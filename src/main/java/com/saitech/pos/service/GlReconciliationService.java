package com.saitech.pos.service;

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
import java.util.List;

/**
 * Enterprise-grade Reconciliation Service.
 * Actively monitors general ledger integrity, detects silent accounting drift,
 * performs trial balance self-checks, and identifies orphaned or mismatched operational transactions.
 */
public class GlReconciliationService {
    private static final Logger logger = LoggerFactory.getLogger(GlReconciliationService.class);

    public record MismatchRecord(String module, int sourceId, String referenceNo, BigDecimal operationalAmount, BigDecimal glAmount, BigDecimal variance) {}
    public record OrphanRecord(String module, int sourceId, String referenceNo, BigDecimal amount, LocalDate date) {}

    /**
     * Verifies that the entire general ledger satisfies the fundamental double-entry identity:
     * Sum(Debits) == Sum(Credits) across all posted vouchers.
     */
    public boolean verifyTrialBalance() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return verifyTrialBalance(conn);
        } catch (SQLException e) {
            int tenantId = TenantContext.getCurrentTenantId();
            logger.error("Error executing Trial Balance self-check for tenant {}", tenantId, e);
        }
        return false;
    }

    public boolean verifyTrialBalance(Connection conn) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT SUM(debit) AS total_debit, SUM(credit) AS total_credit " +
                     "FROM gl_voucher_line vl " +
                     "JOIN gl_voucher v ON vl.voucher_id = v.id " +
                     "WHERE v.tenant_id = ? AND v.status = 'POSTED'";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal totalDebit = JdbcUtil.safeGetBigDecimal(rs, "total_debit");
                    BigDecimal totalCredit = JdbcUtil.safeGetBigDecimal(rs, "total_credit");

                    BigDecimal diff = totalDebit.subtract(totalCredit).abs();
                    // Perfect double-entry balance check (tolerance < 0.0001)
                    boolean balanced = diff.compareTo(new BigDecimal("0.0001")) <= 0;
                    if (!balanced) {
                        logger.error("CRITICAL: Trial Balance out of balance for tenant {}! Total Debit: {}, Total Credit: {}, Mismatch: {}",
                                tenantId, totalDebit, totalCredit, diff);
                    } else {
                        logger.info("Trial balance self-check passed for tenant {}. Balanced at {}", tenantId, totalDebit);
                    }
                    return balanced;
                }
            }
        }
        return false;
    }

    /**
     * Scans the v_gl_operational_recon view for any mismatches (operational net_amount != GL posted amount)
     * for a given date.
     */
    public List<MismatchRecord> scanOperationalMismatches(LocalDate date) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return scanOperationalMismatches(conn, date);
        } catch (SQLException e) {
            int tenantId = TenantContext.getCurrentTenantId();
            logger.error("Error scanning operational mismatches for tenant {} on {}", tenantId, date, e);
        }
        return new ArrayList<>();
    }

    public List<MismatchRecord> scanOperationalMismatches(Connection conn, LocalDate date) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        List<MismatchRecord> mismatches = new ArrayList<>();
        String sql = "SELECT module, source_id, reference_no, operational_amount, gl_amount, variance " +
                     "FROM v_gl_operational_recon " +
                     "WHERE tenant_id = ? AND transaction_date = ? AND ABS(variance) > 0.50";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(date));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    mismatches.add(new MismatchRecord(
                            rs.getString("module"),
                            rs.getInt("source_id"),
                            rs.getString("reference_no"),
                            JdbcUtil.safeGetBigDecimal(rs, "operational_amount"),
                            JdbcUtil.safeGetBigDecimal(rs, "gl_amount"),
                            JdbcUtil.safeGetBigDecimal(rs, "variance")
                    ));
                }
            }
        }
        return mismatches;
    }

    /**
     * Scans all operational modules for "orphaned" transactions on a given date.
     * An orphaned transaction is one that has been recorded operationally but lacks
     * BOTH a successfully posted gl_voucher and an unresolved gl_posting_failure log.
     */
    public List<OrphanRecord> scanOrphanedTransactions(LocalDate date) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return scanOrphanedTransactions(conn, date);
        } catch (SQLException e) {
            int tenantId = TenantContext.getCurrentTenantId();
            logger.error("Error scanning orphaned transactions for tenant {} on {}", tenantId, date, e);
        }
        return new ArrayList<>();
    }

    public List<OrphanRecord> scanOrphanedTransactions(Connection conn, LocalDate date) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        List<OrphanRecord> orphans = new ArrayList<>();

        // Helper method to scan module-specific orphans
        scanOrphansForModule(conn, orphans, "SALE", "sales_invoice", "invoice_no", "net_amount", "invoice_date::date", date, tenantId);
        scanOrphansForModule(conn, orphans, "SALE_RETURN", "sales_return", "return_no", "net_amount", "return_date::date", date, tenantId);
        scanOrphansForModule(conn, orphans, "PURCHASE", "purchase_invoice", "invoice_no", "net_amount", "invoice_date", date, tenantId);
        scanOrphansForModule(conn, orphans, "PURCHASE_RETURN", "purchase_return", "return_no", "net_amount", "return_date::date", date, tenantId);
        scanOrphansForModule(conn, orphans, "CUSTOMER_PAYMENT", "customer_payment", "receipt_no", "amount", "payment_date", date, tenantId);
        scanOrphansForModule(conn, orphans, "VENDOR_PAYMENT", "vendor_payment", "'VPAY-' || id", "amount", "payment_date", date, tenantId);
        scanOrphansForModule(conn, orphans, "CASH_MOVEMENT", "cash_movement", "movement_no", "amount", "movement_date", date, tenantId);

        return orphans;
    }

    private void scanOrphansForModule(Connection conn, List<OrphanRecord> orphans, String module, String tableName, 
                                      String refColumn, String amtColumn, String dateExpr, 
                                      LocalDate date, int tenantId) throws SQLException {
        String filterClause = "";
        if ("sales_invoice".equals(tableName)) {
            filterClause = " AND (status IS NULL OR status != 'Cancelled')";
        }

        String sql = "SELECT id, " + refColumn + " AS ref_no, " + amtColumn + " AS amt " +
                     "FROM " + tableName + " " +
                     "WHERE tenant_id = ? AND " + dateExpr + " = ? " + filterClause + " " +
                     "  AND id NOT IN (SELECT source_id FROM gl_voucher WHERE source_module = ? AND tenant_id = ? AND status = 'POSTED') " +
                     "  AND id NOT IN (SELECT source_id FROM gl_posting_failure WHERE source_module = ? AND tenant_id = ? AND resolved = FALSE)";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(date));
            ps.setString(3, module);
            ps.setInt(4, tenantId);
            ps.setString(5, module);
            ps.setInt(6, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    orphans.add(new OrphanRecord(
                            module,
                            rs.getInt("id"),
                            rs.getString("ref_no"),
                            JdbcUtil.safeGetBigDecimal(rs, "amt"),
                            date
                    ));
                }
            }
        }
    }
}
