package com.saitech.pos.service;

import com.saitech.pos.dao.TaxReportDAO;
import com.saitech.pos.dao.YearEndDAO;
import com.saitech.pos.dto.DashboardSummary;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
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
import java.time.format.DateTimeFormatter;
import com.saitech.pos.dao.GstFilingPeriodDAO;

public class CADashboardService {
    private static final Logger logger = LoggerFactory.getLogger(CADashboardService.class);

    private TaxReportDAO taxReportDAO = new TaxReportDAO();
    private GstFilingPeriodDAO gstFilingPeriodDAO = new GstFilingPeriodDAO();

    // ── GST Summary ────────────────────────────────────────────────────────

    public DashboardSummary getSummary(LocalDate start, LocalDate end) {
        DashboardSummary summary = new DashboardSummary();

        Map<String, BigDecimal> gstSummary = taxReportDAO.getGSTOverallSummary(start, end);
        summary.setTotalSales(gstSummary.getOrDefault("total_sales", BigDecimal.ZERO));
        summary.setOutputTax(gstSummary.getOrDefault("total_tax", BigDecimal.ZERO));
        summary.setCgstTotal(gstSummary.getOrDefault("total_cgst", BigDecimal.ZERO));
        summary.setSgstTotal(gstSummary.getOrDefault("total_sgst", BigDecimal.ZERO));
        summary.setIgstTotal(gstSummary.getOrDefault("total_igst", BigDecimal.ZERO));

        Map<String, BigDecimal> itcSummary = taxReportDAO.getITCOverallSummary(start, end);
        summary.setTotalPurchase(itcSummary.getOrDefault("total_purchase", BigDecimal.ZERO));
        summary.setItcAvailable(itcSummary.getOrDefault("itc_available", BigDecimal.ZERO));
        summary.setItcReversed(itcSummary.getOrDefault("itc_reversed", BigDecimal.ZERO));

        String taxPeriod = start.format(DateTimeFormatter.ofPattern("yyyy-MM"));
        if (start.getDayOfMonth() == 1 && end.getDayOfMonth() == end.lengthOfMonth()
            && (end.getMonthValue() - start.getMonthValue() == 2 || end.getMonthValue() - start.getMonthValue() == -10)) {
            if (start.getMonthValue() == 4)      taxPeriod = start.getYear() + "-Q1";
            else if (start.getMonthValue() == 7)  taxPeriod = start.getYear() + "-Q2";
            else if (start.getMonthValue() == 10) taxPeriod = start.getYear() + "-Q3";
            else if (start.getMonthValue() == 1)  taxPeriod = (start.getYear() - 1) + "-Q4";
        }

        Map<String, Object> periodInfo = gstFilingPeriodDAO.getPeriod(taxPeriod);
        BigDecimal openingItc = BigDecimal.ZERO;
        String arn = null;
        if (periodInfo != null) {
            BigDecimal itc = (BigDecimal) periodInfo.get("opening_itc_balance");
            if (itc != null) openingItc = itc;
            arn = (String) periodInfo.get("arn");
        }
        summary.setOpeningItc(openingItc);
        summary.setArn(arn);

        BigDecimal totalItc = summary.getItcAvailable().add(openingItc);
        BigDecimal netPayable = summary.getOutputTax()
                .subtract(totalItc)
                .add(summary.getItcReversed())
                .max(BigDecimal.ZERO);
        summary.setNetPayable(netPayable);
        return summary;
    }

    public java.util.List<Map<String, Object>> getTrendData(LocalDate start, LocalDate end) {
        return taxReportDAO.getTrendData(start, end);
    }

    public java.util.List<Map<String, Object>> getDiagnostics(LocalDate start, LocalDate end) {
        return taxReportDAO.getGstDiagnosticIssues(start, end);
    }

    // ── FY Closure Lookup ──────────────────────────────────────────────────

    /**
     * Returns the closure ID for a financial year that covers the given date range,
     * or -1 if no closed FY exists for that range.
     */
    public int getClosureIdForPeriod(LocalDate start, LocalDate end) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT id FROM financial_year_closure " +
                     "WHERE tenant_id = ? AND fy_start_date <= ? AND fy_end_date >= ? AND status = 'CLOSED' " +
                     "ORDER BY id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt("id");
            }
        } catch (SQLException e) {
            logger.error("Failed to look up closure id for period {}-{}", start, end, e);
        }
        return -1;
    }

    /**
     * Returns the FY status ('CLOSED' or 'OPEN' / 'REOPENED') for the financial year
     * covering the given date range.
     */
    public String getFyStatusLabel(LocalDate start, LocalDate end) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT status FROM financial_year_closure " +
                     "WHERE tenant_id = ? AND fy_start_date <= ? AND fy_end_date >= ? " +
                     "ORDER BY CASE WHEN status = 'CLOSED' THEN 1 ELSE 2 END, id DESC LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(start));
            ps.setDate(3, Date.valueOf(end));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getString("status");
            }
        } catch (SQLException e) {
            logger.warn("getFyStatusLabel failed", e);
        }
        return "OPEN"; // default assumption if no record
    }

    // ── Estimated P&L (for open FY) ────────────────────────────────────────

    /**
     * Returns an estimated P&L for an open FY using live invoice data.
     * Stock values use the current snapshot; closing stock = current inventory cost.
     * This gives the accountant a working estimate even before year-end close.
     */
    public YearEndDAO.ProfitAndLossStatement getEstimatedPnL(LocalDate fyStart, LocalDate fyEnd) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            // 1. Opening stock: previous FY closure stock value
            BigDecimal openingStock = BigDecimal.ZERO;
            String sqlPrev = "SELECT total_cost_value FROM financial_year_closure " +
                             "WHERE tenant_id = ? AND fy_end_date < ? AND status = 'CLOSED' " +
                             "ORDER BY fy_end_date DESC LIMIT 1";
            try (PreparedStatement ps = conn.prepareStatement(sqlPrev)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(fyStart));
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) openingStock = JdbcUtil.safeGetBigDecimal(rs, "total_cost_value");
                }
            }

            // 2. Closing stock: pack-size aware live inventory cost valuation
            BigDecimal closingStock = new InventoryValuationService().calculateTotalInventoryValuation();
            if (closingStock == null) closingStock = BigDecimal.ZERO;

            // 3. Net sales, purchases, and cost of goods sold from sales/purchase invoices and returns
            BigDecimal totalSales = BigDecimal.ZERO, salesReturns = BigDecimal.ZERO;
            BigDecimal totalPurchases = BigDecimal.ZERO, purchaseReturns = BigDecimal.ZERO;
            BigDecimal itemCostOfSales = BigDecimal.ZERO, itemCostOfReturns = BigDecimal.ZERO;

            String sqlSP = "SELECT " +
                // P&L revenue and purchases are ex-GST taxable values. Header
                // totals/net amounts include tax and are not valid P&L revenue.
                "(SELECT COALESCE(SUM(si.taxable_value), 0) FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                " WHERE sinv.tenant_id = ? AND sinv.invoice_date::date >= ? AND sinv.invoice_date::date <= ? AND (sinv.status IS NULL OR sinv.status != 'CANCELLED')) AS sales, " +
                "(SELECT COALESCE(SUM(sri.taxable_value), 0) FROM sales_return_item sri JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                " WHERE sr.tenant_id = ? AND sr.return_date::date >= ? AND sr.return_date::date <= ?) AS sale_ret, " +
                "(SELECT COALESCE(SUM(pi.taxable_value), 0) FROM purchase_item pi JOIN purchase_invoice pinv ON pi.purchase_id = pinv.id AND pinv.tenant_id = pi.tenant_id " +
                " WHERE pinv.tenant_id = ? AND pinv.invoice_date::date >= ? AND pinv.invoice_date::date <= ?) AS purch, " +
                "(SELECT COALESCE(SUM(pri.taxable_value), 0) FROM purchase_return_item pri JOIN purchase_return pr ON pri.return_id = pr.id AND pr.tenant_id = pri.tenant_id " +
                " WHERE pr.tenant_id = ? AND pr.return_date::date >= ? AND pr.return_date::date <= ?) AS purch_ret, " +
                "(SELECT COALESCE(SUM(COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0) * (((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)), 0) " +
                " FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                " WHERE sinv.tenant_id = ? AND sinv.invoice_date::date >= ? AND sinv.invoice_date::date <= ? AND (sinv.status IS NULL OR sinv.status != 'CANCELLED')) AS item_cost, " +
                "(SELECT COALESCE(SUM(COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), sri.rate, 0) * (((COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, 1)) + COALESCE(sri.loose_quantity, 0))::numeric / NULLIF(COALESCE(sri.unit_ratio, si.unit_ratio, 1), 0)), 0) " +
                " FROM sales_return_item sri " +
                " JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                " LEFT JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id " +
                " WHERE sr.tenant_id = ? AND sr.return_date::date >= ? AND sr.return_date::date <= ?) AS return_cost";
            try (PreparedStatement ps = conn.prepareStatement(sqlSP)) {
                for (int i = 0; i < 6; i++) {
                    ps.setInt(i * 3 + 1, tenantId);
                    ps.setDate(i * 3 + 2, Date.valueOf(fyStart));
                    ps.setDate(i * 3 + 3, Date.valueOf(fyEnd));
                }
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        totalSales        = JdbcUtil.safeGetBigDecimal(rs, "sales");
                        salesReturns      = JdbcUtil.safeGetBigDecimal(rs, "sale_ret");
                        totalPurchases    = JdbcUtil.safeGetBigDecimal(rs, "purch");
                        purchaseReturns   = JdbcUtil.safeGetBigDecimal(rs, "purch_ret");
                        itemCostOfSales   = JdbcUtil.safeGetBigDecimal(rs, "item_cost");
                        itemCostOfReturns = JdbcUtil.safeGetBigDecimal(rs, "return_cost");
                    }
                }
            }

            // 4. Compute trading figures with accounting sanity guards:
            BigDecimal netPurchases = totalPurchases.subtract(purchaseReturns);
            if (netPurchases.compareTo(BigDecimal.ZERO) < 0) {
                netPurchases = BigDecimal.ZERO;
            }

            BigDecimal itemCogs = itemCostOfSales.subtract(itemCostOfReturns);
            if (itemCogs.compareTo(BigDecimal.ZERO) < 0) {
                itemCogs = BigDecimal.ZERO;
            }

            // In an unclosed or ongoing financial period without prior year closure records,
            // opening stock is derived using the trading account equation:
            // Opening Stock = Closing Stock + COGS - Net Purchases
            if (openingStock.compareTo(BigDecimal.ZERO) == 0 || openingStock.add(netPurchases).compareTo(closingStock) < 0) {
                openingStock = closingStock.add(itemCogs).subtract(netPurchases);
                if (openingStock.compareTo(BigDecimal.ZERO) < 0) {
                    openingStock = BigDecimal.ZERO;
                }
            }

            BigDecimal netSales = totalSales.subtract(salesReturns);
            if (netSales.compareTo(BigDecimal.ZERO) < 0) {
                netSales = BigDecimal.ZERO;
            }

            BigDecimal cogs = openingStock.add(netPurchases).subtract(closingStock);
            if (cogs.compareTo(BigDecimal.ZERO) <= 0 && itemCogs.compareTo(BigDecimal.ZERO) > 0) {
                cogs = itemCogs;
            }

            BigDecimal grossProfit;
            // Accounting guard: When net sales are zero, no goods were sold; COGS and Gross Profit must be zero.
            if (netSales.compareTo(BigDecimal.ZERO) == 0) {
                cogs = BigDecimal.ZERO;
                grossProfit = BigDecimal.ZERO;
            } else {
                grossProfit = netSales.subtract(cogs);
            }

            // 5. GL expense buckets (same logic as YearEndDAO — real posted GL lines for FY)
            BigDecimal salaries = BigDecimal.ZERO, rent = BigDecimal.ZERO, utilities = BigDecimal.ZERO;
            BigDecimal freight = BigDecimal.ZERO, repairs = BigDecimal.ZERO, advertising = BigDecimal.ZERO;
            BigDecimal bankCharges = BigDecimal.ZERO, discount = BigDecimal.ZERO;
            BigDecimal roundOff = BigDecimal.ZERO, petty = BigDecimal.ZERO, other = BigDecimal.ZERO;
            BigDecimal interestIncome = BigDecimal.ZERO, otherIncome = BigDecimal.ZERO;

            String sqlExp = "SELECT a.code, COALESCE(SUM(l.debit - l.credit), 0) AS net_debit " +
                "FROM gl_account a " +
                "JOIN gl_voucher_line l ON l.account_id = a.id AND l.tenant_id = a.tenant_id " +
                "JOIN gl_voucher v ON v.id = l.voucher_id AND v.tenant_id = a.tenant_id " +
                "WHERE a.tenant_id = ? AND a.account_type IN ('EXPENSE','INCOME') " +
                "  AND v.status = 'POSTED' AND v.voucher_date >= ? AND v.voucher_date <= ? " +
                // Inventory purchase postings must not be treated as operating
                // expenses. Both spellings exist in older voucher data.
                "  AND UPPER(COALESCE(v.voucher_type, '')) NOT IN ('YEAR_END_CLOSING','OPENING_BALANCE','PURCHASE','PURCHASES','PURCHASE_RETURN','PURCHASE_RETURNS') " +
                "GROUP BY a.code, a.account_type HAVING COALESCE(SUM(l.debit - l.credit), 0) <> 0";

            Map<String, BigDecimal> expByCode = new LinkedHashMap<>();
            try (PreparedStatement ps = conn.prepareStatement(sqlExp)) {
                ps.setInt(1, tenantId);
                ps.setDate(2, Date.valueOf(fyStart));
                ps.setDate(3, Date.valueOf(fyEnd));
                try (ResultSet rs = ps.executeQuery()) {
                    while (rs.next()) expByCode.put(rs.getString("code"), rs.getBigDecimal("net_debit"));
                }
            }

            for (Map.Entry<String, BigDecimal> e : expByCode.entrySet()) {
                String code = e.getKey(); BigDecimal v = e.getValue();
                switch (code) {
                    case "SALARIES","WAGES","SALARY_EXPENSE","WAGES_EXPENSE" -> salaries = salaries.add(safe(v));
                    case "RENT_EXPENSE","RENT" -> rent = rent.add(safe(v));
                    case "UTILITIES","ELECTRICITY","UTILITY_EXPENSE" -> utilities = utilities.add(safe(v));
                    case "FREIGHT_IN","FREIGHT_OUT","CARRIAGE_INWARD","FREIGHT_AND_CARRIAGE" -> freight = freight.add(safe(v));
                    case "REPAIRS_MAINTENANCE","REPAIRS" -> repairs = repairs.add(safe(v));
                    case "ADVERTISING","MARKETING" -> advertising = advertising.add(safe(v));
                    case "BANK_CHARGES","BANK_FEES" -> bankCharges = bankCharges.add(safe(v));
                    case "DISCOUNT_GIVEN","DISCOUNT_ALLOWED" -> discount = discount.add(safe(v));
                    case "ROUND_OFF","ROUNDING" -> roundOff = roundOff.add(safe(v));
                    case "PETTY_EXPENSES","PETTY_CASH_EXPENSE" -> petty = petty.add(safe(v));
                    case "INTEREST_INCOME" -> interestIncome = interestIncome.add(safe(v).negate()); // income = credit-normal
                    case "OTHER_INCOME","MISCELLANEOUS_INCOME" -> otherIncome = otherIncome.add(safe(v).negate());
                    default -> { if (safe(v).compareTo(BigDecimal.ZERO) > 0) other = other.add(v); }
                }
            }

            BigDecimal totalOpEx = salaries.add(rent).add(utilities).add(freight)
                    .add(repairs).add(advertising).add(bankCharges).add(discount)
                    .add(roundOff).add(petty).add(other);
            BigDecimal totalOtherIncome = interestIncome.add(otherIncome);
            BigDecimal npbt = grossProfit.subtract(totalOpEx).add(totalOtherIncome);

            String label = buildFyLabel(fyEnd);
            return new YearEndDAO.ProfitAndLossStatement(
                openingStock, closingStock, totalPurchases, purchaseReturns,
                totalSales, salesReturns, cogs, grossProfit,
                salaries, rent, utilities, freight, repairs, advertising,
                bankCharges, discount, roundOff, petty, other, totalOpEx,
                interestIncome, otherIncome, totalOtherIncome,
                npbt, BigDecimal.ZERO, npbt,
                label + " (Estimated)", fyStart, fyEnd);
        } catch (SQLException e) {
            logger.error("getEstimatedPnL failed for {}-{}", fyStart, fyEnd, e);
            return null;
        }
    }

    private BigDecimal safe(BigDecimal v) { return v == null ? BigDecimal.ZERO : v; }

    private String buildFyLabel(LocalDate fyEnd) {
        int yr = fyEnd.getMonthValue() >= 4 ? fyEnd.getYear() : fyEnd.getYear() - 1;
        return "FY " + yr + "-" + (yr + 1);
    }

    // ── Receivables Aging (industry standard: 0-30, 31-60, 61-90, 90+ days) ──

    /**
     * Represents one row in a Receivables or Payables Aging report.
     * All amounts in INR. Only parties with outstanding > 0 are included.
     */
    public record AgingLine(
            int partyId,
            String partyName,
            BigDecimal current0to30,    // 0-30 days (not yet overdue)
            BigDecimal overdue31to60,   // 31-60 days overdue
            BigDecimal overdue61to90,   // 61-90 days overdue
            BigDecimal overdue90plus,   // 90+ days overdue (high risk)
            BigDecimal totalOutstanding,
            String riskFlag             // "OK", "WATCH", "OVERDUE", "CRITICAL"
    ) {}

    /**
     * Customer receivables aging as of today.
     * Only customers with current_balance > 0 are included (industry standard).
     */
    public List<AgingLine> getReceivablesAging() {
        int tenantId = TenantContext.getCurrentTenantId();
        LocalDate today = LocalDate.now();
        // Bucket open unpaid sales_invoice balances by invoice_date age, and allocate
        // any unlinked opening/residual customer balance to its fallback ledger age.
        String sql =
            "WITH open_inv AS (" +
            "  SELECT customer_id, " +
            "    COALESCE(SUM(CASE WHEN invoice_date::date >= ? THEN balance_amount ELSE 0 END), 0) AS inv_0_30, " +
            "    COALESCE(SUM(CASE WHEN invoice_date::date >= ? AND invoice_date::date < ? THEN balance_amount ELSE 0 END), 0) AS inv_31_60, " +
            "    COALESCE(SUM(CASE WHEN invoice_date::date >= ? AND invoice_date::date < ? THEN balance_amount ELSE 0 END), 0) AS inv_61_90, " +
            "    COALESCE(SUM(CASE WHEN invoice_date::date < ? THEN balance_amount ELSE 0 END), 0) AS inv_90plus, " +
            "    COALESCE(SUM(balance_amount), 0) AS inv_total " +
            "  FROM sales_invoice " +
            "  WHERE tenant_id = ? AND balance_amount > 0 " +
            "    AND UPPER(COALESCE(status, '')) NOT IN ('CANCELLED', 'VOID') " +
            "  GROUP BY customer_id" +
            "), unlinked_date AS (" +
            "  SELECT customer_id, MIN(transaction_date) AS min_date " +
            "  FROM customer_ledger " +
            "  WHERE tenant_id = ? AND debit_amount > 0 " +
            "  GROUP BY customer_id" +
            ") " +
            "SELECT c.id, c.name, c.current_balance, " +
            "  COALESCE(oi.inv_0_30, 0) AS inv_0_30, " +
            "  COALESCE(oi.inv_31_60, 0) AS inv_31_60, " +
            "  COALESCE(oi.inv_61_90, 0) AS inv_61_90, " +
            "  COALESCE(oi.inv_90plus, 0) AS inv_90plus, " +
            "  COALESCE(oi.inv_total, 0) AS inv_total, " +
            "  COALESCE(ud.min_date, c.created_at::date) AS fallback_date " +
            "FROM customer c " +
            "LEFT JOIN open_inv oi ON oi.customer_id = c.id " +
            "LEFT JOIN unlinked_date ud ON ud.customer_id = c.id " +
            "WHERE c.tenant_id = ? AND c.is_active = TRUE AND c.current_balance > 0 " +
            "ORDER BY c.current_balance DESC";

        List<AgingLine> lines = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            LocalDate d30Date = today.minusDays(30);
            LocalDate d60Date = today.minusDays(60);
            LocalDate d90Date = today.minusDays(90);
            Date d30 = Date.valueOf(d30Date);
            Date d60 = Date.valueOf(d60Date);
            Date d90 = Date.valueOf(d90Date);
            int idx = 1;
            ps.setDate(idx++, d30);
            ps.setDate(idx++, d60); ps.setDate(idx++, d30);
            ps.setDate(idx++, d90); ps.setDate(idx++, d60);
            ps.setDate(idx++, d90);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal total = JdbcUtil.safeGetBigDecimal(rs, "current_balance");
                    BigDecimal b0    = safe(rs.getBigDecimal("inv_0_30"));
                    BigDecimal b31   = safe(rs.getBigDecimal("inv_31_60"));
                    BigDecimal b61   = safe(rs.getBigDecimal("inv_61_90"));
                    BigDecimal b90   = safe(rs.getBigDecimal("inv_90plus"));
                    BigDecimal invTotal = safe(rs.getBigDecimal("inv_total"));
                    BigDecimal residual = total.subtract(invTotal);
                    if (residual.compareTo(BigDecimal.ZERO) > 0) {
                        LocalDate fallbackDate = JdbcUtil.safeGetLocalDate(rs, "fallback_date");
                        if (fallbackDate == null || !fallbackDate.isBefore(d30Date)) {
                            b0 = b0.add(residual);
                        } else if (!fallbackDate.isBefore(d60Date)) {
                            b31 = b31.add(residual);
                        } else if (!fallbackDate.isBefore(d90Date)) {
                            b61 = b61.add(residual);
                        } else {
                            b90 = b90.add(residual);
                        }
                    }
                    String risk = b90.compareTo(BigDecimal.ZERO) > 0 ? "CRITICAL"
                               : b61.compareTo(BigDecimal.ZERO) > 0 ? "OVERDUE"
                               : b31.compareTo(BigDecimal.ZERO) > 0 ? "WATCH" : "OK";
                    lines.add(new AgingLine(rs.getInt("id"), rs.getString("name"), b0, b31, b61, b90, total, risk));
                }
            }
        } catch (SQLException e) {
            logger.error("getReceivablesAging failed", e);
        }
        return lines;
    }

    /**
     * Vendor payables aging as of today.
     * Only vendors with outstanding_balance > 0 are included (industry standard).
     */
    public List<AgingLine> getPayablesAging() {
        int tenantId = TenantContext.getCurrentTenantId();
        LocalDate today = LocalDate.now();
        String sql =
            "WITH open_pi AS (" +
            "  SELECT vendor_id, " +
            "    COALESCE(SUM(CASE WHEN invoice_date >= ? THEN balance_amount ELSE 0 END), 0) AS inv_0_30, " +
            "    COALESCE(SUM(CASE WHEN invoice_date >= ? AND invoice_date < ? THEN balance_amount ELSE 0 END), 0) AS inv_31_60, " +
            "    COALESCE(SUM(CASE WHEN invoice_date >= ? AND invoice_date < ? THEN balance_amount ELSE 0 END), 0) AS inv_61_90, " +
            "    COALESCE(SUM(CASE WHEN invoice_date < ? THEN balance_amount ELSE 0 END), 0) AS inv_90plus, " +
            "    COALESCE(SUM(balance_amount), 0) AS inv_total " +
            "  FROM purchase_invoice " +
            "  WHERE tenant_id = ? AND balance_amount > 0 " +
            "  GROUP BY vendor_id" +
            "), unlinked_date AS (" +
            "  SELECT vendor_id, MIN(transaction_date) AS min_date " +
            "  FROM vendor_ledger " +
            "  WHERE tenant_id = ? AND credit_amount > 0 " +
            "  GROUP BY vendor_id" +
            ") " +
            "SELECT v.id, v.name, v.outstanding_balance, " +
            "  COALESCE(op.inv_0_30, 0) AS inv_0_30, " +
            "  COALESCE(op.inv_31_60, 0) AS inv_31_60, " +
            "  COALESCE(op.inv_61_90, 0) AS inv_61_90, " +
            "  COALESCE(op.inv_90plus, 0) AS inv_90plus, " +
            "  COALESCE(op.inv_total, 0) AS inv_total, " +
            "  COALESCE(ud.min_date, v.created_at::date) AS fallback_date " +
            "FROM vendor v " +
            "LEFT JOIN open_pi op ON op.vendor_id = v.id " +
            "LEFT JOIN unlinked_date ud ON ud.vendor_id = v.id " +
            "WHERE v.tenant_id = ? AND v.is_active = TRUE AND v.outstanding_balance > 0 " +
            "ORDER BY v.outstanding_balance DESC";

        List<AgingLine> lines = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            LocalDate d30Date = today.minusDays(30);
            LocalDate d60Date = today.minusDays(60);
            LocalDate d90Date = today.minusDays(90);
            Date d30 = Date.valueOf(d30Date);
            Date d60 = Date.valueOf(d60Date);
            Date d90 = Date.valueOf(d90Date);
            int idx = 1;
            ps.setDate(idx++, d30);
            ps.setDate(idx++, d60); ps.setDate(idx++, d30);
            ps.setDate(idx++, d90); ps.setDate(idx++, d60);
            ps.setDate(idx++, d90);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            ps.setInt(idx++, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal total = JdbcUtil.safeGetBigDecimal(rs, "outstanding_balance");
                    BigDecimal b0    = safe(rs.getBigDecimal("inv_0_30"));
                    BigDecimal b31   = safe(rs.getBigDecimal("inv_31_60"));
                    BigDecimal b61   = safe(rs.getBigDecimal("inv_61_90"));
                    BigDecimal b90   = safe(rs.getBigDecimal("inv_90plus"));
                    BigDecimal invTotal = safe(rs.getBigDecimal("inv_total"));
                    BigDecimal residual = total.subtract(invTotal);
                    if (residual.compareTo(BigDecimal.ZERO) > 0) {
                        LocalDate fallbackDate = JdbcUtil.safeGetLocalDate(rs, "fallback_date");
                        if (fallbackDate == null || !fallbackDate.isBefore(d30Date)) {
                            b0 = b0.add(residual);
                        } else if (!fallbackDate.isBefore(d60Date)) {
                            b31 = b31.add(residual);
                        } else if (!fallbackDate.isBefore(d90Date)) {
                            b61 = b61.add(residual);
                        } else {
                            b90 = b90.add(residual);
                        }
                    }
                    String risk = b90.compareTo(BigDecimal.ZERO) > 0 ? "CRITICAL"
                               : b61.compareTo(BigDecimal.ZERO) > 0 ? "OVERDUE"
                               : b31.compareTo(BigDecimal.ZERO) > 0 ? "WATCH" : "OK";
                    lines.add(new AgingLine(rs.getInt("id"), rs.getString("name"), b0, b31, b61, b90, total, risk));
                }
            }
        } catch (SQLException e) {
            logger.error("getPayablesAging failed", e);
        }
        return lines;
    }
}
