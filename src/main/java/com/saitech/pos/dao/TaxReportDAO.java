package com.saitech.pos.dao;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstGstr1TurnoverUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.QueryResultCache;
import com.saitech.pos.util.StreamingJdbcTemplate;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Collectors;
import com.saitech.pos.exception.GstReportingException;

public class TaxReportDAO {
    private static final Logger logger = LoggerFactory.getLogger(TaxReportDAO.class);

    @FunctionalInterface
    private interface ParameterBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    private void benchmarkQuery(String reportName, String sql, ParameterBinder binder) {
        if (!"true".equals(System.getProperty("performance.benchmark"))) {
            return;
        }
        String explainSql = "EXPLAIN (ANALYZE, BUFFERS, FORMAT JSON) " + sql;
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(explainSql)) {
            binder.bind(ps);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    logger.info("=== PERFORMANCE BENCHMARK: {} ===\n{}", reportName, rs.getString(1));
                }
            }
        } catch (Exception e) {
            logger.error("Failed to execute benchmark for " + reportName, e);
        }
    }

    /** Logs intra-state CGST/SGST asymmetry without altering book values (Tally-grade fidelity). */
    private static void logIntraStateCgstSgstMismatchIfAny(BigDecimal igst, BigDecimal cgst, BigDecimal sgst, String context) {
        GstGstr1TurnoverUtil.warnIfIntraStateCgstSgstMismatch(logger, igst, cgst, sgst, context);
    }
    private static final LocalDate B2CL_THRESHOLD_CHANGE_DATE = LocalDate.of(2024, 8, 1);
    private static final BigDecimal B2CL_THRESHOLD_OLD = new BigDecimal("250000");
    private static final BigDecimal B2CL_THRESHOLD_CURRENT = new BigDecimal("100000");
    private final HsnMasterDAO hsnMasterDAO = new HsnMasterDAO();
    private final CompanySettingsDAO companySettingsDAO = new CompanySettingsDAO();

    public List<Map<String, Object>> getGSTSummaryReport(LocalDate start, LocalDate end) {
        String cacheKey = "tenant_" + TenantContext.getCurrentTenantId() + "_gst_summary_" + start + "_" + end;
        List<Map<String, Object>> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) return cached;

        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = "WITH net_base AS (" +
                     "  SELECT " +
                     "    si.tax_percent as gst_rate, " +
                     "    si.cgst_amount, si.sgst_amount, si.igst_amount, si.tax_amount, COALESCE(si.cess_amount, 0) AS cess_amount, si.taxable_value, si.net_amount " +
                     "  FROM sales_item si " +
                     "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "  UNION ALL " +
                     "  SELECT " +
                     "    sri.tax_percent as gst_rate, " +
                     "    -sri.cgst_amount, -sri.sgst_amount, -sri.igst_amount, -sri.tax_amount, -COALESCE(sri.cess_amount, 0), -sri.taxable_value, -sri.net_amount " +
                     "  FROM sales_return_item sri " +
                     "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                     "  WHERE sr.return_date >= ? AND sr.return_date <= ? " +
                     "    AND sr.tenant_id = ? AND sri.tenant_id = ? " +
                     ") " +
                     "SELECT " +
                     "  gst_rate, " +
                     "  COALESCE(SUM(cgst_amount), 0) as total_cgst, " +
                     "  COALESCE(SUM(sgst_amount), 0) as total_sgst, " +
                     "  COALESCE(SUM(igst_amount), 0) as total_igst, " +
                     "  COALESCE(SUM(tax_amount), 0) as total_tax, " +
                     "  COALESCE(SUM(cess_amount), 0) as total_cess, " +
                     "  COALESCE(SUM(taxable_value), 0) as taxable_value, " +
                     "  COALESCE(SUM(net_amount), 0) as total_value " +
                     "FROM net_base " +
                     "GROUP BY gst_rate " +
                     "ORDER BY gst_rate";

        benchmarkQuery("GST Summary", sql, ps -> {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.setTimestamp(5, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(6, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(7, TenantContext.getCurrentTenantId());
            ps.setInt(8, TenantContext.getCurrentTenantId());
        });

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setInt(4, TenantContext.getCurrentTenantId());
            ps.setTimestamp(5, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(6, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(7, TenantContext.getCurrentTenantId());
            ps.setInt(8, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    BigDecimal rate = JdbcUtil.safeGetBigDecimal(rs, "gst_rate");
                    BigDecimal cgst = JdbcUtil.safeGetBigDecimal(rs, "total_cgst");
                    BigDecimal sgst = JdbcUtil.safeGetBigDecimal(rs, "total_sgst");
                    BigDecimal igst = JdbcUtil.safeGetBigDecimal(rs, "total_igst");

                    logIntraStateCgstSgstMismatchIfAny(igst, cgst, sgst, "getGSTSummaryReport");

                    map.put("rate", rate);
                    map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
                    map.put("cgst", cgst);
                    map.put("sgst", sgst);
                    map.put("igst", igst);
                    map.put("cess", JdbcUtil.safeGetBigDecimal(rs, "total_cess"));
                    map.put("total_tax", cgst.add(sgst).add(igst).add(JdbcUtil.safeGetBigDecimal(rs, "total_cess")));
                    map.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    reports.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GST summary report", e);
        }

        if (!reports.isEmpty()) {
            QueryResultCache.getInstance().put(cacheKey, reports, 300); // Cache for 5 mins
        }
        return reports;
    }

    public Map<String, BigDecimal> getGSTOverallSummary(LocalDate start, LocalDate end) {
        String cacheKey = "tenant_" + TenantContext.getCurrentTenantId() + "_gst_overall_" + start + "_" + end;
        Map<String, BigDecimal> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) return cached;

        Map<String, BigDecimal> summary = new HashMap<>();
        // FIX: Use net approach (sales MINUS returns) — same pattern as GSTR-3B outward_base CTE.
        // Previously this query only summed sales_item and never subtracted sales_return_item,
        // causing the dashboard to show GROSS sales instead of net outward taxable supply.
        String sql =
            "WITH outward_base AS (" +
            "  SELECT sitem.taxable_value, sitem.cgst_amount, sitem.sgst_amount, sitem.igst_amount, sitem.tax_amount, COALESCE(sitem.cess_amount, 0) AS cess_amount" +
            "  FROM sales_item sitem" +
            "  JOIN sales_invoice sinv ON sinv.id = sitem.sales_id AND sinv.tenant_id = sitem.tenant_id" +
            "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ?" +
            "    AND sinv.tenant_id = ? AND (sinv.status IS NULL OR UPPER(sinv.status) != 'CANCELLED')" +
            "  UNION ALL" +
            "  SELECT -sri.taxable_value, -sri.cgst_amount, -sri.sgst_amount, -sri.igst_amount, -sri.tax_amount, -COALESCE(sri.cess_amount, 0)" +
            "  FROM sales_return_item sri" +
            "  JOIN sales_return sr ON sr.id = sri.return_id AND sr.tenant_id = sri.tenant_id" +
            "  WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ?" +
            ")" +
            "SELECT" +
            "  COALESCE(SUM(taxable_value), 0) AS total_sales," +
            "  COALESCE(SUM(cgst_amount), 0) AS total_cgst," +
            "  COALESCE(SUM(sgst_amount), 0) AS total_sgst," +
            "  COALESCE(SUM(igst_amount), 0) AS total_igst, COALESCE(SUM(cess_amount), 0) AS total_cess" +
            " FROM outward_base";

        benchmarkQuery("GST Overall Summary", sql, ps -> {
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            ps.setTimestamp(4, startTs);
            ps.setTimestamp(5, endTs);
            ps.setInt(6, tenantId);
        });

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            ps.setTimestamp(4, startTs);
            ps.setTimestamp(5, endTs);
            ps.setInt(6, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    BigDecimal cgst = JdbcUtil.safeGetBigDecimal(rs, "total_cgst");
                    BigDecimal sgst = JdbcUtil.safeGetBigDecimal(rs, "total_sgst");
                    BigDecimal igst = JdbcUtil.safeGetBigDecimal(rs, "total_igst");

                    logIntraStateCgstSgstMismatchIfAny(igst, cgst, sgst, "getGSTOverallSummary");

                    summary.put("total_sales", JdbcUtil.safeGetBigDecimal(rs, "total_sales"));
                    summary.put("total_cgst", cgst);
                    summary.put("total_sgst", sgst);
                    summary.put("total_igst", igst);
                    BigDecimal cess = JdbcUtil.safeGetBigDecimal(rs, "total_cess");
                    summary.put("total_cess", cess);
                    summary.put("total_tax", cgst.add(sgst).add(igst).add(cess));
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting GST overall summary", e);
        }

        if (!summary.isEmpty()) {
            QueryResultCache.getInstance().put(cacheKey, summary, 300); // 5 mins
        }
        return summary;
    }
    public BigDecimal getPreviousFinancialYearTurnover(LocalDate currentPeriodStart) {
        int currentYear = currentPeriodStart.getYear();
        int currentMonth = currentPeriodStart.getMonthValue();

        LocalDate fyStart;
        LocalDate fyEnd;

        if (currentMonth >= 4) {
            // If current is April 2026, previous FY is April 2025 - March 2026
            fyStart = LocalDate.of(currentYear - 1, 4, 1);
            fyEnd = LocalDate.of(currentYear, 3, 31);
        } else {
            // If current is Jan 2026, previous FY is April 2024 - March 2025
            fyStart = LocalDate.of(currentYear - 2, 4, 1);
            fyEnd = LocalDate.of(currentYear - 1, 3, 31);
        }

        Map<String, BigDecimal> summary = getGSTOverallSummary(fyStart, fyEnd);
        return summary.getOrDefault("total_sales", BigDecimal.ZERO);
    }

    public String resolveItcEligibility(String itcClaimStatus, String storedEligibility, boolean isReverseCharge, String reconciliationStatus) {
        String normalizedClaimStatus = normalizeItcValue(itcClaimStatus);
        String normalizedStoredEligibility = normalizeItcValue(storedEligibility);
        String normalizedReconciliationStatus = normalizeItcValue(reconciliationStatus);

        if ("DEFERRED".equals(normalizedClaimStatus) || "IGNORED".equals(normalizedClaimStatus)) {
            return "EXCLUDED";
        }

        if ("REVERSED".equals(normalizedStoredEligibility)) {
            return "REVERSED";
        }

        if ("INELIGIBLE".equals(normalizedStoredEligibility)) {
            return "BLOCKED";
        }

        if (isReverseCharge) {
            return "RCM";
        }

        if ("CLAIMED".equals(normalizedClaimStatus)) {
            return "ELIGIBLE";
        }

        if ("MATCHED".equals(normalizedReconciliationStatus)
                || "TOLERABLE_MISMATCH".equals(normalizedReconciliationStatus)
                || "VALUE_MISMATCH".equals(normalizedReconciliationStatus)
                || "READY".equals(normalizedReconciliationStatus)) {
            return "ELIGIBLE";
        }

        if ("ELIGIBLE".equals(normalizedStoredEligibility)) {
            return "ELIGIBLE";
        }

        return "PENDING";
    }

    private String normalizeItcValue(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim().toUpperCase(Locale.ROOT);
        if (trimmed.isEmpty()) {
            return "";
        }
        return trimmed;
    }

    public Map<String, BigDecimal> getITCOverallSummary(LocalDate start, LocalDate end) {
        String cacheKey = "tenant_" + TenantContext.getCurrentTenantId() + "_itc_overall_" + start + "_" + end;
        Map<String, BigDecimal> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) return cached;

        Map<String, BigDecimal> summary = new HashMap<>();
        String itcSql = "WITH purchase_rows AS (" +
                "  SELECT " +
                "    pinv.id as purchase_invoice_id, " +
                "    pinv.itc_claim_status, " +
                "    pinv.itc_eligibility as stored_itc_eligibility, " +
                "    pinv.is_reverse_charge, " +
                "    NULL as recon_status, " +
                "    CASE WHEN COALESCE(pitem.taxable_value, 0) <> 0 THEN pitem.taxable_value ELSE COALESCE(pitem.net_amount, 0) - COALESCE(pitem.tax_amount, 0) END as taxable_value, " +
                "    pitem.cgst_amount, " +
                "    pitem.sgst_amount, " +
                "    pitem.igst_amount, " +
                "    COALESCE(pitem.cess_amount, 0) as cess_amount " +
                "  FROM purchase_invoice pinv " +
                "  JOIN purchase_item pitem ON pinv.id = pitem.purchase_id AND pinv.tenant_id = pitem.tenant_id " +
                "  WHERE pinv.invoice_date >= ? AND pinv.invoice_date <= ? AND pinv.tenant_id = ? " +
                "  UNION ALL " +
                "  SELECT " +
                "    pr.purchase_id as purchase_invoice_id, " +
                "    'CLAIMED' as itc_claim_status, " +
                "    'ELIGIBLE' as stored_itc_eligibility, " +
                "    FALSE as is_reverse_charge, " +
                "    'MATCHED' as recon_status, " +
                "    -(CASE WHEN COALESCE(pri.taxable_value, 0) <> 0 THEN pri.taxable_value ELSE COALESCE(pri.net_amount, 0) - COALESCE(pri.tax_amount, 0) END) as taxable_value, " +
                "    -pri.cgst_amount, " +
                "    -pri.sgst_amount, " +
                "    -pri.igst_amount, " +
                "    -COALESCE(pri.cess_amount, 0) as cess_amount " +
                "  FROM purchase_return pr " +
                "  JOIN purchase_return_item pri ON pr.id = pri.return_id AND pr.tenant_id = pri.tenant_id " +
                "  WHERE pr.return_date >= ? AND pr.return_date <= ? AND pr.tenant_id = ? " +
                "    AND COALESCE(pr.financial_impact_applied, FALSE) = TRUE " +
                ") SELECT * FROM purchase_rows";

        BigDecimal totalPurchase = BigDecimal.ZERO;
        BigDecimal itcAvailable = BigDecimal.ZERO;
        BigDecimal itcReversed = BigDecimal.ZERO;
        BigDecimal totalCgst = BigDecimal.ZERO;
        BigDecimal totalSgst = BigDecimal.ZERO;
        BigDecimal totalIgst = BigDecimal.ZERO;

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(itcSql)) {
            ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.setTimestamp(4, Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(5, Timestamp.valueOf(end.atTime(23, 59, 59)));
            ps.setInt(6, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal taxableValue = JdbcUtil.safeGetBigDecimal(rs, "taxable_value");
                    BigDecimal cgst = JdbcUtil.safeGetBigDecimal(rs, "cgst_amount");
                    BigDecimal sgst = JdbcUtil.safeGetBigDecimal(rs, "sgst_amount");
                    BigDecimal igst = JdbcUtil.safeGetBigDecimal(rs, "igst_amount");
                    String itcClaimStatus = JdbcUtil.safeGetString(rs, "itc_claim_status");
                    String storedEligibility = JdbcUtil.safeGetString(rs, "stored_itc_eligibility");
                    boolean isReverseCharge = JdbcUtil.safeGetBoolean(rs, "is_reverse_charge");
                    String reconciliationStatus = JdbcUtil.safeGetString(rs, "recon_status");
                    String finalStatus = resolveItcEligibility(itcClaimStatus, storedEligibility, isReverseCharge, reconciliationStatus);

                    totalPurchase = totalPurchase.add(taxableValue);

                    if ("ELIGIBLE".equals(finalStatus) || "RCM".equals(finalStatus)) {
                        itcAvailable = itcAvailable.add(cgst.abs()).add(sgst.abs()).add(igst.abs());
                        totalCgst = totalCgst.add(cgst);
                        totalSgst = totalSgst.add(sgst);
                        totalIgst = totalIgst.add(igst);
                    } else if ("REVERSED".equals(finalStatus)) {
                        itcReversed = itcReversed.add(cgst.abs()).add(sgst.abs()).add(igst.abs());
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error getting ITC overall summary", e);
        }

        summary.put("itc_available", itcAvailable);
        summary.put("total_purchase", totalPurchase);
        summary.put("itc_reversed", itcReversed);
        summary.put("total_cgst", totalCgst);
        summary.put("total_sgst", totalSgst);
        summary.put("total_igst", totalIgst);

        if (!summary.isEmpty()) {
            QueryResultCache.getInstance().put(cacheKey, summary, 300); // 5 mins
        }
        return summary;
    }

    public List<Map<String, Object>> getSlabWiseSalesRegister(LocalDate start, LocalDate end) {
        List<Map<String, Object>> reports = new ArrayList<>();
        // FIX GAP 4: Include return rows as negative entries for audit completeness
        String sql = "SELECT invoice_no, invoice_date, customer_name, rate," +
                     "  taxable_amount, cgst_amount, sgst_amount, igst_amount, total_tax, cess_amount, total_value," +
                     "  sales_invoice_id, doc_type FROM (" +
                     "  SELECT sinv.invoice_no, sinv.invoice_date, c.name as customer_name," +
                     "    si.tax_percent as rate," +
                     "    SUM(si.taxable_value) as taxable_amount," +
                     "    SUM(si.cgst_amount) as cgst_amount," +
                     "    SUM(si.sgst_amount) as sgst_amount," +
                     "    SUM(si.igst_amount) as igst_amount," +
                     "    SUM(si.tax_amount) as total_tax, SUM(COALESCE(si.cess_amount, 0)) as cess_amount," +
                     "    SUM(si.net_amount) as total_value," +
                     "    sinv.id as sales_invoice_id, 'INVOICE' AS doc_type" +
                     "  FROM sales_item si" +
                     "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id" +
                     "  LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id" +
                     "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ?" +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ?" +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled')" +
                     "  GROUP BY sinv.id, sinv.invoice_no, sinv.invoice_date, c.name, si.tax_percent" +
                     "  UNION ALL" +
                     "  SELECT sr.return_no AS invoice_no, sr.return_date AS invoice_date," +
                     "    c.name as customer_name, sri.tax_percent as rate," +
                     "    -SUM(sri.taxable_value) as taxable_amount," +
                     "    -SUM(sri.cgst_amount) as cgst_amount," +
                     "    -SUM(sri.sgst_amount) as sgst_amount," +
                     "    -SUM(sri.igst_amount) as igst_amount," +
                     "    -SUM(sri.tax_amount) as total_tax, -SUM(COALESCE(sri.cess_amount, 0)) as cess_amount," +
                     "    -SUM(sri.net_amount) as total_value," +
                     "    sr.id AS sales_invoice_id, 'RETURN' AS doc_type" +
                     "  FROM sales_return_item sri" +
                     "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id" +
                     "  JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id" +
                     "  LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id" +
                     "  WHERE sr.return_date >= ? AND sr.return_date <= ?" +
                     "    AND sr.tenant_id = ? AND sri.tenant_id = ?" +
                     "  GROUP BY sr.id, sr.return_no, sr.return_date, c.name, sri.tax_percent" +
                     ") combined ORDER BY invoice_date DESC, invoice_no DESC, rate";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
            // Sales params
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            // Return params
            ps.setTimestamp(5, startTs);
            ps.setTimestamp(6, endTs);
            ps.setInt(7, tenantId);
            ps.setInt(8, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("invoice_no", rs.getString("invoice_no"));
                    map.put("invoice_date", rs.getTimestamp("invoice_date").toLocalDateTime().toLocalDate());
                    map.put("customer_name", rs.getString("customer_name") != null ? rs.getString("customer_name") : "Walk-in");
                    map.put("rate", JdbcUtil.safeGetBigDecimal(rs, "rate"));
                    map.put("doc_type", JdbcUtil.safeGetString(rs, "doc_type"));
                    map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_amount"));

                    BigDecimal cgst = JdbcUtil.safeGetBigDecimal(rs, "cgst_amount");
                    BigDecimal sgst = JdbcUtil.safeGetBigDecimal(rs, "sgst_amount");
                    BigDecimal igst = JdbcUtil.safeGetBigDecimal(rs, "igst_amount");

                    logIntraStateCgstSgstMismatchIfAny(igst, cgst, sgst, "getSlabWiseSalesRegister");

                    map.put("cgst", cgst);
                    map.put("sgst", sgst);
                    map.put("igst", igst);
                    BigDecimal cess = JdbcUtil.safeGetBigDecimal(rs, "cess_amount");
                    map.put("cess", cess);
                    map.put("total_tax", cgst.add(sgst).add(igst).add(cess));
                    map.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    map.put("id", rs.getInt("sales_invoice_id"));
                    reports.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating Slab-wise Sales Register", e);
        }
        return reports;
    }

    public int getGSTR1ReportCount(LocalDate start, LocalDate end) {
        prepareGstr1CacheIfNeeded(start, end);
        String sql = "SELECT COUNT(*) FROM gstr1_materialized_cache WHERE tenant_id = ? AND period_start = ? AND period_end = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting GSTR-1 records from cache", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getGSTR1Report(LocalDate start, LocalDate end) {
        int totalCount = getGSTR1ReportCount(start, end);
        if (totalCount <= 0) {
            return new ArrayList<>();
        }
        return getGSTR1ReportPage(start, end, 0, totalCount);
    }

    public List<Map<String, Object>> getGSTR1ReportPage(LocalDate start, LocalDate end, int offset, int limit) {
        prepareGstr1CacheIfNeeded(start, end);
        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = "SELECT * FROM gstr1_materialized_cache WHERE tenant_id = ? AND period_start = ? AND period_end = ?" +
                " ORDER BY CASE section " +
                "   WHEN 'B2B' THEN 1 WHEN 'EXP' THEN 2 WHEN 'B2CL' THEN 3 WHEN 'B2CS' THEN 4 " +
                "   WHEN 'CDNR' THEN 5 WHEN 'CDNUR' THEN 6 " +
                "   WHEN 'NIL_RATED' THEN 7 WHEN 'EXEMPT' THEN 8 WHEN 'NON_GST' THEN 9 " +
                "   WHEN 'DOC' THEN 10 ELSE 11 END, " +
                " invoice_date DESC NULLS LAST, invoice_no DESC, pos_state_code, rate " +
                " LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            ps.setInt(4, limit);
            ps.setInt(5, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    reports.add(mapGstResultSet(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-1 report page from cache", e);
        }
        return reports;
    }

    public long streamGSTR1Report(LocalDate start, LocalDate end, int fetchSize,
                                  StreamingJdbcTemplate.RowHandler rowHandler) throws Exception {
        prepareGstr1CacheIfNeeded(start, end);
        String sql = "SELECT * FROM gstr1_materialized_cache WHERE tenant_id = ? AND period_start = ? AND period_end = ?" +
                " ORDER BY CASE section " +
                "   WHEN 'B2B' THEN 1 WHEN 'EXP' THEN 2 WHEN 'B2CL' THEN 3 WHEN 'B2CS' THEN 4 " +
                "   WHEN 'CDNR' THEN 5 WHEN 'CDNUR' THEN 6 " +
                "   WHEN 'NIL_RATED' THEN 7 WHEN 'EXEMPT' THEN 8 WHEN 'NON_GST' THEN 9 " +
                "   WHEN 'DOC' THEN 10 ELSE 11 END, " +
                " invoice_date DESC NULLS LAST, invoice_no DESC, pos_state_code, rate";

        return StreamingJdbcTemplate.streamQuery(sql, ps -> {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
        }, rowHandler, new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    public int getHSNSummaryCount(LocalDate start, LocalDate end) {
        String sql = "SELECT COUNT(*) FROM (" + buildHsnSummaryQuery() + ") AS hsn_count";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            // Bind parameters for BOTH parts of the UNION ALL query (sales and returns)
            bindHsnSummaryParameters(ps, start, end);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting HSN summary records", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getHSNSummary(LocalDate start, LocalDate end) {
        int totalCount = getHSNSummaryCount(start, end);
        if (totalCount <= 0) {
            return new ArrayList<>();
        }
        return getHSNSummaryPage(start, end, 0, totalCount);
    }

    public List<Map<String, Object>> getHSNSummaryPage(LocalDate start, LocalDate end, int offset, int limit) {
        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = buildHsnSummaryQuery() + " ORDER BY classification ASC, hsn_code ASC LIMIT ? OFFSET ?";

        benchmarkQuery("HSN Summary", sql, ps -> {
            int idx = bindHsnSummaryParameters(ps, start, end);
            ps.setInt(idx++, limit);
            ps.setInt(idx, offset);
        });

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = bindHsnSummaryParameters(ps, start, end);
            ps.setInt(idx++, limit);
            ps.setInt(idx, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    String rawHsn = JdbcUtil.safeGetString(rs, "hsn_code");
                    String normalizedHsn = HsnMasterDAO.normalizeHsnCode(rawHsn);
                    String reportHsn = normalizedHsn.isBlank() ? "UNSPECIFIED" : normalizedHsn;
                    map.put("classification", JdbcUtil.safeGetString(rs, "classification"));
                    map.put("hsn", reportHsn);
                    map.put("hsn_description", resolveHsnDescription(reportHsn, JdbcUtil.safeGetInt(rs, "item_count")));
                    map.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    map.put("uqc", JdbcUtil.safeGetString(rs, "uqc"));
                    map.put("unit_qty", JdbcUtil.safeGetBigDecimal(rs, "unit_qty"));
                    map.put("total_pieces", JdbcUtil.safeGetBigDecimal(rs, "total_pieces"));
                    map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
                    map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
                    map.put("igst", JdbcUtil.safeGetBigDecimal(rs, "total_igst"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("total", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    map.put("cess_amount", JdbcUtil.safeGetBigDecimal(rs, "total_cess"));

                    reports.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating HSN summary page", e);
        }
        return reports;
    }

    public long streamHSNSummary(LocalDate start, LocalDate end, int fetchSize,
                                 StreamingJdbcTemplate.RowHandler rowHandler) throws Exception {
        String sql = buildHsnSummaryQuery() + " ORDER BY classification ASC, hsn_code ASC";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> bindHsnSummaryParameters(ps, start, end),
                rowHandler, new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    private String resolveHsnDescription(String reportHsn, int itemCount) {
        if (reportHsn == null || reportHsn.isBlank() || "UNSPECIFIED".equalsIgnoreCase(reportHsn)) {
            return "HSN not maintained in item master";
        }

        HsnMasterDAO.HsnCode match = hsnMasterDAO.findByCode(reportHsn);
        if (match != null && match.getDescription() != null && !match.getDescription().isBlank()) {
            return match.getDescription().replaceAll("(?i)&#xA0;|#A0;|&#x20;", " ").replaceAll("\\s+", " ").trim();
        }

        return itemCount > 1
                ? "Multiple items mapped under HSN " + reportHsn + " - verify exact classification"
                : "Goods mapped under HSN " + reportHsn + " - verify exact classification";
    }

    private Map<String, Object> mapGstResultSet(ResultSet rs) throws SQLException {
        Map<String, Object> map = new java.util.LinkedHashMap<>();
        map.put("section", JdbcUtil.safeGetString(rs, "section"));
        map.put("invoice_no", JdbcUtil.safeGetString(rs, "invoice_no"));
        map.put("invoice_date", rs.getDate("invoice_date") != null ? rs.getDate("invoice_date").toLocalDate() : null);
        map.put("gstin", JdbcUtil.safeGetString(rs, "gstin"));
        map.put("recipient_name", JdbcUtil.safeGetString(rs, "recipient_name"));
        map.put("pos_state", JdbcUtil.safeGetString(rs, "pos_state_code"));   // Display key
        map.put("supply_nature", JdbcUtil.safeGetString(rs, "supply_nature")); // INTRA/INTER
        map.put("rate", JdbcUtil.safeGetBigDecimal(rs, "rate"));
        map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "taxable_value"));
        map.put("total_cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
        map.put("total_sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
        map.put("total_igst", JdbcUtil.safeGetBigDecimal(rs, "total_igst"));
        map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
        map.put("total_value", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
        map.put("total_invoice_value", JdbcUtil.safeGetBigDecimal(rs, "total_invoice_value"));
        map.put("reverse_charge", rs.getBoolean("reverse_charge") ? "Y" : "N"); // String for UI display
        map.put("invoice_type", JdbcUtil.safeGetString(rs, "invoice_type"));
        map.put("document_type", JdbcUtil.safeGetString(rs, "document_type"));
        // Credit/Debit Note specific fields
        map.put("original_invoice_no", JdbcUtil.safeGetString(rs, "original_invoice_no"));
        map.put("original_invoice_date", rs.getDate("original_invoice_date") != null
                ? rs.getDate("original_invoice_date").toLocalDate() : null);
        // Document summary fields
        map.put("document_count", rs.getInt("document_count"));
        map.put("cess_amount", JdbcUtil.safeGetBigDecimal(rs, "cess_amount"));
        return map;
    }


    private int bindHsnSummaryParameters(PreparedStatement ps, LocalDate start, LocalDate end) throws SQLException {
        Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
        Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
        int tenantId = TenantContext.getCurrentTenantId();

        int idx = 1;
        // Bind for Sales part
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);

        // Bind for Returns part
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);

        return idx;
    }

    private int bindBasicDateRange(PreparedStatement ps, LocalDate start, LocalDate end) throws SQLException {
        ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
        ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
        ps.setInt(3, TenantContext.getCurrentTenantId());
        ps.setInt(4, TenantContext.getCurrentTenantId());
        return 5;
    }

    public void invalidateGstr1Cache(LocalDate start, LocalDate end) {
        int tenantId = TenantContext.getCurrentTenantId();
        String deleteSql = "DELETE FROM gstr1_materialized_cache WHERE tenant_id = ? AND period_start = ? AND period_end = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(deleteSql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error clearing GSTR-1 cache", e);
        }
    }

    private void prepareGstr1CacheIfNeeded(LocalDate start, LocalDate end) {
        int tenantId = TenantContext.getCurrentTenantId();

        String checkSql = "SELECT COUNT(*) FROM gstr1_materialized_cache " +
                "WHERE tenant_id = ? AND period_start = ? AND period_end = ? " +
                "AND created_at > CURRENT_TIMESTAMP - INTERVAL '5 minutes'";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(checkSql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    return; // Cache is fresh
                }
            }
        } catch (SQLException e) {
            logger.warn("Error checking GSTR-1 cache, will regenerate", e);
        }

        invalidateGstr1Cache(start, end);

        String insertSql = "INSERT INTO gstr1_materialized_cache (tenant_id, period_start, period_end, " +
                "section, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "taxable_value, total_cgst, total_sgst, total_igst, total_tax, total_value, total_invoice_value, " +
                "reverse_charge, invoice_type, document_type, original_invoice_no, original_invoice_date, " +
                "document_count, cess_amount) " +
                "SELECT ?, ?, ?, section, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "taxable_value, total_cgst, total_sgst, total_igst, total_tax, total_value, total_invoice_value, " +
                "reverse_charge, invoice_type, document_type, original_invoice_no, original_invoice_date, " +
                "document_count, cess_amount FROM (" + buildGstr1PreparedRowsQuery() + ") AS final_data";

        benchmarkQuery("GSTR-1 Materialization", insertSql, ps -> {
            ps.setInt(1, tenantId);
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            bindGstr1QueryParameters(ps, start, end, 4);
        });

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(insertSql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, java.sql.Date.valueOf(start));
            ps.setDate(3, java.sql.Date.valueOf(end));
            bindGstr1QueryParameters(ps, start, end, 4);
            int rows = ps.executeUpdate();
            logger.info("Materialized {} rows into GSTR-1 cache for period {} to {}", rows, start, end);
        } catch (SQLException e) {
            logger.error("Error populating GSTR-1 cache", e);
        }
    }

    private int bindGstr1QueryParameters(PreparedStatement ps, LocalDate start, LocalDate end) throws SQLException {
        return bindGstr1QueryParameters(ps, start, end, 1);
    }

    private int bindGstr1QueryParameters(PreparedStatement ps, LocalDate start, LocalDate end, int startIdx) throws SQLException {
        CompanySettings settings = companySettingsDAO.getSettings();
        String companyStateCode = settings != null && settings.getStateCode() != null ? settings.getStateCode().trim() : "";

        int idx = startIdx;
        Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
        Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
        int tenantId = TenantContext.getCurrentTenantId();

        // invoice_source
        ps.setString(idx++, companyStateCode);
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);

        // invoice_rate_base
        ps.setString(idx++, companyStateCode);

        // prepared_rows (threshold parameters)
        ps.setDate(idx++, java.sql.Date.valueOf(B2CL_THRESHOLD_CHANGE_DATE));
        ps.setBigDecimal(idx++, B2CL_THRESHOLD_CURRENT);
        ps.setBigDecimal(idx++, B2CL_THRESHOLD_OLD);

        // return_note_base
        ps.setString(idx++, companyStateCode);
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);
        ps.setInt(idx++, tenantId);

        // prepared_notes
        ps.setString(idx++, companyStateCode);
        ps.setString(idx++, companyStateCode);

        // prepared_notes (threshold parameters)
        ps.setDate(idx++, java.sql.Date.valueOf(B2CL_THRESHOLD_CHANGE_DATE));
        ps.setBigDecimal(idx++, B2CL_THRESHOLD_CURRENT);
        ps.setBigDecimal(idx++, B2CL_THRESHOLD_OLD);

        // document_summary
        // 1. Sales Invoice section
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);

        // 2. Sales Return (Credit Note) section
        ps.setTimestamp(idx++, startTs);
        ps.setTimestamp(idx++, endTs);
        ps.setInt(idx++, tenantId);

        return idx;
    }

    private String buildGstr1PreparedRowsQuery() {
        return "WITH invoice_source AS (" +
                " SELECT sinv.id AS sales_invoice_id, sinv.invoice_no, sinv.invoice_date::date AS invoice_date, sinv.net_amount, " +
                "   COALESCE(NULLIF(sinv.supply_type, ''), 'REGULAR') AS supply_type, " +
                "   COALESCE(sinv.is_reverse_charge, FALSE) AS reverse_charge, " +
                "   COALESCE(NULLIF(sinv.document_type, ''), 'INV') AS document_type, " +
                "   COALESCE(NULLIF(c.gst_no, ''), '') AS gstin, " +
                "   COALESCE(NULLIF(c.legal_name, ''), NULLIF(c.name, ''), 'Unregistered Customer') AS recipient_name, " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "       CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END) AS pos_state_code, " +
                "   COALESCE(si.tax_percent, 0) AS rate, " +
                "   COALESCE(NULLIF(si.gst_supply_category, ''), NULLIF(t.tax_type, ''), 'TAXABLE') AS gst_supply_category, " +
                "   COALESCE(si.taxable_value, 0) AS taxable_value, " +
                "   COALESCE(si.cgst_amount, 0) AS cgst_amount, COALESCE(si.sgst_amount, 0) AS sgst_amount, COALESCE(si.igst_amount, 0) AS igst_amount, COALESCE(si.tax_amount, 0) AS tax_amount, " +
                "   COALESCE(si.cess_amount, 0) AS line_cess, " +
                "   COALESCE(sinv.is_amendment, FALSE) AS is_amendment, sinv.original_invoice_no, sinv.original_invoice_date::date AS original_invoice_date, " +
                "   CASE " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('SEZ_WP','SEZWP','SEZ_WITH_PAYMENT','SEZ WITH PAYMENT') THEN 'SEZWP' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('SEZ_WOP','SEZWOP','SEZ_WITHOUT_PAYMENT','SEZ WITHOUT PAYMENT') THEN 'SEZWOP' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('DE','DEEMED_EXPORT','DEEMED EXPORT') THEN 'DE' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('EXPORT_WP','EXPORTWP','EXPWP','EXPORT_WITH_PAYMENT','EXPORT WITH PAYMENT') THEN 'EXPWP' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('EXPORT_WOP','EXPORTWOP','EXPWOP','EXPORT_WITHOUT_PAYMENT','EXPORT WITHOUT PAYMENT') THEN 'EXPWOP' " +
                "     ELSE 'REGULAR' END AS invoice_type " +
                " FROM sales_item si " +
                " JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                " LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                " LEFT JOIN tax t ON i.tax_id = t.id AND t.tenant_id = i.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "   AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "   AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                "), invoice_rate_base AS (" +
                " SELECT sales_invoice_id, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, gst_supply_category, " +
                "   CASE WHEN COALESCE(pos_state_code, '') = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   bool_or(reverse_charge) AS reverse_charge, MAX(document_type) AS document_type, MAX(invoice_type) AS invoice_type, " +
                "   rate, ROUND(COALESCE(SUM(taxable_value), 0), 2) AS taxable_value, ROUND(COALESCE(SUM(cgst_amount), 0), 2) AS total_cgst, " +
                "   ROUND(COALESCE(SUM(sgst_amount), 0), 2) AS total_sgst, ROUND(COALESCE(SUM(igst_amount), 0), 2) AS total_igst, ROUND(COALESCE(SUM(tax_amount), 0), 2) AS total_tax, " +
                "   ROUND(COALESCE(SUM(line_cess), 0), 2) AS cess_amount, " +
                "   ROUND(COALESCE(SUM(taxable_value + tax_amount + line_cess), 0), 2) AS row_total_value, ROUND(COALESCE(MAX(net_amount), 0), 2) AS total_invoice_value, " +
                "   bool_or(is_amendment) AS is_amendment, MAX(original_invoice_no) AS original_invoice_no, MAX(original_invoice_date) AS original_invoice_date " +
                " FROM invoice_source " +
                " GROUP BY sales_invoice_id, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, gst_supply_category, rate" +
                "), prepared_rows AS (" +
                " SELECT sales_invoice_id, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "   taxable_value, total_cgst, total_sgst, total_igst, total_tax, cess_amount, row_total_value, total_invoice_value, reverse_charge, document_type, " +
                "   original_invoice_no, original_invoice_date, invoice_type, 1 AS document_count, " +
                "   CASE " +
                "     WHEN invoice_type IN ('EXPWP', 'EXPWOP') THEN CASE WHEN is_amendment THEN 'EXPA' ELSE 'EXP' END " +
                "     WHEN gstin <> '' THEN CASE WHEN is_amendment THEN 'B2BA' ELSE 'B2B' END " +
                "     WHEN supply_nature = 'INTER' AND total_invoice_value > " +
                "       CASE WHEN invoice_date >= ? THEN ? ELSE ? END THEN CASE WHEN is_amendment THEN 'B2CLA' ELSE 'B2CL' END " +
                "     ELSE CASE WHEN is_amendment THEN 'B2CSA' ELSE 'B2CS' END " +
                "   END AS section " +
                "FROM invoice_rate_base WHERE UPPER(COALESCE(gst_supply_category, 'TAXABLE')) = 'TAXABLE'" +
                "), non_taxable_summary AS (" +
                " SELECT CASE UPPER(gst_supply_category) " +
                "     WHEN 'NIL_RATED' THEN 'NIL_RATED' " +
                "     WHEN 'EXEMPT' THEN 'EXEMPT' " +
                "     ELSE 'NON_GST' END AS section, " +
                "   pos_state_code, supply_nature, COUNT(DISTINCT sales_invoice_id) AS document_count, " +
                "   COALESCE(SUM(taxable_value), 0) AS taxable_value, COALESCE(SUM(row_total_value), 0) AS total_value " +
                " FROM invoice_rate_base " +
                " WHERE UPPER(COALESCE(gst_supply_category, 'TAXABLE')) <> 'TAXABLE' " +
                " GROUP BY gst_supply_category, pos_state_code, supply_nature" +
                "), invoice_document_profile AS (" +
                " SELECT sales_invoice_id, " +
                "   SUM(CASE WHEN UPPER(COALESCE(gst_supply_category, 'TAXABLE')) = 'TAXABLE' THEN 1 ELSE 0 END) AS taxable_lines, " +
                "   SUM(CASE WHEN UPPER(COALESCE(gst_supply_category, 'TAXABLE')) <> 'TAXABLE' THEN 1 ELSE 0 END) AS non_taxable_lines " +
                " FROM invoice_rate_base " +
                " GROUP BY sales_invoice_id" +
                "), return_note_base AS (" +
                " SELECT sr.id AS sales_return_id, sr.return_no AS note_no, sr.return_date::date AS note_date, " +
                "   sinv.invoice_no AS original_invoice_no, sinv.invoice_date::date AS original_invoice_date, sinv.net_amount AS original_net_amount, " +
                "   COALESCE(NULLIF(sinv.supply_type, ''), 'REGULAR') AS supply_type, " +
                "   COALESCE(sinv.is_reverse_charge, FALSE) AS reverse_charge, " +
                "   COALESCE(NULLIF(sinv.document_type, ''), 'INV') AS document_type, " +
                "   COALESCE(NULLIF(c.gst_no, ''), '') AS gstin, " +
                "   COALESCE(NULLIF(c.legal_name, ''), NULLIF(c.name, ''), 'Unregistered Customer') AS recipient_name, " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "       CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END) AS pos_state_code, " +
                "   COALESCE(sri.tax_percent, 0) AS rate, " +
                "   COALESCE(NULLIF(sri.gst_supply_category, ''), NULLIF(t.tax_type, ''), 'TAXABLE') AS gst_supply_category, " +
                "   ROUND(COALESCE(SUM(sri.taxable_value), 0), 2) AS taxable_value, " +
                "   ROUND(COALESCE(SUM(sri.cgst_amount), 0), 2) AS total_cgst, ROUND(COALESCE(SUM(sri.sgst_amount), 0), 2) AS total_sgst, ROUND(COALESCE(SUM(sri.igst_amount), 0), 2) AS total_igst, " +
                "   ROUND(COALESCE(SUM(sri.tax_amount), 0), 2) AS total_tax, ROUND(COALESCE(SUM(sri.cess_amount), 0), 2) AS cess_amount, ROUND(COALESCE(SUM(sri.net_amount), 0), 2) AS total_value, " +
                "   CASE " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('SEZ_WP','SEZWP','SEZ_WITH_PAYMENT','SEZ WITH PAYMENT') THEN 'SEZWP' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('SEZ_WOP','SEZWOP','SEZ_WITHOUT_PAYMENT','SEZ WITHOUT PAYMENT') THEN 'SEZWOP' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('DE','DEEMED_EXPORT','DEEMED EXPORT') THEN 'DE' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('EXPORT_WP','EXPORTWP','EXPWP','EXPORT_WITH_PAYMENT','EXPORT WITH PAYMENT') THEN 'EXPWP' " +
                "     WHEN UPPER(COALESCE(sinv.supply_type, '')) IN ('EXPORT_WOP','EXPORTWOP','EXPWOP','EXPORT_WITHOUT_PAYMENT','EXPORT WITHOUT PAYMENT') THEN 'EXPWOP' " +
                "     ELSE 'REGULAR' END AS invoice_type " +
                " FROM sales_return_item sri " +
                " JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                " JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id " +
                " LEFT JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id " +
                " LEFT JOIN tax t ON i.tax_id = t.id AND t.tenant_id = i.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sr.return_date >= ? AND sr.return_date <= ? " +
                "   AND sr.tenant_id = ? AND sri.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                " GROUP BY sr.id, sr.return_no, sr.return_date::date, sinv.invoice_no, sinv.invoice_date::date, sinv.net_amount, sinv.supply_type, sinv.is_reverse_charge, sinv.document_type, " +
                "   c.gst_no, c.legal_name, c.name, sinv.place_of_supply_state_code, c.state_code, " +
                "   sri.tax_percent, sri.gst_supply_category, t.tax_type" +
                "), prepared_notes AS (" +
                " SELECT sales_return_id AS sales_invoice_id, note_no AS invoice_no, note_date AS invoice_date, original_invoice_no, original_invoice_date, reverse_charge, document_type, invoice_type, " +
                "   gstin, recipient_name, pos_state_code, " +
                "   CASE WHEN COALESCE(pos_state_code, '') = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   rate, taxable_value, total_cgst, total_sgst, total_igst, total_tax, cess_amount, total_value, " +
                "   CASE " +
                "     WHEN gstin <> '' THEN 'CDNR' " +
                "     WHEN (COALESCE(pos_state_code, '') <> ? AND original_net_amount > " +
                "       CASE WHEN original_invoice_date >= ? THEN ? ELSE ? END) THEN 'CDNUR' " +
                "     ELSE 'B2CS_RETURN' END AS section " +
                " FROM return_note_base" +
                "), document_summary AS (" +
                " SELECT CASE " +
                "     WHEN COALESCE(idp.taxable_lines, 0) = 0 AND COALESCE(idp.non_taxable_lines, 0) > 0 THEN 'Bill of Supply' " +
                "     ELSE 'Tax Invoice' END AS document_category, " +
                "   MIN(sinv.invoice_no) AS from_no, MAX(sinv.invoice_no) AS to_no, " +
                "   COUNT(*) AS total_docs, " +
                "   SUM(CASE WHEN COALESCE(sinv.status, 'Active') = 'Cancelled' THEN 1 ELSE 0 END) AS cancelled_docs, " +
                "   COUNT(*) - SUM(CASE WHEN COALESCE(sinv.status, 'Active') = 'Cancelled' THEN 1 ELSE 0 END) AS net_docs " +
                " FROM sales_invoice sinv " +
                " LEFT JOIN invoice_document_profile idp ON idp.sales_invoice_id = sinv.id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? AND sinv.tenant_id = ? " +
                " GROUP BY CASE " +
                "     WHEN COALESCE(idp.taxable_lines, 0) = 0 AND COALESCE(idp.non_taxable_lines, 0) > 0 THEN 'Bill of Supply' " +
                "     ELSE 'Tax Invoice' END " +
                " UNION ALL " +
                " SELECT 'Credit Note' AS document_category, MIN(return_no) AS from_no, MAX(return_no) AS to_no, " +
                "   COUNT(*) AS total_docs, 0 AS cancelled_docs, COUNT(*) AS net_docs " +
                " FROM sales_return " +
                " WHERE return_date >= ? AND return_date <= ? AND tenant_id = ? " +
                ") " +
                "SELECT section, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "       taxable_value, total_cgst, total_sgst, total_igst, total_tax, cess_amount, row_total_value AS total_value, total_invoice_value, 1 AS document_count, " +
                "       reverse_charge, document_type, invoice_type, original_invoice_no, original_invoice_date, sales_invoice_id " +
                "FROM prepared_rows WHERE section IN ('B2B', 'B2CL', 'B2BA', 'B2CLA') " +
                "UNION ALL " +
                "SELECT CASE WHEN section = 'B2CSA' THEN 'B2CSA' ELSE 'B2CS' END AS section, 'SUMMARY' AS invoice_no, MAX(invoice_date) AS invoice_date, 'URP' AS gstin, " +
                "       'B2C Small Supplies' AS recipient_name, pos_state_code, supply_nature, rate, " +
                "       SUM(taxable_value) AS taxable_value, SUM(total_cgst) AS total_cgst, SUM(total_sgst) AS total_sgst, SUM(total_igst) AS total_igst, SUM(total_tax) AS total_tax, SUM(cess_amount) AS cess_amount, SUM(total_value) AS total_value, SUM(total_value) AS total_invoice_value, SUM(document_count) AS document_count, " +
                "       FALSE AS reverse_charge, 'INV' AS document_type, 'REGULAR' AS invoice_type, NULL AS original_invoice_no, NULL AS original_invoice_date, NULL AS sales_invoice_id " +
                "FROM (" +
                "  SELECT section, invoice_date, pos_state_code, supply_nature, rate, taxable_value, total_cgst, total_sgst, total_igst, total_tax, cess_amount, row_total_value AS total_value, document_count " +
                "  FROM prepared_rows WHERE section IN ('B2CS', 'B2CSA') " +
                "  UNION ALL " +
                "  SELECT section, invoice_date, pos_state_code, supply_nature, rate, -taxable_value, -total_cgst, -total_sgst, -total_igst, -total_tax, -cess_amount, -total_value, 0 AS document_count " +
                "  FROM prepared_notes WHERE section = 'B2CS_RETURN'" +
                ") b2cs_net " +
                "GROUP BY CASE WHEN section = 'B2CSA' THEN 'B2CSA' ELSE 'B2CS' END, pos_state_code, supply_nature, rate " +
                "UNION ALL " +
                "SELECT section, invoice_no, invoice_date, gstin, recipient_name, pos_state_code, supply_nature, rate, " +
                "       taxable_value, total_cgst, total_sgst, total_igst, total_tax, cess_amount, total_value, total_value AS total_invoice_value, 1 AS document_count, " +
                "       reverse_charge, document_type, invoice_type, original_invoice_no, original_invoice_date, sales_invoice_id " +
                "FROM prepared_notes WHERE section IN ('CDNR', 'CDNUR') " +
                "UNION ALL " +
                "SELECT section, 'SUMMARY' AS invoice_no, (SELECT MIN(invoice_date) FROM prepared_rows) AS invoice_date, '' AS gstin, " +
                "       CASE section WHEN 'NIL_RATED' THEN 'Nil Rated Supplies' WHEN 'EXEMPT' THEN 'Exempt Supplies' ELSE 'Non-GST Supplies' END AS recipient_name, " +
                "       pos_state_code, supply_nature, 0::numeric AS rate, taxable_value, 0::numeric AS total_cgst, 0::numeric AS total_sgst, 0::numeric AS total_igst, 0::numeric AS total_tax, 0::numeric AS cess_amount, total_value, total_value AS total_invoice_value, document_count " +
                "       , FALSE AS reverse_charge, 'INV' AS document_type, 'REGULAR' AS invoice_type, NULL::text AS original_invoice_no, NULL::date AS original_invoice_date, NULL::int AS sales_invoice_id " +
                "FROM non_taxable_summary " +
                "UNION ALL " +
                "SELECT 'DOC' AS section, document_category AS invoice_no, (SELECT MIN(invoice_date) FROM prepared_rows) AS invoice_date, '' AS gstin, " +
                "       COALESCE(from_no, '-') || ' -> ' || COALESCE(to_no, '-') AS recipient_name, '' AS pos_state_code, " +
                "       'Total ' || total_docs || ' | Cancelled ' || cancelled_docs AS supply_nature, 0::numeric AS rate, " +
                "       0::numeric AS taxable_value, 0::numeric AS total_cgst, 0::numeric AS total_sgst, 0::numeric AS total_igst, 0::numeric AS total_tax, 0::numeric AS cess_amount, 0::numeric AS total_value, 0::numeric AS total_invoice_value, " +
                "       net_docs AS document_count, FALSE AS reverse_charge, 'INV' AS document_type, 'REGULAR' AS invoice_type, NULL::text AS original_invoice_no, NULL::date AS original_invoice_date, NULL::int AS sales_invoice_id " +
                "FROM document_summary WHERE total_docs > 0";
    }

    private String buildHsnSummaryQuery() {
        // FIX: HSN Summary now shows NET values by deducting sales returns.
        // Uses a CTE that unions sales_item (positive) with sales_return_item (negative),
        // grouped by the same HSN/classification/UQC key — mirrors the GSTR-3B outward_base pattern.
        return "WITH hsn_base AS (" +
                // ── Sales (positive) ──
                "  SELECT" +
                "    CASE WHEN COALESCE(NULLIF(c.gst_no, ''), '') <> '' THEN 'B2B' ELSE 'B2C' END AS classification," +
                "    COALESCE(NULLIF(regexp_replace(COALESCE(NULLIF(si.hsn_code, ''), i.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED') AS hsn_code," +
                "    i.name AS item_name," +
                "    COALESCE(NULLIF(u.uqc_code, ''), NULLIF(u.unit_code, ''), 'OTH') AS uqc," +
                "    si.item_id," +
                "    (COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0) + (COALESCE(si.loose_quantity, 0)::NUMERIC / NULLIF(COALESCE(si.unit_ratio, 1), 0))) AS unit_qty," +
                "    ((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0) AS total_pieces," +
                "    COALESCE(si.taxable_value, 0) AS taxable_value," +
                "    COALESCE(si.cgst_amount, 0) AS cgst_amount," +
                "    COALESCE(si.sgst_amount, 0) AS sgst_amount," +
                "    COALESCE(si.igst_amount, 0) AS igst_amount," +
                "    COALESCE(si.tax_amount, 0) AS tax_amount," +
                "    COALESCE(si.cess_amount, 0) AS cess_amount," +
                "    COALESCE(si.net_amount, 0) AS net_amount" +
                "  FROM sales_item si" +
                "  JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id" +
                "  LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id" +
                "  LEFT JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id" +
                "  LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id" +
                "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ?" +
                "    AND sinv.tenant_id = ? AND si.tenant_id = ?" +
                "    AND (sinv.status IS NULL OR sinv.status <> 'Cancelled')" +
                "  UNION ALL" +
                // ── Returns (negated) — deduct from HSN totals ──
                "  SELECT" +
                "    CASE WHEN COALESCE(NULLIF(c.gst_no, ''), '') <> '' THEN 'B2B' ELSE 'B2C' END AS classification," +
                "    COALESCE(NULLIF(regexp_replace(COALESCE(NULLIF(si_orig.hsn_code, ''), i.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED') AS hsn_code," +
                "    i.name AS item_name," +
                "    COALESCE(NULLIF(u.uqc_code, ''), NULLIF(u.unit_code, ''), 'OTH') AS uqc," +
                "    sri.item_id," +
                "    -(COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0) + (COALESCE(sri.loose_quantity, 0)::NUMERIC / NULLIF(COALESCE(si_orig.unit_ratio, 1), 0))) AS unit_qty," +
                "    -(((COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0)) * COALESCE(si_orig.unit_ratio, 1)) + COALESCE(sri.loose_quantity, 0)) AS total_pieces," +
                "    -COALESCE(sri.taxable_value, 0) AS taxable_value," +
                "    -COALESCE(sri.cgst_amount, 0) AS cgst_amount," +
                "    -COALESCE(sri.sgst_amount, 0) AS sgst_amount," +
                "    -COALESCE(sri.igst_amount, 0) AS igst_amount," +
                "    -COALESCE(sri.tax_amount, 0) AS tax_amount," +
                "    -COALESCE(sri.cess_amount, 0) AS cess_amount," +
                "    -COALESCE(sri.net_amount, 0) AS net_amount" +
                "  FROM sales_return_item sri" +
                "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id" +
                "  JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id" +
                "  LEFT JOIN sales_item si_orig ON si_orig.id = sri.sales_item_id AND si_orig.tenant_id = sri.tenant_id" +
                "  LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id" +
                "  LEFT JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id" +
                "  LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id" +
                "  WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ? AND sri.tenant_id = ?" +
                ") " +
                "SELECT" +
                "  classification," +
                "  hsn_code," +
                "  item_name," +
                "  uqc," +
                "  COUNT(DISTINCT item_id) AS item_count," +
                "  COALESCE(SUM(unit_qty), 0) AS unit_qty," +
                "  COALESCE(SUM(total_pieces), 0) AS total_pieces," +
                "  ROUND(COALESCE(SUM(taxable_value), 0), 2) AS total_taxable," +
                "  ROUND(COALESCE(SUM(cgst_amount), 0), 2) AS total_cgst," +
                "  ROUND(COALESCE(SUM(sgst_amount), 0), 2) AS total_sgst," +
                "  ROUND(COALESCE(SUM(igst_amount), 0), 2) AS total_igst," +
                "  ROUND(COALESCE(SUM(tax_amount), 0), 2) AS total_tax," +
                "  ROUND(COALESCE(SUM(cess_amount), 0), 2) AS total_cess," +
                "  ROUND(COALESCE(SUM(net_amount), 0), 2) AS total_value" +
                " FROM hsn_base" +
                " GROUP BY classification, hsn_code, item_name, uqc";
    }

    // ── HSN Inward (Purchase) Summary ──────────────────────────────────

    public int getHsnInwardSummaryCount(LocalDate start, LocalDate end) {
        String sql = "SELECT COUNT(*) FROM (" + buildHsnInwardSummaryQuery() + ") AS hsn_inward_count";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            // Bind parameters for BOTH parts of the UNION ALL query (purchases and returns)
            bindHsnSummaryParameters(ps, start, end);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting HSN inward summary records", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getHsnInwardSummary(LocalDate start, LocalDate end) {
        int totalCount = getHsnInwardSummaryCount(start, end);
        if (totalCount <= 0) return new ArrayList<>();
        return getHsnInwardSummaryPage(start, end, 0, totalCount);
    }

    public List<Map<String, Object>> getHsnInwardSummaryPage(LocalDate start, LocalDate end, int offset, int limit) {
        List<Map<String, Object>> reports = new ArrayList<>();
        String sql = buildHsnInwardSummaryQuery() + " ORDER BY hsn_code ASC, item_name ASC LIMIT ? OFFSET ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int idx = bindHsnSummaryParameters(ps, start, end);
            ps.setInt(idx++, limit);
            ps.setInt(idx, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    String rawHsn = JdbcUtil.safeGetString(rs, "hsn_code");
                    String normalizedHsn = HsnMasterDAO.normalizeHsnCode(rawHsn);
                    String reportHsn = normalizedHsn.isBlank() ? "UNSPECIFIED" : normalizedHsn;
                    map.put("hsn", reportHsn);
                    map.put("hsn_description", resolveHsnDescription(reportHsn, JdbcUtil.safeGetInt(rs, "item_count")));
                    map.put("item_name", JdbcUtil.safeGetString(rs, "item_name"));
                    map.put("uqc", JdbcUtil.safeGetString(rs, "uqc"));
                    map.put("unit_qty", JdbcUtil.safeGetBigDecimal(rs, "unit_qty"));
                    map.put("total_pieces", JdbcUtil.safeGetBigDecimal(rs, "total_pieces"));
                    map.put("taxable_value", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    map.put("cgst", JdbcUtil.safeGetBigDecimal(rs, "total_cgst"));
                    map.put("sgst", JdbcUtil.safeGetBigDecimal(rs, "total_sgst"));
                    map.put("igst", JdbcUtil.safeGetBigDecimal(rs, "total_igst"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("cess_amount", JdbcUtil.safeGetBigDecimal(rs, "total_cess"));
                    map.put("total", JdbcUtil.safeGetBigDecimal(rs, "total_value"));
                    reports.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating HSN inward summary page", e);
        }
        return reports;
    }

    public long streamHsnInwardSummary(LocalDate start, LocalDate end, int fetchSize,
                                       StreamingJdbcTemplate.RowHandler rowHandler) throws Exception {
        String sql = buildHsnInwardSummaryQuery() + " ORDER BY hsn_code ASC, item_name ASC";
        return StreamingJdbcTemplate.streamQuery(sql, ps -> bindHsnSummaryParameters(ps, start, end),
                rowHandler, new StreamingJdbcTemplate.StreamOptions(fetchSize, 0));
    }

    private String buildHsnInwardSummaryQuery() {
        // FIX: HSN Inward Summary now shows NET values by deducting purchase returns.
        // Similar to outward summary, we union purchase_item (positive) and purchase_return_item (negative).
        return "WITH hsn_inward_base AS (" +
                // ── Purchases (positive) ──
                "  SELECT " +
                "    COALESCE(NULLIF(regexp_replace(COALESCE(NULLIF(pi.hsn_code, ''), i.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED') AS hsn_code, " +
                "    COALESCE(NULLIF(u.uqc_code, ''), NULLIF(u.unit_code, ''), 'OTH') AS uqc, " +
                "    i.name AS item_name, " +
                "    pi.item_id, " +
                "    COALESCE(pi.quantity, 0) AS unit_qty, " +
                "    COALESCE(pi.quantity * COALESCE(pi.unit_ratio, 1) + COALESCE(pi.loose_quantity, 0), 0) AS total_pieces, " +
                "    COALESCE(pi.taxable_value, 0) AS taxable_value, " +
                "    COALESCE(pi.cgst_amount, 0) AS cgst_amount, " +
                "    COALESCE(pi.sgst_amount, 0) AS sgst_amount, " +
                "    COALESCE(pi.igst_amount, 0) AS igst_amount, " +
                "    COALESCE(pi.tax_amount, 0) AS tax_amount, " +
                "    COALESCE(pi.cess_amount, 0) AS cess_amount, " +
                "    COALESCE(pi.net_amount, 0) AS net_amount " +
                "  FROM purchase_item pi " +
                "  JOIN purchase_invoice pinv ON pi.purchase_id = pinv.id AND pinv.tenant_id = pi.tenant_id " +
                "  LEFT JOIN item i ON pi.item_id = i.id AND i.tenant_id = pi.tenant_id " +
                "  LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "  WHERE pinv.invoice_date >= ? AND pinv.invoice_date <= ? " +
                "    AND pinv.tenant_id = ? AND pi.tenant_id = ? " +
                "  UNION ALL " +
                // ── Purchase Returns (negated) ──
                "  SELECT " +
                "    COALESCE(NULLIF(regexp_replace(COALESCE(NULLIF(pi_orig.hsn_code, ''), i.hsn_code, ''), '[^0-9]', '', 'g'), ''), 'UNSPECIFIED') AS hsn_code, " +
                "    COALESCE(NULLIF(u.uqc_code, ''), NULLIF(u.unit_code, ''), 'OTH') AS uqc, " +
                "    i.name AS item_name, " +
                "    pri.item_id, " +
                "    -(COALESCE(pri.quantity, 0) + (COALESCE(pri.loose_quantity, 0)::NUMERIC / NULLIF(COALESCE(pi_orig.unit_ratio, 1), 0))) AS unit_qty, " +
                "    -(COALESCE(pri.quantity * COALESCE(pi_orig.unit_ratio, 1) + COALESCE(pri.loose_quantity, 0), 0)) AS total_pieces, " +
                "    -COALESCE(pri.taxable_value, 0) AS taxable_value, " +
                "    -COALESCE(pri.cgst_amount, 0) AS cgst_amount, " +
                "    -COALESCE(pri.sgst_amount, 0) AS sgst_amount, " +
                "    -COALESCE(pri.igst_amount, 0) AS igst_amount, " +
                "    -COALESCE(pri.tax_amount, 0) AS tax_amount, " +
                "    -COALESCE(pri.cess_amount, 0) AS cess_amount, " +
                "    -COALESCE(pri.net_amount, 0) AS net_amount " +
                "  FROM purchase_return_item pri " +
                "  JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "  LEFT JOIN purchase_item pi_orig ON pri.purchase_item_id = pi_orig.id AND pi_orig.tenant_id = pri.tenant_id " +
                "  LEFT JOIN item i ON pri.item_id = i.id AND i.tenant_id = pri.tenant_id " +
                "  LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "  WHERE pr.return_date >= ? AND pr.return_date <= ? " +
                "    AND pr.tenant_id = ? AND pri.tenant_id = ? " +
                ") " +
                "SELECT " +
                "  hsn_code, " +
                "  uqc, " +
                "  item_name, " +
                "  COUNT(DISTINCT item_id) AS item_count, " +
                "  COALESCE(SUM(unit_qty), 0) AS unit_qty, " +
                "  COALESCE(SUM(total_pieces), 0) AS total_pieces, " +
                "  ROUND(COALESCE(SUM(taxable_value), 0), 2) AS total_taxable, " +
                "  ROUND(COALESCE(SUM(cgst_amount), 0), 2) AS total_cgst, " +
                "  ROUND(COALESCE(SUM(sgst_amount), 0), 2) AS total_sgst, " +
                "  ROUND(COALESCE(SUM(igst_amount), 0), 2) AS total_igst, " +
                "  ROUND(COALESCE(SUM(tax_amount), 0), 2) AS total_tax, " +
                "  ROUND(COALESCE(SUM(cess_amount), 0), 2) AS total_cess, " +
                "  ROUND(COALESCE(SUM(net_amount), 0), 2) AS total_value " +
                "FROM hsn_inward_base " +
                "GROUP BY hsn_code, uqc, item_name";
    }


    public List<Map<String, Object>> getGstr1ExempSummary(LocalDate start, LocalDate end) {
        List<Map<String, Object>> rows = new ArrayList<>();
        CompanySettings settings = companySettingsDAO.getSettings();
        String companyStateCode = settings != null && settings.getStateCode() != null ? settings.getStateCode().trim() : "";

        String sql = "WITH invoice_lines AS (" +
                " SELECT " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "     CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END" +
                "   ) AS pos_state_code, " +
                "   CASE WHEN COALESCE(NULLIF(c.gst_no, ''), '') <> '' THEN 'REG' ELSE 'UNREG' END AS recipient_type, " +
                "   CASE WHEN COALESCE(NULLIF(COALESCE(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "     CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END" +
                "   ), ''), '' ) = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   COALESCE(NULLIF(si.gst_supply_category, ''), 'TAXABLE') AS gst_supply_category, " +
                "   COALESCE(si.taxable_value, 0) AS taxable_value " +
                " FROM sales_item si " +
                " JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "   AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                "   AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                " UNION ALL " +
                " SELECT " +
                "   COALESCE(NULLIF(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "     CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END" +
                "   ) AS pos_state_code, " +
                "   CASE WHEN COALESCE(NULLIF(c.gst_no, ''), '') <> '' THEN 'REG' ELSE 'UNREG' END AS recipient_type, " +
                "   CASE WHEN COALESCE(NULLIF(COALESCE(sinv.place_of_supply_state_code, ''), NULLIF(c.state_code, ''), " +
                "     CASE WHEN COALESCE(c.gst_no, '') ~ '^[0-9]{2}' THEN substring(c.gst_no from 1 for 2) ELSE ? END" +
                "   ), ''), '' ) = ? THEN 'INTRA' ELSE 'INTER' END AS supply_nature, " +
                "   COALESCE(NULLIF(sri.gst_supply_category, ''), 'TAXABLE') AS gst_supply_category, " +
                "   -COALESCE(sri.taxable_value, 0) AS taxable_value " +
                " FROM sales_return_item sri " +
                " JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                " JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id " +
                " LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id " +
                " WHERE sr.return_date >= ? AND sr.return_date <= ? " +
                "   AND sr.tenant_id = ? AND sri.tenant_id = ? " +
                "   AND (c.id IS NULL OR c.tenant_id = ?) " +
                "), bucketed AS (" +
                " SELECT supply_nature, recipient_type, " +
                "   SUM(CASE WHEN gst_supply_category = 'NIL_RATED' THEN taxable_value ELSE 0 END) AS nil_value, " +
                "   SUM(CASE WHEN gst_supply_category = 'EXEMPT' THEN taxable_value ELSE 0 END) AS exempt_value, " +
                "   SUM(CASE WHEN gst_supply_category NOT IN ('TAXABLE','NIL_RATED','EXEMPT') THEN taxable_value ELSE 0 END) AS non_gst_value " +
                " FROM invoice_lines " +
                " GROUP BY supply_nature, recipient_type" +
                ") " +
                "SELECT supply_nature, recipient_type, nil_value, exempt_value, non_gst_value FROM bucketed";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
            int idx = 1;
            ps.setString(idx++, companyStateCode);
            ps.setString(idx++, companyStateCode);
            ps.setString(idx++, companyStateCode);
            ps.setTimestamp(idx++, startTs);
            ps.setTimestamp(idx++, endTs);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setString(idx++, companyStateCode);
            ps.setString(idx++, companyStateCode);
            ps.setString(idx++, companyStateCode);
            ps.setTimestamp(idx++, startTs);
            ps.setTimestamp(idx++, endTs);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx, tenantId);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<>();
                    row.put("supply_nature", JdbcUtil.safeGetString(rs, "supply_nature"));
                    row.put("recipient_type", JdbcUtil.safeGetString(rs, "recipient_type"));
                    row.put("nil_value", JdbcUtil.safeGetBigDecimal(rs, "nil_value"));
                    row.put("exempt_value", JdbcUtil.safeGetBigDecimal(rs, "exempt_value"));
                    row.put("non_gst_value", JdbcUtil.safeGetBigDecimal(rs, "non_gst_value"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-1 EXEMP summary", e);
        }
        return rows;
    }
    public List<Map<String, Object>> getGstr3bReport(LocalDate start, LocalDate end, String filingPeriod) {
        List<Map<String, Object>> report = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();

        String outwardSql = "WITH outward_base AS (" +
                " SELECT " +
                "   COALESCE(NULLIF(sitem.gst_supply_category, ''), 'TAXABLE') AS cat, " +
                "   sitem.taxable_value, sitem.cgst_amount, sitem.sgst_amount, sitem.igst_amount, COALESCE(sitem.cess_amount, 0) AS cess_amount " +
                " FROM sales_item sitem " +
                " JOIN sales_invoice sinv ON sitem.sales_id = sinv.id AND sinv.tenant_id = sitem.tenant_id " +
                " WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? AND sinv.tenant_id = ? " +
                "   AND (sinv.status IS NULL OR sinv.status <> 'Cancelled') " +
                " UNION ALL " +
                " SELECT " +
                "   COALESCE(NULLIF(sri.gst_supply_category, ''), 'TAXABLE') AS cat, " +
                "   -sri.taxable_value, -sri.cgst_amount, -sri.sgst_amount, -sri.igst_amount, -COALESCE(sri.cess_amount, 0) AS cess_amount " +
                " FROM sales_return_item sri " +
                " JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                " JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id " +
                " WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ? " +
                ") SELECT cat, ROUND(SUM(taxable_value), 2) as taxable, ROUND(SUM(cgst_amount), 2) as cgst, ROUND(SUM(sgst_amount), 2) as sgst, ROUND(SUM(igst_amount), 2) as igst, ROUND(SUM(cess_amount), 2) as cess FROM outward_base GROUP BY cat";

        String purchaseSql = "WITH purchase_rows AS (" +
                "  SELECT " +
                "    pinv.id as purchase_invoice_id, " +
                "    pinv.invoice_no, " +
                "    v.gst_no as supplier_gstin, " +
                "    v.gst_registration_type as supplier_reg_type, " +
                "    pinv.is_reverse_charge, " +
                "    pinv.itc_claim_status, " +
                "    pinv.itc_eligibility as stored_itc_eligibility, " +
                "    CASE " +
                "      WHEN COALESCE(pinv.itc_eligibility, 'ELIGIBLE') = 'INELIGIBLE' THEN 'INELIGIBLE' " +
                "      WHEN COALESCE(v.gst_no, '') = '' THEN 'INELIGIBLE' " +
                "      WHEN COALESCE(v.gst_registration_type, '') = 'COMPOSITION' THEN 'INELIGIBLE' " +
                "      ELSE 'ELIGIBLE' " +
                "    END as original_itc_eligibility, " +
                "    NULL as recon_status, " +
                "    CASE WHEN COALESCE(pitem.taxable_value, 0) <> 0 THEN pitem.taxable_value ELSE COALESCE(pitem.net_amount, 0) - COALESCE(pitem.tax_amount, 0) END as taxable_value, " +
                "    pitem.cgst_amount, " +
                "    pitem.sgst_amount, " +
                "    pitem.igst_amount, " +
                "    COALESCE(pitem.cess_amount, 0) AS cess_amount " +
                "  FROM purchase_invoice pinv " +
                "  JOIN purchase_item pitem ON pinv.id = pitem.purchase_id AND pinv.tenant_id = pitem.tenant_id " +
                "  LEFT JOIN vendor v ON pinv.vendor_id = v.id AND v.tenant_id = pinv.tenant_id " +
                "  WHERE pinv.invoice_date >= ? AND pinv.invoice_date <= ? AND pinv.tenant_id = ? " +
                "    AND (pinv.is_reverse_charge = TRUE OR pinv.itc_claim_status = 'CLAIMED' OR EXISTS (SELECT 1 FROM gst_portal_purchase_doc g WHERE g.tenant_id = pinv.tenant_id AND UPPER(g.supplier_gstin) = UPPER(COALESCE(v.gst_no, '')) AND regexp_replace(UPPER(COALESCE(g.document_number, '')), '[^A-Z0-9]', '', 'g') = regexp_replace(UPPER(COALESCE(pinv.invoice_no, '')), '[^A-Z0-9]', '', 'g') AND g.tax_period = ?)) " +
                "  UNION ALL " +
                "  SELECT " +
                "    pr.purchase_id as purchase_invoice_id, " +
                "    '' as invoice_no, " +
                "    '' as supplier_gstin, " +
                "    '' as supplier_reg_type, " +
                "    FALSE as is_reverse_charge, " +
                "    'CLAIMED' as itc_claim_status, " +
                "    'ELIGIBLE' as stored_itc_eligibility, " +
                "    'REVERSED' as original_itc_eligibility, " +
                "    'MATCHED' as recon_status, " +
                "    -(CASE WHEN COALESCE(pri.taxable_value, 0) <> 0 THEN pri.taxable_value ELSE COALESCE(pri.net_amount, 0) - COALESCE(pri.tax_amount, 0) END) as taxable_value, " +
                "    -pri.cgst_amount, " +
                "    -pri.sgst_amount, " +
                "    -pri.igst_amount, " +
                "    -COALESCE(pri.cess_amount, 0) as cess_amount " +
                "  FROM purchase_return_item pri " +
                "  JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                "  WHERE pr.return_date >= ? AND pr.return_date <= ? AND pr.tenant_id = ? " +
                "    AND COALESCE(pr.financial_impact_applied, FALSE) = TRUE " +
                ") SELECT * FROM purchase_rows";

        Map<String, BigDecimal> outwardSummary = new HashMap<>();
        Map<String, BigDecimal> itcSummary = new HashMap<>();
        Map<String, BigDecimal> purchaseRcSummary = new HashMap<>();

        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(outwardSql)) {
                int idx = 1;
                ps.setTimestamp(idx++, Timestamp.valueOf(start.atStartOfDay()));
                ps.setTimestamp(idx++, Timestamp.valueOf(end.atTime(23, 59, 59)));
                ps.setInt(idx++, tenantId);
                ps.setTimestamp(idx++, Timestamp.valueOf(start.atStartOfDay()));
                ps.setTimestamp(idx++, Timestamp.valueOf(end.atTime(23, 59, 59)));
                ps.setInt(idx, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        String cat = JdbcUtil.safeGetString(rs, "cat");
                        BigDecimal taxable = JdbcUtil.safeGetBigDecimal(rs, "taxable");
                        BigDecimal cgst = JdbcUtil.safeGetBigDecimal(rs, "cgst");
                        BigDecimal sgst = JdbcUtil.safeGetBigDecimal(rs, "sgst");
                        BigDecimal igst = JdbcUtil.safeGetBigDecimal(rs, "igst");
                        BigDecimal cess = JdbcUtil.safeGetBigDecimal(rs, "cess");
                        outwardSummary.put(cat, taxable);
                        outwardSummary.put(cat + "_cgst", cgst);
                        outwardSummary.put(cat + "_sgst", sgst);
                        outwardSummary.put(cat + "_igst", igst);
                        outwardSummary.put(cat + "_cess", cess);
                    }
                }
            }

            try (PreparedStatement ps = conn.prepareStatement(purchaseSql)) {
                int idx = 1;
                ps.setTimestamp(idx++, Timestamp.valueOf(start.atStartOfDay()));
                ps.setTimestamp(idx++, Timestamp.valueOf(end.atTime(23, 59, 59)));
                ps.setInt(idx++, tenantId);
                ps.setString(idx++, filingPeriod);
                ps.setTimestamp(idx++, Timestamp.valueOf(start.atStartOfDay()));
                ps.setTimestamp(idx++, Timestamp.valueOf(end.atTime(23, 59, 59)));
                ps.setInt(idx, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal taxableValue = JdbcUtil.safeGetBigDecimal(rs, "taxable_value");
                        BigDecimal cgstAmount = JdbcUtil.safeGetBigDecimal(rs, "cgst_amount");
                        BigDecimal sgstAmount = JdbcUtil.safeGetBigDecimal(rs, "sgst_amount");
                        BigDecimal igstAmount = JdbcUtil.safeGetBigDecimal(rs, "igst_amount");
                        BigDecimal cessAmount = JdbcUtil.safeGetBigDecimal(rs, "cess_amount");
                        String itcClaimStatus = JdbcUtil.safeGetString(rs, "itc_claim_status");
                        String storedEligibility = JdbcUtil.safeGetString(rs, "stored_itc_eligibility");
                        boolean isReverseCharge = JdbcUtil.safeGetBoolean(rs, "is_reverse_charge");
                        String reconciliationStatus = JdbcUtil.safeGetString(rs, "recon_status");
                        String finalStatus = resolveItcEligibility(itcClaimStatus, storedEligibility, isReverseCharge, reconciliationStatus);

                        if (isReverseCharge) {
                            purchaseRcSummary.put("taxable", purchaseRcSummary.getOrDefault("taxable", BigDecimal.ZERO).add(taxableValue));
                            purchaseRcSummary.put("cgst", purchaseRcSummary.getOrDefault("cgst", BigDecimal.ZERO).add(cgstAmount));
                            purchaseRcSummary.put("sgst", purchaseRcSummary.getOrDefault("sgst", BigDecimal.ZERO).add(sgstAmount));
                            purchaseRcSummary.put("igst", purchaseRcSummary.getOrDefault("igst", BigDecimal.ZERO).add(igstAmount));
                            purchaseRcSummary.put("cess", purchaseRcSummary.getOrDefault("cess", BigDecimal.ZERO).add(cessAmount));
                        }

                        if ("RCM".equals(finalStatus)) {
                            itcSummary.put("RCM_taxable", itcSummary.getOrDefault("RCM_taxable", BigDecimal.ZERO).add(taxableValue));
                            itcSummary.put("RCM_cgst", itcSummary.getOrDefault("RCM_cgst", BigDecimal.ZERO).add(cgstAmount));
                            itcSummary.put("RCM_sgst", itcSummary.getOrDefault("RCM_sgst", BigDecimal.ZERO).add(sgstAmount));
                            itcSummary.put("RCM_igst", itcSummary.getOrDefault("RCM_igst", BigDecimal.ZERO).add(igstAmount));
                            itcSummary.put("RCM_cess", itcSummary.getOrDefault("RCM_cess", BigDecimal.ZERO).add(cessAmount));
                        } else if ("ELIGIBLE".equals(finalStatus)) {
                            itcSummary.put("ELIGIBLE_taxable", itcSummary.getOrDefault("ELIGIBLE_taxable", BigDecimal.ZERO).add(taxableValue));
                            itcSummary.put("ELIGIBLE_cgst", itcSummary.getOrDefault("ELIGIBLE_cgst", BigDecimal.ZERO).add(cgstAmount));
                            itcSummary.put("ELIGIBLE_sgst", itcSummary.getOrDefault("ELIGIBLE_sgst", BigDecimal.ZERO).add(sgstAmount));
                            itcSummary.put("ELIGIBLE_igst", itcSummary.getOrDefault("ELIGIBLE_igst", BigDecimal.ZERO).add(igstAmount));
                            itcSummary.put("ELIGIBLE_cess", itcSummary.getOrDefault("ELIGIBLE_cess", BigDecimal.ZERO).add(cessAmount));
                        } else if ("REVERSED".equals(finalStatus)) {
                            itcSummary.put("REVERSED_taxable", itcSummary.getOrDefault("REVERSED_taxable", BigDecimal.ZERO).add(taxableValue));
                            itcSummary.put("REVERSED_cgst", itcSummary.getOrDefault("REVERSED_cgst", BigDecimal.ZERO).add(cgstAmount));
                            itcSummary.put("REVERSED_sgst", itcSummary.getOrDefault("REVERSED_sgst", BigDecimal.ZERO).add(sgstAmount));
                            itcSummary.put("REVERSED_igst", itcSummary.getOrDefault("REVERSED_igst", BigDecimal.ZERO).add(igstAmount));
                            itcSummary.put("REVERSED_cess", itcSummary.getOrDefault("REVERSED_cess", BigDecimal.ZERO).add(cessAmount));
                        } else if ("BLOCKED".equals(finalStatus)) {
                            itcSummary.put("BLOCKED_taxable", itcSummary.getOrDefault("BLOCKED_taxable", BigDecimal.ZERO).add(taxableValue));
                            itcSummary.put("BLOCKED_cgst", itcSummary.getOrDefault("BLOCKED_cgst", BigDecimal.ZERO).add(cgstAmount));
                            itcSummary.put("BLOCKED_sgst", itcSummary.getOrDefault("BLOCKED_sgst", BigDecimal.ZERO).add(sgstAmount));
                            itcSummary.put("BLOCKED_igst", itcSummary.getOrDefault("BLOCKED_igst", BigDecimal.ZERO).add(igstAmount));
                            itcSummary.put("BLOCKED_cess", itcSummary.getOrDefault("BLOCKED_cess", BigDecimal.ZERO).add(cessAmount));
                        }
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating GSTR-3B report", e);
            throw new GstReportingException("Failed to generate GSTR-3B report due to system error.", e);
        }

        report.add(buildGstr3bRow("3.1(a)", "Outward taxable supplies (other than zero rated, nil rated and exempted)", outwardSummary.getOrDefault("TAXABLE", BigDecimal.ZERO), outwardSummary.getOrDefault("TAXABLE_igst", BigDecimal.ZERO), outwardSummary.getOrDefault("TAXABLE_cgst", BigDecimal.ZERO), outwardSummary.getOrDefault("TAXABLE_sgst", BigDecimal.ZERO), outwardSummary.getOrDefault("TAXABLE_cess", BigDecimal.ZERO), "Books: Outward taxable supplies"));
        report.add(buildGstr3bRow("3.1(b)", "Outward taxable supplies (zero rated)", outwardSummary.getOrDefault("ZERO_RATED", BigDecimal.ZERO), outwardSummary.getOrDefault("ZERO_RATED_igst", BigDecimal.ZERO), outwardSummary.getOrDefault("ZERO_RATED_cgst", BigDecimal.ZERO), outwardSummary.getOrDefault("ZERO_RATED_sgst", BigDecimal.ZERO), outwardSummary.getOrDefault("ZERO_RATED_cess", BigDecimal.ZERO), "Books: Zero rated supplies"));
        BigDecimal nilExemptValue = outwardSummary.getOrDefault("NIL_RATED", BigDecimal.ZERO).add(outwardSummary.getOrDefault("EXEMPT", BigDecimal.ZERO));
        report.add(buildGstr3bRow("3.1(c)", "Other outward supplies (Nil rated, exempted)", nilExemptValue, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "Books: Nil rated/Exempt supplies"));
        report.add(buildGstr3bRow("3.1(d)", "Inward supplies (liable to reverse charge)", purchaseRcSummary.getOrDefault("taxable", BigDecimal.ZERO), purchaseRcSummary.getOrDefault("igst", BigDecimal.ZERO), purchaseRcSummary.getOrDefault("cgst", BigDecimal.ZERO), purchaseRcSummary.getOrDefault("sgst", BigDecimal.ZERO), purchaseRcSummary.getOrDefault("cess", BigDecimal.ZERO), "Books: Inward RCM supplies"));
        report.add(buildGstr3bRow("3.1(e)", "Non-GST outward supplies", outwardSummary.getOrDefault("NON_GST", BigDecimal.ZERO), BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, "Books: Non-GST supplies"));
        report.add(buildGstr3bRow("4(A)(3)", "ITC Available - Inward supplies liable to reverse charge", itcSummary.getOrDefault("RCM_taxable", BigDecimal.ZERO), itcSummary.getOrDefault("RCM_igst", BigDecimal.ZERO), itcSummary.getOrDefault("RCM_cgst", BigDecimal.ZERO), itcSummary.getOrDefault("RCM_sgst", BigDecimal.ZERO), itcSummary.getOrDefault("RCM_cess", BigDecimal.ZERO), "Books: RCM ITC (Matched)"));
        report.add(buildGstr3bRow("4(A)(5)", "ITC Available - All other ITC", itcSummary.getOrDefault("ELIGIBLE_taxable", BigDecimal.ZERO), itcSummary.getOrDefault("ELIGIBLE_igst", BigDecimal.ZERO), itcSummary.getOrDefault("ELIGIBLE_cgst", BigDecimal.ZERO), itcSummary.getOrDefault("ELIGIBLE_sgst", BigDecimal.ZERO), itcSummary.getOrDefault("ELIGIBLE_cess", BigDecimal.ZERO), "Books: All other ITC"));
        report.add(buildGstr3bRow("4(B)", "ITC Reversed", itcSummary.getOrDefault("REVERSED_taxable", BigDecimal.ZERO), itcSummary.getOrDefault("REVERSED_igst", BigDecimal.ZERO), itcSummary.getOrDefault("REVERSED_cgst", BigDecimal.ZERO), itcSummary.getOrDefault("REVERSED_sgst", BigDecimal.ZERO), itcSummary.getOrDefault("REVERSED_cess", BigDecimal.ZERO), "Books: Reversed ITC"));
        report.add(buildGstr3bRow("4(D)", "Ineligible ITC", itcSummary.getOrDefault("BLOCKED_taxable", BigDecimal.ZERO), itcSummary.getOrDefault("BLOCKED_igst", BigDecimal.ZERO), itcSummary.getOrDefault("BLOCKED_cgst", BigDecimal.ZERO), itcSummary.getOrDefault("BLOCKED_sgst", BigDecimal.ZERO), itcSummary.getOrDefault("BLOCKED_cess", BigDecimal.ZERO), "Books: Blocked/Ineligible ITC"));
        return report;
    }

    private Map<String, Object> buildGstr3bRow(String tableCode, String metric, BigDecimal taxableValue, BigDecimal igst, BigDecimal cgst, BigDecimal sgst, BigDecimal cessAmount, String note) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("table_code", tableCode);
        map.put("metric", metric);
        map.put("taxable_value", taxableValue != null ? taxableValue : BigDecimal.ZERO);
        map.put("igst", igst != null ? igst : BigDecimal.ZERO);
        map.put("cgst", cgst != null ? cgst : BigDecimal.ZERO);
        map.put("sgst", sgst != null ? sgst : BigDecimal.ZERO);
        map.put("cess_amount", cessAmount != null ? cessAmount : BigDecimal.ZERO);
        map.put("total_tax", (igst != null ? igst : BigDecimal.ZERO).add(cgst != null ? cgst : BigDecimal.ZERO).add(sgst != null ? sgst : BigDecimal.ZERO).add(cessAmount != null ? cessAmount : BigDecimal.ZERO));
        map.put("note", note);
        return map;
    }

    public List<Map<String, Object>> getTrendData(LocalDate start, LocalDate end) {
        List<Map<String, Object>> trend = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "WITH net_sales AS (" +
                     "  SELECT invoice_date::date as dt, net_amount as val " +
                     "  FROM sales_invoice WHERE tenant_id = ? AND (status IS NULL OR status != 'Cancelled') " +
                     "  UNION ALL " +
                     "  SELECT return_date::date as dt, -net_amount as val " +
                     "  FROM sales_return WHERE tenant_id = ? " +
                     "), " +
                     "net_purchase AS (" +
                     "  SELECT invoice_date::date as dt, net_amount as val " +
                     "  FROM purchase_invoice WHERE tenant_id = ? " +
                     "  UNION ALL " +
                     "  SELECT return_date::date as dt, -net_amount as val " +
                     "  FROM purchase_return WHERE tenant_id = ? " +
                     ") " +
                     "SELECT d.dt, " +
                     "  COALESCE((SELECT SUM(val) FROM net_sales ns WHERE ns.dt = d.dt), 0) as sales, " +
                     "  COALESCE((SELECT SUM(val) FROM net_purchase np WHERE np.dt = d.dt), 0) as purchase " +
                     "FROM (SELECT generate_series(?::timestamp, ?::timestamp, '1 day')::date as dt) d " +
                     "ORDER BY d.dt";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setTimestamp(5, java.sql.Timestamp.valueOf(start.atStartOfDay()));
            ps.setTimestamp(6, java.sql.Timestamp.valueOf(end.atTime(23, 59, 59)));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("date", rs.getDate("dt").toLocalDate());
                    map.put("sales", JdbcUtil.safeGetBigDecimal(rs, "sales"));
                    map.put("purchase", JdbcUtil.safeGetBigDecimal(rs, "purchase"));
                    trend.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching trend data", e);
        }
        return trend;
    }

    public List<Map<String, Object>> getGstDiagnosticIssues(LocalDate start, LocalDate end) {
        List<Map<String, Object>> issues = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();

        // 1. IGST Validation: Different POS but IGST is 0
        String igstSql = "SELECT invoice_no, invoice_date, 'ERROR' as severity, 'Different POS but IGST is 0' as message " +
                "FROM sales_invoice WHERE tenant_id = ? AND invoice_date >= ? AND invoice_date <= ? " +
                "AND place_of_supply_state_code != (SELECT state_code FROM company_settings WHERE tenant_id = ? LIMIT 1) " +
                "AND igst_amount = 0";

        // 2. Missing HSN
        String hsnSql = "SELECT sinv.invoice_no, sinv.invoice_date, 'ERROR' as severity, 'Missing HSN for items' as message " +
                "FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                "WHERE si.tenant_id = ? AND sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "AND (si.hsn_code IS NULL OR si.hsn_code = '') GROUP BY sinv.invoice_no, sinv.invoice_date";

        // 3. GSTIN Validation
        String gstinSql = "SELECT sinv.invoice_no, sinv.invoice_date, 'WARNING' as severity, 'Invalid Buyer GSTIN format' as message " +
                "FROM sales_invoice sinv JOIN customer c ON sinv.customer_id = c.id " +
                "WHERE sinv.tenant_id = ? AND sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "AND c.gst_no IS NOT NULL AND c.gst_no != '' " +
                "AND c.gst_no !~ '^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}$'";

        // 4. Business Health: Negative Stock
        String negativeStockSql = "SELECT name as invoice_no, CURRENT_DATE as invoice_date, 'ERROR' as severity, 'Negative stock detected' as message " +
                "FROM item WHERE tenant_id = ? AND current_stock < 0 AND is_active = true";

        // 5. Business Health: Low Margin Sales (< 5%)
        // COGS = purchase_rate (per piece) × total pieces
        // total pieces = (quantity × unit_ratio + loose_qty) — then divide by unit_ratio to get pack equivalents
        // Simplified: purchase_rate × quantity + purchase_rate × loose_qty / unit_ratio
        String lowMarginSql = "SELECT sinv.invoice_no, sinv.invoice_date, 'WARNING' as severity, 'Low margin sale detected' as message " +
                "FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id " +
                "WHERE si.tenant_id = ? AND sinv.invoice_date >= ? AND sinv.invoice_date <= ? " +
                "AND si.taxable_value > 0 " +
                "AND (si.taxable_value - (COALESCE(si.purchase_rate, 0) * " +
                "  ((si.quantity * COALESCE(si.unit_ratio, 1) + COALESCE(si.loose_quantity, 0))::numeric " +
                "   / NULLIF(COALESCE(si.unit_ratio, 1), 0)))) / si.taxable_value < 0.05";

        try (Connection conn = DatabaseUtil.getConnection()) {
            runDiagnostic(conn, igstSql, tenantId, start, end, true, issues);
            runDiagnostic(conn, hsnSql, tenantId, start, end, false, issues);
            runDiagnostic(conn, gstinSql, tenantId, start, end, false, issues);
            runDiagnostic(conn, negativeStockSql, tenantId, start, end, false, issues);
            runDiagnostic(conn, lowMarginSql, tenantId, start, end, false, issues);
        } catch (SQLException e) {
            logger.error("Error running GST diagnostics", e);
        }
        return issues;
    }

    private void runDiagnostic(Connection conn, String sql, int tenantId, LocalDate start, LocalDate end, boolean needExtraParam, List<Map<String, Object>> issues) throws SQLException {
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int paramCount = ps.getParameterMetaData().getParameterCount();
            ps.setInt(1, tenantId);
            if (paramCount >= 3) {
                ps.setDate(2, Date.valueOf(start));
                ps.setDate(3, Date.valueOf(end));
            }
            if (needExtraParam && paramCount >= 4) {
                ps.setInt(4, tenantId);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("invoice_no", rs.getString("invoice_no"));
                    map.put("invoice_date", rs.getDate("invoice_date").toLocalDate());
                    map.put("severity", rs.getString("severity"));
                    map.put("message", rs.getString("message"));
                    issues.add(map);
                }
            }
        }
    }

    // ── GL Voucher Register — used by CA Dashboard GL Vouchers tab ──────────

    /**
     * Returns GL voucher lines for the given period, optionally filtered by voucher type.
     * Sorted by date descending then voucher_id for audit trail viewing.
     *
     * @param start      Period start (inclusive)
     * @param end        Period end (inclusive)
     * @param typeFilter Voucher type to filter by, or null / blank for all types
     */
    public List<Map<String, Object>> getGlVoucherRegister(LocalDate start, LocalDate end, String typeFilter) {
        int tenantId = TenantContext.getCurrentTenantId();
        boolean hasFilter = typeFilter != null && !typeFilter.isBlank();

        String sql = "SELECT v.voucher_date, v.voucher_type, v.reference_no, v.narration, " +
            "  a.code AS account_code, a.name AS account_name, " +
            "  l.debit, l.credit " +
            "FROM gl_voucher v " +
            "JOIN gl_voucher_line l ON l.voucher_id = v.id AND l.tenant_id = v.tenant_id " +
            "JOIN gl_account a ON a.id = l.account_id AND a.tenant_id = v.tenant_id " +
            "WHERE v.tenant_id = ? AND v.status = 'POSTED' " +
            "  AND v.voucher_date >= ? AND v.voucher_date <= ? " +
            (hasFilter ? "AND v.voucher_type = ? " : "") +
            "ORDER BY v.voucher_date DESC, v.id, l.id " +
            "LIMIT 2000";

        List<Map<String, Object>> rows = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            if (hasFilter) ps.setString(4, typeFilter);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("voucher_date",  rs.getDate("voucher_date").toLocalDate());
                    row.put("voucher_type",  rs.getString("voucher_type"));
                    row.put("reference_no",  rs.getString("reference_no"));
                    row.put("account_code",  rs.getString("account_code"));
                    row.put("account_name",  rs.getString("account_name"));
                    row.put("debit",         JdbcUtil.safeGetBigDecimal(rs, "debit"));
                    row.put("credit",        JdbcUtil.safeGetBigDecimal(rs, "credit"));
                    row.put("narration",     rs.getString("narration"));
                    rows.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("getGlVoucherRegister failed for tenant {} period {}-{}", tenantId, start, end, e);
        }
        return rows;
    }
}
