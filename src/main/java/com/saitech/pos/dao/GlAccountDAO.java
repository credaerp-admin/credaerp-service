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
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Chart of accounts for double-entry GL (per tenant).
 */
public class GlAccountDAO {
    private static final Logger logger = LoggerFactory.getLogger(GlAccountDAO.class);

    // FIX G-3: Session-level cache for GL account code→ID map to avoid redundant DB round-trips.
    // Cache is invalidated on any account modification via invalidateCache().
    private static final ConcurrentHashMap<Integer, Map<String, Integer>> accountCache = new ConcurrentHashMap<>();

    /**
     * Ensures the tenant has a full chart copied from tenant 1 template when empty.
     */
    public void ensureTenantAccounts(Connection conn, int tenantId) throws SQLException {
        String countSql = "SELECT COUNT(*) FROM gl_account WHERE tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(countSql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return;
                }
            }
        }
        String copySql =
                "INSERT INTO gl_account (tenant_id, code, name, account_type, parent_id, is_active) " +
                "SELECT ?, code, name, account_type, NULL, TRUE FROM gl_account_template " +
                "ON CONFLICT (tenant_id, code) DO NOTHING";
        try (PreparedStatement ps = conn.prepareStatement(copySql)) {
            ps.setInt(1, tenantId);
            int n = ps.executeUpdate();
            if (n == 0) {
                throw new SQLException("GL account template is empty; run Flyway V53 before tenant bootstrap.");
            }
            logger.info("GL chart seeded for tenant {} ({} rows)", tenantId, n);
            // Seeding creates new accounts — invalidate cache so next load picks them up
            invalidateCache(tenantId);
        }
    }

    public Map<String, Integer> loadCodeToId(Connection conn, int tenantId) throws SQLException {
        // FIX G-3: Return from cache if available — avoids one SELECT per GL posting call
        Map<String, Integer> cached = accountCache.get(tenantId);
        if (cached != null) {
            return cached;
        }
        String sql = "SELECT id, code FROM gl_account WHERE tenant_id = ? AND is_active = TRUE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                Map<String, Integer> map = new HashMap<>();
                while (rs.next()) {
                    map.put(JdbcUtil.safeGetString(rs, "code"), rs.getInt("id"));
                }
                Map<String, Integer> result = map.isEmpty() ? Collections.emptyMap() : Collections.unmodifiableMap(map);
                if (!result.isEmpty()) {
                    accountCache.put(tenantId, result);
                }
                return result;
            }
        }
    }

    public Map<String, Integer> loadCodeToIdForCurrentTenant() {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            ensureTenantAccounts(conn, tenantId);
            return loadCodeToId(conn, tenantId);
        } catch (SQLException e) {
            logger.error("Error loading GL accounts", e);
            return Collections.emptyMap();
        }
    }

    /**
     * Invalidates the cached account map for a tenant.
     * Call this whenever GL accounts are created, updated, or deactivated.
     */
    public static void invalidateCache(int tenantId) {
        accountCache.remove(tenantId);
        logger.debug("GL account cache invalidated for tenant {}", tenantId);
    }

    /**
     * Clears the entire cache (e.g., on application startup or tenant switch).
     */
    public static void clearAllCache() {
        accountCache.clear();
    }

    // ─────────────────────────────────────────────────────────────
    // Trial Balance — industry-standard format (ICAI / Schedule III)
    // Only accounts with non-zero opening or period activity are shown.
    // ─────────────────────────────────────────────────────────────

    /**
     * One row of a Trial Balance report.
     *
     * @param accountCode    GL account code (e.g. "1001")
     * @param accountName    Human-readable name (e.g. "Cash & Bank")
     * @param accountType    ASSET / LIABILITY / EQUITY / INCOME / EXPENSE
     * @param openingDebit   Opening debit balance (Dr-normal accounts)
     * @param openingCredit  Opening credit balance (Cr-normal accounts)
     * @param periodDebits   Total debits posted in the period
     * @param periodCredits  Total credits posted in the period
     * @param closingDebit   Closing debit balance (openingDebit + periodDebits - periodCredits, if positive)
     * @param closingCredit  Closing credit balance (abs value if net credit)
     */
    public record TrialBalanceLine(
            String accountCode,
            String accountName,
            String accountType,
            BigDecimal openingDebit,
            BigDecimal openingCredit,
            BigDecimal periodDebits,
            BigDecimal periodCredits,
            BigDecimal closingDebit,
            BigDecimal closingCredit) {
    }

    /**
     * Returns a Trial Balance for the given period, tenant, and GL accounts.
     * Only accounts with non-zero opening or period activity are included (industry standard).
     * Results are ordered by account_type category then account code.
     */
    public List<TrialBalanceLine> getTrialBalance(LocalDate periodStart, LocalDate periodEnd, int tenantId) {
        // Opening balance = net movement on the account BEFORE periodStart
        // Period activity = debits and credits WITHIN [periodStart, periodEnd]
        // Excludes YEAR_END_CLOSING and OPENING_BALANCE vouchers to show pure trading activity
        String sql =
            "SELECT a.code, a.name, a.account_type, " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date < ? THEN l.debit  ELSE 0 END), 0) AS ob_debit, " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date < ? THEN l.credit ELSE 0 END), 0) AS ob_credit, " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date >= ? AND v.voucher_date <= ? THEN l.debit  ELSE 0 END), 0) AS period_debit, " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date >= ? AND v.voucher_date <= ? THEN l.credit ELSE 0 END), 0) AS period_credit " +
            "FROM gl_account a " +
            "JOIN gl_voucher_line l ON l.account_id = a.id AND l.tenant_id = a.tenant_id " +
            "JOIN gl_voucher v       ON v.id = l.voucher_id AND v.tenant_id = a.tenant_id " +
            "WHERE a.tenant_id = ? AND a.is_active = TRUE " +
            "  AND v.status = 'POSTED' " +
            "  AND v.voucher_type NOT IN ('YEAR_END_CLOSING', 'OPENING_BALANCE') " +
            "GROUP BY a.id, a.code, a.name, a.account_type " +
            "HAVING " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date < ? THEN l.debit  ELSE 0 END), 0) <> 0 OR " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date < ? THEN l.credit ELSE 0 END), 0) <> 0 OR " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date >= ? AND v.voucher_date <= ? THEN l.debit  ELSE 0 END), 0) <> 0 OR " +
            "  COALESCE(SUM(CASE WHEN v.voucher_date >= ? AND v.voucher_date <= ? THEN l.credit ELSE 0 END), 0) <> 0 " +
            "ORDER BY " +
            "  CASE a.account_type " +
            "    WHEN 'ASSET'     THEN 1 " +
            "    WHEN 'LIABILITY' THEN 2 " +
            "    WHEN 'EQUITY'    THEN 3 " +
            "    WHEN 'INCOME'    THEN 4 " +
            "    WHEN 'EXPENSE'   THEN 5 " +
            "    ELSE 6 END, " +
            "  a.code";

        List<TrialBalanceLine> lines = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Date start = Date.valueOf(periodStart);
            Date end   = Date.valueOf(periodEnd);
            // SELECT params (12 in total: 2 ob_debit, 2 ob_credit, 2 period_debit, 2 period_credit = ob_ before + period within + HAVING x6 + tenantId)
            ps.setDate(1, start);   // ob_debit  < periodStart
            ps.setDate(2, start);   // ob_credit < periodStart
            ps.setDate(3, start);   // period_debit  >= periodStart
            ps.setDate(4, end);     // period_debit  <= periodEnd
            ps.setDate(5, start);   // period_credit >= periodStart
            ps.setDate(6, end);     // period_credit <= periodEnd
            ps.setInt(7, tenantId); // WHERE tenant_id
            ps.setDate(8, start);   // HAVING ob_debit  < periodStart
            ps.setDate(9, start);   // HAVING ob_credit < periodStart
            ps.setDate(10, start);  // HAVING period_debit  >= periodStart
            ps.setDate(11, end);    // HAVING period_debit  <= periodEnd
            ps.setDate(12, start);  // HAVING period_credit >= periodStart
            ps.setDate(13, end);    // HAVING period_credit <= periodEnd

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal obDr = rs.getBigDecimal("ob_debit");
                    BigDecimal obCr = rs.getBigDecimal("ob_credit");
                    BigDecimal pDr  = rs.getBigDecimal("period_debit");
                    BigDecimal pCr  = rs.getBigDecimal("period_credit");
                    if (obDr == null) obDr = BigDecimal.ZERO;
                    if (obCr == null) obCr = BigDecimal.ZERO;
                    if (pDr  == null) pDr  = BigDecimal.ZERO;
                    if (pCr  == null) pCr  = BigDecimal.ZERO;

                    // Opening balance: net = obDr - obCr
                    BigDecimal netOb = obDr.subtract(obCr);
                    BigDecimal openingDebit  = netOb.compareTo(BigDecimal.ZERO) >= 0 ? netOb : BigDecimal.ZERO;
                    BigDecimal openingCredit = netOb.compareTo(BigDecimal.ZERO) <  0 ? netOb.abs() : BigDecimal.ZERO;

                    // Closing balance: net = netOb + pDr - pCr
                    BigDecimal netClose = netOb.add(pDr).subtract(pCr);
                    BigDecimal closingDebit  = netClose.compareTo(BigDecimal.ZERO) >= 0 ? netClose : BigDecimal.ZERO;
                    BigDecimal closingCredit = netClose.compareTo(BigDecimal.ZERO) <  0 ? netClose.abs() : BigDecimal.ZERO;

                    lines.add(new TrialBalanceLine(
                            rs.getString("code"),
                            rs.getString("name"),
                            rs.getString("account_type"),
                            openingDebit, openingCredit,
                            pDr, pCr,
                            closingDebit, closingCredit));
                }
            }
        } catch (SQLException e) {
            logger.error("Failed to load trial balance for tenant {} period {}-{}", tenantId, periodStart, periodEnd, e);
        }
        return lines;
    }
}
