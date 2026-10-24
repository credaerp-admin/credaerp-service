package com.saitech.pos.service;

import com.saitech.pos.dao.GlAccountDAO;
import com.saitech.pos.dao.GlVoucherDAO;
import com.saitech.pos.model.CashMovement;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseReturn;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SalePayment;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.Constants;
import com.saitech.pos.util.SalePaymentUtil;
import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Savepoint;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Double-entry postings. In strict accounting mode, GL failures abort the parent transaction.
 */
public final class GeneralLedgerService {
    private static final Logger logger = LoggerFactory.getLogger(GeneralLedgerService.class);

    private final GlVoucherDAO glVoucherDAO = new GlVoucherDAO();
    private final GlAccountDAO glAccountDAO = new GlAccountDAO();

    public GeneralLedgerService() {
    }

    /**
     * Trial Balance: List of accounts with total debits and credits in a period.
     */
    public ReportGenerationService.ReportResult getTrialBalanceReport(LocalDate start, LocalDate end) {
        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection()) {
            List<Map<String, Object>> rows = glVoucherDAO.trialBalance(conn, TenantContext.getCurrentTenantId(), start, end);
            List<List<String>> data = new ArrayList<>();
            BigDecimal totalDr = BigDecimal.ZERO;
            BigDecimal totalCr = BigDecimal.ZERO;

            for (Map<String, Object> r : rows) {
                BigDecimal dr = (BigDecimal) r.get("total_debit");
                BigDecimal cr = (BigDecimal) r.get("total_credit");
                totalDr = totalDr.add(dr);
                totalCr = totalCr.add(cr);

                data.add(List.of(
                        Objects.toString(r.get("code"), "-"),
                        Objects.toString(r.get("name"), "-"),
                        Objects.toString(r.get("account_type"), "-"),
                        formatAmount(dr),
                        formatAmount(cr),
                        formatAmount((BigDecimal) r.get("net_balance"))
                ));
            }

            Map<String, Object> summary = new java.util.HashMap<>();
            summary.put("total_debit", totalDr);
            summary.put("total_credit", totalCr);
            // FIX G-2: Use 0.001 tolerance (matches GlVoucherDAO.insertVoucherIfAbsent check) — previously 0.01 was too lenient
            summary.put("is_balanced", totalDr.subtract(totalCr).abs().compareTo(new BigDecimal("0.001")) < 0);

            return new ReportGenerationService.ReportResult(data, new java.util.HashMap<>(), summary);
        } catch (SQLException e) {
            logger.error("Error generating Trial Balance", e);
            return new ReportGenerationService.ReportResult(List.of(), Map.of());
        }
    }

    /**
     * Profit & Loss: Summary of Income and Expenses.
     */
    public ReportGenerationService.ReportResult getProfitLossReport(LocalDate start, LocalDate end) {
        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection()) {
            List<Map<String, Object>> tb = glVoucherDAO.trialBalance(conn, TenantContext.getCurrentTenantId(), start, end);
            List<List<String>> incomeRows = new ArrayList<>();
            List<List<String>> expenseRows = new ArrayList<>();
            BigDecimal totalIncome = BigDecimal.ZERO;
            BigDecimal totalExpense = BigDecimal.ZERO;

            for (Map<String, Object> r : tb) {
                String type = Objects.toString(r.get("account_type"), "");
                BigDecimal net = (BigDecimal) r.get("net_balance");

                if ("Revenue".equalsIgnoreCase(type) || "Income".equalsIgnoreCase(type)) {
                    // Income accounts normally have credit balances (net = Dr - Cr, so Cr - Dr is positive)
                    BigDecimal val = net.negate();
                    totalIncome = totalIncome.add(val);
                    incomeRows.add(List.of(Objects.toString(r.get("name"), ""), formatAmount(val)));
                } else if ("Expense".equalsIgnoreCase(type)) {
                    // Expense accounts normally have debit balances
                    totalExpense = totalExpense.add(net);
                    expenseRows.add(List.of(Objects.toString(r.get("name"), ""), formatAmount(net)));
                }
            }

            List<List<String>> data = new ArrayList<>();
            data.add(List.of("INCOME", ""));
            data.addAll(incomeRows);
            data.add(List.of("Total Income", formatAmount(totalIncome)));
            data.add(List.of("", ""));
            data.add(List.of("EXPENSES", ""));
            data.addAll(expenseRows);
            data.add(List.of("Total Expenses", formatAmount(totalExpense)));
            data.add(List.of("", ""));
            BigDecimal netProfit = totalIncome.subtract(totalExpense);
            data.add(List.of("NET PROFIT", formatAmount(netProfit)));

            return new ReportGenerationService.ReportResult(data, Map.of());
        } catch (SQLException e) {
            logger.error("Error generating P&L", e);
            return new ReportGenerationService.ReportResult(List.of(), Map.of());
        }
    }

    /**
     * Balance Sheet: Assets, Liabilities, and Equity.
     */
    public ReportGenerationService.ReportResult getBalanceSheetReport(LocalDate asOfDate) {
        // Balance sheet is always from the beginning of time until the asOfDate
        LocalDate startOfTime = LocalDate.of(1970, 1, 1);
        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection()) {
            List<Map<String, Object>> tb = glVoucherDAO.trialBalance(conn, TenantContext.getCurrentTenantId(), startOfTime, asOfDate);
            List<List<String>> assetRows = new ArrayList<>();
            List<List<String>> liabilityRows = new ArrayList<>();
            List<List<String>> equityRows = new ArrayList<>();

            BigDecimal totalAssets = BigDecimal.ZERO;
            BigDecimal totalLiabilities = BigDecimal.ZERO;
            BigDecimal totalEquity = BigDecimal.ZERO;

            // Retained earnings calculation (Income - Expense for all time)
            BigDecimal retainedEarnings = BigDecimal.ZERO;

            for (Map<String, Object> r : tb) {
                String type = Objects.toString(r.get("account_type"), "");
                BigDecimal net = (BigDecimal) r.get("net_balance"); // Debit is positive, Credit is negative

                if ("Asset".equalsIgnoreCase(type)) {
                    totalAssets = totalAssets.add(net);
                    assetRows.add(List.of(Objects.toString(r.get("name"), ""), formatAmount(net)));
                } else if ("Liability".equalsIgnoreCase(type)) {
                    BigDecimal val = net.negate();
                    totalLiabilities = totalLiabilities.add(val);
                    liabilityRows.add(List.of(Objects.toString(r.get("name"), ""), formatAmount(val)));
                } else if ("Equity".equalsIgnoreCase(type)) {
                    BigDecimal val = net.negate();
                    totalEquity = totalEquity.add(val);
                    equityRows.add(List.of(Objects.toString(r.get("name"), ""), formatAmount(val)));
                } else if ("Revenue".equalsIgnoreCase(type) || "Income".equalsIgnoreCase(type)) {
                    retainedEarnings = retainedEarnings.add(net.negate());
                } else if ("Expense".equalsIgnoreCase(type)) {
                    retainedEarnings = retainedEarnings.subtract(net);
                }
            }

            // Add retained earnings to equity
            totalEquity = totalEquity.add(retainedEarnings);
            if (retainedEarnings.compareTo(BigDecimal.ZERO) != 0) {
                equityRows.add(List.of("Retained Earnings (Profit/Loss)", formatAmount(retainedEarnings)));
            }

            List<List<String>> data = new ArrayList<>();
            data.add(List.of("ASSETS", ""));
            data.addAll(assetRows);
            data.add(List.of("Total Assets", formatAmount(totalAssets)));
            data.add(List.of("", ""));
            data.add(List.of("LIABILITIES", ""));
            data.addAll(liabilityRows);
            data.add(List.of("Total Liabilities", formatAmount(totalLiabilities)));
            data.add(List.of("", ""));
            data.add(List.of("EQUITY", ""));
            data.addAll(equityRows);
            data.add(List.of("Total Equity", formatAmount(totalEquity)));
            data.add(List.of("", ""));

            BigDecimal totalLiabilitiesAndEquity = totalLiabilities.add(totalEquity);
            data.add(List.of("TOTAL LIABILITIES & EQUITY", formatAmount(totalLiabilitiesAndEquity)));

            Map<String, Object> summary = new java.util.HashMap<>();
            summary.put("is_balanced", totalAssets.subtract(totalLiabilitiesAndEquity).abs().compareTo(new BigDecimal("0.01")) < 0);

            return new ReportGenerationService.ReportResult(data, new java.util.HashMap<>(), summary);
        } catch (SQLException e) {
            logger.error("Error generating Balance Sheet", e);
            return new ReportGenerationService.ReportResult(List.of(), Map.of());
        }
    }

    /**
     * Voucher Register: Chronological list of all GL entries.
     */
    public ReportGenerationService.ReportResult getGlVoucherRegisterReport(LocalDate start, LocalDate end) {
        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection()) {
            List<Map<String, Object>> rows = glVoucherDAO.voucherRegister(conn, TenantContext.getCurrentTenantId(), start, end);
            List<List<String>> data = new ArrayList<>();
            for (Map<String, Object> r : rows) {
                data.add(List.of(
                        Objects.toString(r.get("voucher_id"), "-"),
                        ((LocalDate) r.get("voucher_date")).format(java.time.format.DateTimeFormatter.ofPattern("dd-MM-yyyy")),
                        Objects.toString(r.get("voucher_type"), "-"),
                        Objects.toString(r.get("reference_no"), "-"),
                        Objects.toString(r.get("account_name"), "-"),
                        formatAmount(r.get("debit")),
                        formatAmount(r.get("credit")),
                        Objects.toString(r.get("narration"), "-")
                ));
            }
            return new ReportGenerationService.ReportResult(data, Map.of());
        } catch (SQLException e) {
            logger.error("Error generating Voucher Register", e);
            return new ReportGenerationService.ReportResult(List.of(), Map.of());
        }
    }

    private String formatAmount(Object v) {
        BigDecimal bd = (v instanceof BigDecimal) ? (BigDecimal) v : (v instanceof Number ? new BigDecimal(v.toString()) : BigDecimal.ZERO);
        return String.format("Rs. %,.2f", bd);
    }

    private static int currentUserId() {
        try {
            return SessionManager.getCurrentUser() != null ? SessionManager.getCurrentUser().getId() : 1;
        } catch (Exception e) {
            return 1;
        }
    }

    private static int aid(Map<String, Integer> m, String code) {
        Integer id = m.get(code);
        return id != null ? id : -1;
    }

    private static BigDecimal z(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static void strictSkip(String message) throws SQLException {
        if (Constants.STRICT_ACCOUNTING_MODE) {
            throw new SQLException(message);
        }
    }

    private static void handleGlPostingFailure(Connection conn, String sourceModule, int sourceId,
                                               String referenceNo, BigDecimal netAmount,
                                               SQLException e) {
        if (Constants.STRICT_ACCOUNTING_MODE) {
            throw new RuntimeException("Strict accounting mode blocked " + sourceModule
                    + " posting for " + referenceNo + ": " + e.getMessage(), e);
        }
        recordGlFailure(conn, sourceModule, sourceId, referenceNo, netAmount, e.getMessage());
    }

    public static void tryPostAdvanceReceiptVoucher(Connection conn, int advanceOrderId, LocalDate voucherDate,
                                                    BigDecimal amount, String referenceNo, String paymentMode) {
        postAdvanceVoucher(conn, "ADVANCE_ORDER_RECEIPT", advanceOrderId, voucherDate,
                "Advance order receipt " + referenceNo, "ADVANCE_RECEIPT", referenceNo, amount,
                paymentMode, false);
    }

    public static void tryPostAdvanceRefundVoucher(Connection conn, int refundId, LocalDate voucherDate,
                                                   BigDecimal amount, String referenceNo, String refundMode) {
        postAdvanceVoucher(conn, "ADVANCE_ORDER_REFUND", refundId, voucherDate,
                "Advance order refund " + referenceNo, "ADVANCE_REFUND", referenceNo, amount,
                refundMode, true);
    }

    private static void postAdvanceVoucher(Connection conn, String sourceModule, int sourceId, LocalDate voucherDate,
                                           String narration, String voucherType, String referenceNo,
                                           BigDecimal amount, String cashBankMode, boolean refund) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        BigDecimal voucherAmount = z(amount);
        try {
            if (voucherAmount.compareTo(BigDecimal.ZERO) <= 0) {
                strictSkip("Advance voucher amount must be greater than zero");
                return;
            }
            sp = conn.setSavepoint(sourceModule.toLowerCase());
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            int customerAdvance = aid(acc, "CUSTOMER_ADVANCE");
            int cashBank = resolveCashBankAccount(acc, cashBankMode);
            if (customerAdvance <= 0 || cashBank <= 0) {
                strictSkip("Missing mandatory GL account for advance order posting");
                conn.releaseSavepoint(sp);
                return;
            }

            List<GlVoucherDAO.GlLine> lines = refund
                    ? List.of(
                            new GlVoucherDAO.GlLine(customerAdvance, voucherAmount, BigDecimal.ZERO,
                                    "Refund advance " + referenceNo),
                            new GlVoucherDAO.GlLine(cashBank, BigDecimal.ZERO, voucherAmount,
                                    "Refund via " + cashBankMode))
                    : List.of(
                            new GlVoucherDAO.GlLine(cashBank, voucherAmount, BigDecimal.ZERO,
                                    "Advance received via " + cashBankMode),
                            new GlVoucherDAO.GlLine(customerAdvance, BigDecimal.ZERO, voucherAmount,
                                    "Customer advance " + referenceNo));

            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId,
                    voucherDate != null ? voucherDate : LocalDate.now(), voucherType,
                    narration, sourceModule, sourceId, referenceNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) {
                    conn.rollback(sp);
                }
            } catch (SQLException ex) {
                logger.error("GL advance voucher rollback failed", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, sourceModule, sourceId, referenceNo, voucherAmount, e);
            logger.warn("GL advance order posting queued for retry for {}: {}", referenceNo, e.getMessage());
        }
    }

    private static int resolveCashBankAccount(Map<String, Integer> acc, String mode) {
        return "Cash".equalsIgnoreCase(mode) ? aid(acc, "CASH") : aid(acc, "BANK");
    }

    public static void tryPostSaleVoucher(Connection conn, SaleInvoice inv, int invoiceId, String invoiceNo) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_sale");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty() || aid(acc, "SALES_DOM") <= 0) {
                strictSkip("Missing mandatory GL account SALES_DOM for sale posting");
                conn.releaseSavepoint(sp);
                return;
            }

            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();

            // ── Cr side amounts ──────────────────────────────────────────────
            // netAmount is the invoice value from the sale lines. A credit-note
            // redemption settles the invoice; it must not reduce revenue or GST.
            BigDecimal cgst   = z(inv.getCgstAmount());
            BigDecimal sgst   = z(inv.getSgstAmount());
            BigDecimal igst   = z(inv.getIgstAmount());
            BigDecimal cess   = BigDecimal.ZERO;
            if (inv.getItems() != null) {
                for (var it : inv.getItems()) {
                    if (it.getCessAmount() != null) cess = cess.add(it.getCessAmount());
                }
            }
            BigDecimal totalTax = cgst.add(sgst).add(igst).add(cess);
            // net SALES_DOM credit = netAmount - all taxes (what the business earned from goods)
            BigDecimal netAmt      = z(inv.getNetAmount());
            BigDecimal salesCredit = netAmt.subtract(totalTax).max(BigDecimal.ZERO);

            // ── Dr side ───────────────────────────────────────────────────────
            // 1. Non-Credit payments → Cash or Bank Dr
            for (SalePayment p : SalePaymentUtil.normalize(inv.getPayments())) {
                if (p == null || p.getAmount() == null || p.getAmount().compareTo(BigDecimal.ZERO) <= 0) continue;
                String mode = p.getPaymentMode() != null ? p.getPaymentMode() : "";
                if ("Credit".equalsIgnoreCase(mode)) {
                    // Credit-mode amount owed by customer goes to AR_TRADE Dr
                    int ar = aid(acc, "AR_TRADE");
                    if (ar > 0) {
                        lines.add(new GlVoucherDAO.GlLine(ar, p.getAmount(), BigDecimal.ZERO, "Sale on credit " + invoiceNo));
                    }
                    continue;
                }
                if (SalePaymentUtil.isAdvanceMode(mode)) {
                    int customerAdvance = aid(acc, "CUSTOMER_ADVANCE");
                    if (customerAdvance > 0) {
                        lines.add(new GlVoucherDAO.GlLine(customerAdvance, p.getAmount(), BigDecimal.ZERO,
                                "Advance applied " + invoiceNo));
                    }
                    continue;
                }
                int cashBank = resolveCashBankAccount(acc, mode);
                if (cashBank > 0) {
                    lines.add(new GlVoucherDAO.GlLine(cashBank, p.getAmount(), BigDecimal.ZERO, "Sale " + invoiceNo + " " + mode));
                }
            }

            // 2. Remaining balance owed by customer (credit sale with no explicit Credit payment entry)
            BigDecimal bal = z(inv.getBalanceAmount());
            if (bal.compareTo(BigDecimal.ZERO) > 0 && inv.getCustomerId() > 0) {
                // Only add an AR line if it isn't already covered by a Credit-mode payment entry
                BigDecimal alreadyArDr = lines.stream()
                        .filter(l -> {
                            int arId = aid(acc, "AR_TRADE");
                            return arId > 0 && l.accountId() == arId;
                        })
                        .map(l -> z(l.debit()))
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
                BigDecimal remaining = bal.subtract(alreadyArDr);
                if (remaining.compareTo(BigDecimal.ZERO) > 0) {
                    int ar = aid(acc, "AR_TRADE");
                    if (ar > 0) {
                        lines.add(new GlVoucherDAO.GlLine(ar, remaining, BigDecimal.ZERO, "Balance receivable " + invoiceNo));
                    }
                }
            }

            // Redeeming a customer credit note consumes the customer's credit
            // balance. Add the corresponding AR debit so the voucher balances
            // when cash/bank tender is reduced by the redeemed amount.
            BigDecimal appliedCredit = z(inv.getAppliedCreditAmount());
            if (appliedCredit.compareTo(BigDecimal.ZERO) > 0 && inv.getCustomerId() > 0) {
                int ar = aid(acc, "AR_TRADE");
                if (ar > 0) {
                    lines.add(new GlVoucherDAO.GlLine(ar, appliedCredit, BigDecimal.ZERO,
                            "Redeemed credit note " + invoiceNo));
                }
            }

            BigDecimal loyaltyRedemption = z(inv.getLoyaltyAmountRedeemed());
            if (loyaltyRedemption.compareTo(BigDecimal.ZERO) > 0) {
                int loyalty = aid(acc, "LOYALTY_REDEMPTION");
                if (loyalty > 0) {
                    lines.add(new GlVoucherDAO.GlLine(loyalty, loyaltyRedemption, BigDecimal.ZERO,
                            "Loyalty redemption " + invoiceNo));
                }
            }

            // ── Cr side ───────────────────────────────────────────────────────
            int sales = aid(acc, "SALES_DOM");
            if (sales > 0 && salesCredit.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(new GlVoucherDAO.GlLine(sales, BigDecimal.ZERO, salesCredit, "Net sales revenue " + invoiceNo));
            }
            if (cgst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, cgst, "Output CGST"));
            }
            if (sgst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, sgst, "Output SGST"));
            }
            if (igst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, igst, "Output IGST"));
            }
            if (cess.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CESS");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, cess, "Output CESS"));
            }

            // ── Round-off balancing (tolerance ≤ 0.50) ───────────────────────
            BigDecimal tdr = BigDecimal.ZERO;
            BigDecimal tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.50")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off"));
                    }
                }
            }

            // ── Final balance check ───────────────────────────────────────────
            tdr = BigDecimal.ZERO;
            tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                throw new IllegalStateException("GL sale voucher unbalanced: Dr " + tdr + " vs Cr " + tcr);
            }

            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, inv.getInvoiceDate().toLocalDate(), "SALE",
                    "Sales invoice " + invoiceNo, "SALE", invoiceId, invoiceNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL savepoint rollback failed", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "SALE", invoiceId, invoiceNo, inv.getNetAmount(), e);
            logger.warn("GL sale posting queued for retry for {}: {}", invoiceNo, e.getMessage());
        }
    }


    public static void tryPostSaleReturnVoucher(Connection conn, SaleReturn sr, int returnId, String returnNo) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_sale_ret");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty()) {
                strictSkip("No GL accounts available for sale return posting");
                conn.releaseSavepoint(sp);
                return;
            }
            LocalDate d = sr.getReturnDate() != null ? sr.getReturnDate().toLocalDate() : LocalDate.now();
            BigDecimal taxable = z(sr.getNetAmount()).subtract(z(sr.getTaxAmount()));
            if (taxable.compareTo(BigDecimal.ZERO) < 0) {
                taxable = BigDecimal.ZERO;
            }
            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            int sales = aid(acc, "SALES_DOM");
            if (sales > 0) {
                lines.add(new GlVoucherDAO.GlLine(sales, taxable.max(BigDecimal.ZERO), BigDecimal.ZERO, "Return reversal"));
            }
            if (z(sr.getCgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(sr.getCgstAmount()), BigDecimal.ZERO, "Output CGST reversal"));
            }
            if (z(sr.getSgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(sr.getSgstAmount()), BigDecimal.ZERO, "Output SGST reversal"));
            }
            if (z(sr.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(sr.getIgstAmount()), BigDecimal.ZERO, "Output IGST reversal"));
            }
            BigDecimal cessRet = BigDecimal.ZERO;
            if (sr.getItems() != null) {
                for (var it : sr.getItems()) {
                    if (it.getCessAmount() != null) {
                        cessRet = cessRet.add(z(it.getCessAmount()));
                    }
                }
            }
            if (cessRet.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CESS");
                if (a > 0) {
                    lines.add(new GlVoucherDAO.GlLine(a, cessRet, BigDecimal.ZERO, "Output CESS reversal"));
                }
            }
            // Split the credit side between the customer receivable and the
            // amount physically refunded. A return can partially settle an
            // outstanding invoice before issuing a cash/bank refund.
            String refundMode = sr.getRefundMode() != null ? sr.getRefundMode().toUpperCase() : "";
            BigDecimal actualRefund = z(sr.getRefundAmount()).min(z(sr.getNetAmount())).max(BigDecimal.ZERO);
            BigDecimal receivableCredit = z(sr.getNetAmount()).subtract(actualRefund).max(BigDecimal.ZERO);
            if (receivableCredit.compareTo(BigDecimal.ZERO) > 0) {
                int ar = aid(acc, "AR_TRADE");
                if (ar > 0) {
                    lines.add(new GlVoucherDAO.GlLine(ar, BigDecimal.ZERO, receivableCredit,
                            "Return against receivable"));
                }
            }
            if (actualRefund.compareTo(BigDecimal.ZERO) > 0) {
                int refundAcct = "CASH".equals(refundMode) ? aid(acc, "CASH") : aid(acc, "BANK");
                if (refundAcct <= 0) refundAcct = aid(acc, "AR_TRADE");
                lines.add(new GlVoucherDAO.GlLine(refundAcct, BigDecimal.ZERO, actualRefund,
                        "Refund via " + (refundMode.isEmpty() ? "CREDIT_NOTE" : refundMode)));
            }

            BigDecimal tdr = BigDecimal.ZERO;
            BigDecimal tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.50")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off"));
                    }
                }
            }
            tdr = BigDecimal.ZERO;
            tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                throw new IllegalStateException("GL sale return unbalanced: Dr " + tdr + " vs Cr " + tcr);
            }

            GlVoucherDAO vdao = new GlVoucherDAO();
            vdao.insertVoucherIfAbsent(conn, tenantId, d, "SALE_RETURN", "Sales return " + returnNo,
                    "SALE_RETURN", returnId, returnNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            // Persist failure transactionally within the same connection
            handleGlPostingFailure(conn, "SALE_RETURN", returnId, returnNo, sr.getNetAmount(), e);
            logger.warn("GL sale return queued for retry: {}", e.getMessage());
        }
    }

    public static void tryPostPurchaseVoucher(Connection conn, PurchaseInvoice inv, int invoiceId) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_pur");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty()) {
                strictSkip("No GL accounts available for purchase posting");
                conn.releaseSavepoint(sp);
                return;
            }
            LocalDate d = inv.getInvoiceDate();
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            boolean isRegistered = cs != null && cs.isGstRegistered();

            BigDecimal net = z(inv.getNetAmount());
            BigDecimal other = z(inv.getOtherCharges());
            
            // Gap Fix: Unregistered Retail Shop ITC Suppression
            // If the tenant is not GST registered, they cannot claim Input Tax Credit.
            // The tax paid to the vendor is absorbed into the inventory cost (PURCHASES).
            BigDecimal tax = isRegistered ? z(inv.getTaxAmount()) : BigDecimal.ZERO;
            
            BigDecimal base = net.subtract(tax).subtract(other);
            if (base.compareTo(BigDecimal.ZERO) < 0) {
                base = BigDecimal.ZERO;
            }
            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            int pur = aid(acc, "PURCHASES");
            if (pur > 0 && base.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(new GlVoucherDAO.GlLine(pur, base, BigDecimal.ZERO, "Purchase " + inv.getInvoiceNo()));
            }

            boolean isRcm = inv.isRcmApplicable();
            // Only post GST lines if the company is registered
            if (isRegistered) {
            // ─────────────────────────────────────────────────────────────────
            // GST TAX LINES: branch on Reverse Charge Mechanism (RCM) flag.
            //
            // NON-RCM (standard): supplier charges GST → buyer claims ITC immediately.
            //   Dr GST_IN_CGST/SGST/IGST (ITC asset)   Cr AP_TRADE (full net incl. tax)
            //
            // RCM (§9(3)/§9(4) CGST Act): buyer pays tax directly to government.
            //   Supplier does NOT charge tax → AP_TRADE = base amount only (no tax).
            //   Dr RCM_ITC_CGST/SGST/IGST  (suspended ITC asset — claimable on payment)
            //   Cr RCM_OUT_CGST/SGST/IGST  (output tax liability to government)
            //   AP_TRADE credit = base only (tax excluded from vendor payable).
            // ─────────────────────────────────────────────────────────────────

            // Collect CESS from line items (applies to both RCM and non-RCM)
            BigDecimal cessIn = BigDecimal.ZERO;
            if (inv.getItems() != null) {
                for (var it : inv.getItems()) {
                    if (it.getCessAmount() != null) {
                        cessIn = cessIn.add(z(it.getCessAmount()));
                    }
                }
            }

            if (!isRcm) {
                // ── Standard (non-RCM) ITC path ──────────────────────────────
                if (z(inv.getCgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_CGST");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(inv.getCgstAmount()), BigDecimal.ZERO, "ITC CGST"));
                }
                if (z(inv.getSgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_SGST");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(inv.getSgstAmount()), BigDecimal.ZERO, "ITC SGST"));
                }
                if (z(inv.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_IGST");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, z(inv.getIgstAmount()), BigDecimal.ZERO, "ITC IGST"));
                }
                if (cessIn.compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_CESS");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, cessIn, BigDecimal.ZERO, "ITC CESS"));
                }
            } else {
                // ── RCM path: twin-entry — liability + suspended ITC asset ───
                // The tax is borne by the buyer and will be paid via cash/bank to govt.
                // ITC on RCM is claimable only in the month of actual payment (Rule 86).
                BigDecimal rcmCgst = z(inv.getCgstAmount());
                BigDecimal rcmSgst = z(inv.getSgstAmount());
                BigDecimal rcmIgst = z(inv.getIgstAmount());
                BigDecimal rcmCess = cessIn;

                if (rcmCgst.compareTo(BigDecimal.ZERO) > 0) {
                    int outAcc = aid(acc, "RCM_OUT_CGST");
                    int itcAcc = aid(acc, "RCM_ITC_CGST");
                    if (outAcc > 0) lines.add(new GlVoucherDAO.GlLine(outAcc, BigDecimal.ZERO, rcmCgst, "RCM Tax Liability CGST"));
                    if (itcAcc > 0) lines.add(new GlVoucherDAO.GlLine(itcAcc, rcmCgst, BigDecimal.ZERO, "RCM ITC (suspended) CGST"));
                }
                if (rcmSgst.compareTo(BigDecimal.ZERO) > 0) {
                    int outAcc = aid(acc, "RCM_OUT_SGST");
                    int itcAcc = aid(acc, "RCM_ITC_SGST");
                    if (outAcc > 0) lines.add(new GlVoucherDAO.GlLine(outAcc, BigDecimal.ZERO, rcmSgst, "RCM Tax Liability SGST"));
                    if (itcAcc > 0) lines.add(new GlVoucherDAO.GlLine(itcAcc, rcmSgst, BigDecimal.ZERO, "RCM ITC (suspended) SGST"));
                }
                if (rcmIgst.compareTo(BigDecimal.ZERO) > 0) {
                    int outAcc = aid(acc, "RCM_OUT_IGST");
                    int itcAcc = aid(acc, "RCM_ITC_IGST");
                    if (outAcc > 0) lines.add(new GlVoucherDAO.GlLine(outAcc, BigDecimal.ZERO, rcmIgst, "RCM Tax Liability IGST"));
                    if (itcAcc > 0) lines.add(new GlVoucherDAO.GlLine(itcAcc, rcmIgst, BigDecimal.ZERO, "RCM ITC (suspended) IGST"));
                }
                if (rcmCess.compareTo(BigDecimal.ZERO) > 0) {
                    int outAcc = aid(acc, "RCM_OUT_CESS");
                    int itcAcc = aid(acc, "RCM_ITC_CESS");
                    if (outAcc > 0) lines.add(new GlVoucherDAO.GlLine(outAcc, BigDecimal.ZERO, rcmCess, "RCM Tax Liability Cess"));
                    if (itcAcc > 0) lines.add(new GlVoucherDAO.GlLine(itcAcc, rcmCess, BigDecimal.ZERO, "RCM ITC (suspended) Cess"));
                }
                logger.info("GL RCM posting: invoice={} CGST={} SGST={} IGST={} Cess={}",
                        inv.getInvoiceNo(), rcmCgst, rcmSgst, rcmIgst, rcmCess);
            }
            } // Close if (isRegistered)

            if (other.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "OTHER_PURCHASE_CHARGES");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, other, BigDecimal.ZERO, "Other charges"));
            }

            // For RCM: vendor payable = base only (tax excluded — buyer pays govt directly)
            // For non-RCM: vendor payable = full net (tax is part of invoice value)
            BigDecimal apCredit = isRcm ? base : net;
            int ap = aid(acc, "AP_TRADE");
            if (ap > 0) {
                lines.add(new GlVoucherDAO.GlLine(ap, BigDecimal.ZERO, apCredit, isRcm ? "Vendor payable (RCM base only)" : "Vendor payable"));
            }
            // Round-off tolerance balance check (±0.50 auto-absorb, >0.0001 hard fail)
            BigDecimal tdr = BigDecimal.ZERO;
            BigDecimal tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.50")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off"));
                    }
                }
            }
            // Verify perfect balance after round-off adjustment
            tdr = BigDecimal.ZERO;
            tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                throw new IllegalStateException("GL purchase voucher unbalanced: Dr " + tdr + " vs Cr " + tcr);
            }

            GlVoucherDAO vdao = new GlVoucherDAO();
            vdao.insertVoucherIfAbsent(conn, tenantId, d, "PURCHASE", "Purchase " + inv.getInvoiceNo(),
                    "PURCHASE", invoiceId, inv.getInvoiceNo(), currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "PURCHASE", invoiceId, inv.getInvoiceNo(), z(inv.getNetAmount()), e);
            logger.warn("GL purchase queued for retry: {}", e.getMessage());
        }
    }

    public static void tryPostPurchaseReturnVoucher(Connection conn, PurchaseReturn pr, int returnId) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_pur_ret");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty()) {
                strictSkip("No GL accounts available for purchase return posting");
                conn.releaseSavepoint(sp);
                return;
            }
            LocalDate d = pr.getReturnDate() != null ? pr.getReturnDate().toLocalDate() : LocalDate.now();
            BigDecimal net = z(pr.getNetAmount());
            com.saitech.pos.model.CompanySettings cs = com.saitech.pos.dao.CompanySettingsDAO.getCachedSettings();
            boolean isRegistered = cs != null && cs.isGstRegistered();

            BigDecimal tax = isRegistered ? z(pr.getTaxAmount()) : BigDecimal.ZERO;

            BigDecimal cessRev = BigDecimal.ZERO;
            if (isRegistered && pr.getItems() != null) {
                for (var it : pr.getItems()) {
                    if (it.getCessAmount() != null) {
                        cessRev = cessRev.add(z(it.getCessAmount()));
                    }
                }
            }

            // Tally-grade R-1 Fix: base = totalAmount (pre-tax item net total) - tax - CESS
            BigDecimal base = z(pr.getTotalAmount()).subtract(tax).subtract(cessRev);
            if (base.compareTo(BigDecimal.ZERO) < 0) base = BigDecimal.ZERO;

            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();
            int ap = aid(acc, "AP_TRADE");
            if (ap > 0) {
                lines.add(new GlVoucherDAO.GlLine(ap, net, BigDecimal.ZERO, "Reduce payable"));
            }
            int pur = aid(acc, "PURCHASES");
            if (pur > 0) {
                lines.add(new GlVoucherDAO.GlLine(pur, BigDecimal.ZERO, base, "Purchase reversal"));
            }
            if (isRegistered) {
                if (z(pr.getCgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_CGST");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, z(pr.getCgstAmount()), "ITC reversal"));
                }
                if (z(pr.getSgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_SGST");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, z(pr.getSgstAmount()), "ITC reversal"));
                }
                if (z(pr.getIgstAmount()).compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_IGST");
                    if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, z(pr.getIgstAmount()), "ITC reversal"));
                }
                if (cessRev.compareTo(BigDecimal.ZERO) > 0) {
                    int a = aid(acc, "GST_IN_CESS");
                    if (a > 0) {
                        lines.add(new GlVoucherDAO.GlLine(a, BigDecimal.ZERO, cessRev, "ITC CESS reversal"));
                    }
                }
            } // Close if (isRegistered)

            // Explicit Round-Off posting from pr.getRoundOff()
            BigDecimal roundOff = z(pr.getRoundOff());
            if (roundOff.compareTo(BigDecimal.ZERO) != 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (roundOff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, roundOff, "Round-off"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, roundOff.abs(), BigDecimal.ZERO, "Round-off"));
                    }
                }
            }

            // Fallback balance check and automatic minor drift resolver (0.50 tolerance)
            BigDecimal tdr = BigDecimal.ZERO;
            BigDecimal tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.50")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0) {
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off adjustment"));
                    } else {
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off adjustment"));
                    }
                }
            }

            // Verify perfect balance
            tdr = BigDecimal.ZERO;
            tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                throw new IllegalStateException("GL purchase return voucher unbalanced: Dr " + tdr + " vs Cr " + tcr);
            }

            GlVoucherDAO vdao = new GlVoucherDAO();
            vdao.insertVoucherIfAbsent(conn, tenantId, d, "PURCHASE_RETURN", "Purchase return " + pr.getReturnNo(),
                    "PURCHASE_RETURN", returnId, pr.getReturnNo(), currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "PURCHASE_RETURN", returnId, pr.getReturnNo(), z(pr.getNetAmount()), e);
            logger.warn("GL purchase return queued for retry: {}", e.getMessage());
        }
    }

    public static void tryPostCustomerPaymentVoucher(Connection conn, int paymentId, LocalDate paymentDate,
                                                     BigDecimal amount, String receiptNo, String paymentMode) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_cust_pay");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);

            // Customer receipts expose Cash, Bank Transfer, UPI and Cheque in
            // the UI. Only an explicit Cash receipt belongs in CASH; every
            // other receipt is deposited/settled through the bank-side account.
            boolean isCash = isCashReceiptMode(paymentMode);
            int debitAccountId = aid(acc, customerReceiptDebitAccountCode(paymentMode));

            int ar = aid(acc, "AR_TRADE");
            if (debitAccountId <= 0 || ar <= 0 || amount.compareTo(BigDecimal.ZERO) <= 0) {
                strictSkip("Missing GL account for customer receipt posting");
                conn.releaseSavepoint(sp);
                return;
            }
            List<GlVoucherDAO.GlLine> lines = List.of(
                    new GlVoucherDAO.GlLine(debitAccountId, amount, BigDecimal.ZERO, "Receipt " + receiptNo + (isCash ? "" : " via " + paymentMode)),
                    new GlVoucherDAO.GlLine(ar, BigDecimal.ZERO, amount, "Customer receipt")
            );
            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, paymentDate, "RECEIPT",
                    "Customer payment " + receiptNo, "CUSTOMER_PAYMENT", paymentId, receiptNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "CUSTOMER_PAYMENT", paymentId, receiptNo, amount, e);
            logger.warn("GL customer payment queued for retry: {}", e.getMessage());
        }
    }

    static boolean isCashReceiptMode(String paymentMode) {
        return "Cash".equalsIgnoreCase(paymentMode);
    }

    static String customerReceiptDebitAccountCode(String paymentMode) {
        return isCashReceiptMode(paymentMode) ? "CASH" : "BANK";
    }

    public static void tryPostVendorPaymentVoucher(Connection conn, int paymentId, LocalDate paymentDate,
                                                   BigDecimal amount, String mode) {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_ven_pay");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            int bank = "Cash".equalsIgnoreCase(mode) ? aid(acc, "CASH") : aid(acc, "BANK");
            int ap = aid(acc, "AP_TRADE");
            if (bank <= 0 || ap <= 0 || amount.compareTo(BigDecimal.ZERO) <= 0) {
                strictSkip("Missing GL account for vendor payment posting");
                conn.releaseSavepoint(sp);
                return;
            }
            List<GlVoucherDAO.GlLine> lines = List.of(
                    new GlVoucherDAO.GlLine(ap, amount, BigDecimal.ZERO, "Vendor payment"),
                    new GlVoucherDAO.GlLine(bank, BigDecimal.ZERO, amount, "Payment " + mode)
            );
            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, paymentDate, "PAYMENT",
                    "Vendor payment", "VENDOR_PAYMENT", paymentId, "VPAY-" + paymentId, currentUserId(), lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "VENDOR_PAYMENT", paymentId, "VPAY-" + paymentId, amount, e);
            logger.warn("GL vendor payment queued for retry: {}", e.getMessage());
        }
    }

    /**
     * Posts a double-entry GL voucher for cash movements (withdrawals or float additions).
     * For CASH_OUT (withdrawals):
     *   Debit: Expense / Asset / Equity account (e.g. PETTY_EXPENSES, BANK, OWNER_DRAWINGS, SAFE_CASH)
     *   Credit: CASH (Cash in Hand)
     * For CASH_IN (float additions):
     *   Debit: CASH (Cash in Hand)
     *   Credit: Contra account (e.g. BANK, OWNER_DRAWINGS)
     */
    public static void tryPostCashMovementVoucher(Connection conn, CashMovement movement) {
        if (movement == null || movement.getAmount() == null || movement.getAmount().compareTo(BigDecimal.ZERO) <= 0) {
            return;
        }
        int tenantId = movement.getTenantId() > 0 ? movement.getTenantId() : TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_cash_mov");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);

            int cashAcc = aid(acc, "CASH");
            if (cashAcc <= 0) {
                strictSkip("Missing mandatory GL account CASH for cash movement posting");
                conn.releaseSavepoint(sp);
                return;
            }

            String cat = movement.getCategory() != null ? movement.getCategory().toUpperCase() : "";
            String contraCode = switch (cat) {
                case "BANK_DEPOSIT" -> "BANK";
                case "OWNER_DRAWING" -> "OWNER_DRAWINGS";
                case "PETTY_EXPENSE" -> "PETTY_EXPENSES";
                case "SAFE_DROP" -> "SAFE_CASH";
                default -> "PETTY_EXPENSES";
            };

            int contraAcc = aid(acc, contraCode);
            if (contraAcc <= 0) {
                contraAcc = aid(acc, "OTHER_PURCHASE_CHARGES");
                if (contraAcc <= 0) {
                    contraAcc = aid(acc, "BANK");
                }
            }
            if (contraAcc <= 0) {
                strictSkip("Missing contra GL account " + contraCode + " for cash movement posting");
                conn.releaseSavepoint(sp);
                return;
            }

            BigDecimal amount = movement.getAmount();
            String narration = (movement.isCashOut() ? "Cash withdrawal: " : "Cash addition: ") +
                    movement.getCategoryDisplayName() +
                    (movement.getRecipientName() != null && !movement.getRecipientName().isBlank() ? " (" + movement.getRecipientName() + ")" : "") +
                    (movement.getReason() != null && !movement.getReason().isBlank() ? " - " + movement.getReason() : "");

            List<GlVoucherDAO.GlLine> lines;
            String voucherType;
            if (movement.isCashOut()) {
                voucherType = "PAYMENT";
                // Cash leaves till: Debit Contra, Credit CASH
                lines = List.of(
                        new GlVoucherDAO.GlLine(contraAcc, amount, BigDecimal.ZERO, narration),
                        new GlVoucherDAO.GlLine(cashAcc, BigDecimal.ZERO, amount, "Cash withdrawn from till")
                );
            } else {
                voucherType = "RECEIPT";
                // Cash enters till: Debit CASH, Credit Contra
                lines = List.of(
                        new GlVoucherDAO.GlLine(cashAcc, amount, BigDecimal.ZERO, "Cash added into till"),
                        new GlVoucherDAO.GlLine(contraAcc, BigDecimal.ZERO, amount, narration)
                );
            }

            LocalDate voucherDate = movement.getMovementDate() != null ? movement.getMovementDate() : LocalDate.now();
            int userId = movement.getPerformedBy() != null ? movement.getPerformedBy() : currentUserId();

            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, voucherDate, voucherType,
                    narration, "CASH_MOVEMENT", (int) movement.getId(), movement.getMovementNo(), userId, lines);
            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL rollback", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "CASH_MOVEMENT", (int) movement.getId(), movement.getMovementNo(), movement.getAmount(), e);
            logger.warn("GL cash movement queued for retry: {}", e.getMessage());
        }
    }

    /**
     * Posts a reversal GL voucher when a sale invoice is cancelled.
     * Mirrors tryPostSaleVoucher in reverse: debits Sales/GST output, credits Cash/AR.
     * Uses source_module=SALE_CANCEL so insertVoucherIfAbsent enforces idempotency.
     * Savepoint-isolated — failure does NOT roll back the POS cancellation.
     */
    public static void tryPostSaleCancellationVoucher(Connection conn, SaleInvoice inv, int invoiceId, String invoiceNo) {
        int tenantId = TenantContext.getCurrentTenantId();

        // FIX R-9: Cancellation Orphan Guard
        if (hasUnresolvedGlFailure(conn, tenantId, "SALE", invoiceId)) {
            logger.warn("GL cancellation skipped for invoice {} because the original sale failed to post to the ledger.", invoiceNo);
            if (Constants.STRICT_ACCOUNTING_MODE) {
                throw new RuntimeException("Strict accounting mode blocked cancellation because original sale GL posting is unresolved: " + invoiceNo);
            }
            return;
        }

        Savepoint sp = null;
        try {
            sp = conn.setSavepoint("gl_sale_cancel");
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);
            Map<String, Integer> acc = glAccountDAO.loadCodeToId(conn, tenantId);
            if (acc.isEmpty() || aid(acc, "SALES_DOM") <= 0) {
                strictSkip("Missing mandatory GL account SALES_DOM for cancellation posting");
                conn.releaseSavepoint(sp);
                return;
            }

            BigDecimal taxable = z(inv.getTaxableAmount());
            BigDecimal cgst    = z(inv.getCgstAmount());
            BigDecimal sgst    = z(inv.getSgstAmount());
            BigDecimal igst    = z(inv.getIgstAmount());
            BigDecimal net     = z(inv.getNetAmount());

            List<GlVoucherDAO.GlLine> lines = new ArrayList<>();

            // Debit: reverse the sales revenue (was Credit on original sale)
            int sales = aid(acc, "SALES_DOM");
            if (sales > 0 && taxable.compareTo(BigDecimal.ZERO) > 0) {
                lines.add(new GlVoucherDAO.GlLine(sales, taxable, BigDecimal.ZERO, "Cancel reversal " + invoiceNo));
            }
            // Debit: reverse output GST liabilities
            if (cgst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, cgst, BigDecimal.ZERO, "Output CGST reversal"));
            }
            if (sgst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_SGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, sgst, BigDecimal.ZERO, "Output SGST reversal"));
            }
            if (igst.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_IGST");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, igst, BigDecimal.ZERO, "Output IGST reversal"));
            }
            // CESS reversal
            BigDecimal cess = BigDecimal.ZERO;
            if (inv.getItems() != null) {
                for (var it : inv.getItems()) {
                    if (it.getCessAmount() != null) cess = cess.add(z(it.getCessAmount()));
                }
            }
            if (cess.compareTo(BigDecimal.ZERO) > 0) {
                int a = aid(acc, "GST_OUT_CESS");
                if (a > 0) lines.add(new GlVoucherDAO.GlLine(a, cess, BigDecimal.ZERO, "Output CESS reversal"));
            }

            // Credit: reduce Cash/AR (reverses the original debit on the asset side)
            // Use payments list if available; fall back to net amount against AR
            boolean paymentLinesAdded = false;
            if (inv.getPayments() != null && !inv.getPayments().isEmpty()) {
                for (SalePayment p : SalePaymentUtil.normalize(inv.getPayments())) {
                    if (p == null || p.getAmount() == null || p.getAmount().compareTo(BigDecimal.ZERO) <= 0) continue;
                    String mode = p.getPaymentMode() != null ? p.getPaymentMode() : "";
                    if ("Credit".equalsIgnoreCase(mode)) {
                        int ar = aid(acc, "AR_TRADE");
                        if (ar > 0) {
                            lines.add(new GlVoucherDAO.GlLine(ar, BigDecimal.ZERO, p.getAmount(), "Cancel credit sale " + invoiceNo));
                            paymentLinesAdded = true;
                        }
                        continue;
                    }
                    int cashBank = "Cash".equalsIgnoreCase(mode) ? aid(acc, "CASH") : aid(acc, "BANK");
                    if (cashBank > 0) {
                        lines.add(new GlVoucherDAO.GlLine(cashBank, BigDecimal.ZERO, p.getAmount(), "Cancel refund " + mode));
                        paymentLinesAdded = true;
                    }
                }
            }
            BigDecimal appliedCredit = z(inv.getAppliedCreditAmount());
            if (appliedCredit.compareTo(BigDecimal.ZERO) > 0) {
                int ar = aid(acc, "AR_TRADE");
                if (ar > 0) {
                    lines.add(new GlVoucherDAO.GlLine(ar, BigDecimal.ZERO, appliedCredit,
                            "Cancel redeemed credit note " + invoiceNo));
                    paymentLinesAdded = true;
                }
            }
            BigDecimal loyaltyRedemption = z(inv.getLoyaltyAmountRedeemed());
            if (loyaltyRedemption.compareTo(BigDecimal.ZERO) > 0) {
                int loyalty = aid(acc, "LOYALTY_REDEMPTION");
                if (loyalty > 0) {
                    lines.add(new GlVoucherDAO.GlLine(loyalty, BigDecimal.ZERO, loyaltyRedemption,
                            "Cancel loyalty redemption " + invoiceNo));
                    paymentLinesAdded = true;
                }
            }
            if (!paymentLinesAdded && net.compareTo(BigDecimal.ZERO) > 0) {
                // Fallback: credit AR (handles credit sales cancellation)
                int ar = aid(acc, "AR_TRADE");
                int cash = aid(acc, "CASH");
                int target = ar > 0 ? ar : cash;
                if (target > 0) {
                    lines.add(new GlVoucherDAO.GlLine(target, BigDecimal.ZERO, net, "Cancel reversal " + invoiceNo));
                }
            }

            if (lines.isEmpty()) {
                strictSkip("No GL cancellation lines could be generated");
                conn.releaseSavepoint(sp);
                return;
            }

            // Balance check with round-off tolerance
            BigDecimal tdr = BigDecimal.ZERO, tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                tdr = tdr.add(z(l.debit()));
                tcr = tcr.add(z(l.credit()));
            }
             BigDecimal diff = tdr.subtract(tcr);
            if (diff.abs().compareTo(BigDecimal.ZERO) > 0 && diff.abs().compareTo(new BigDecimal("0.50")) <= 0) {
                int rnd = aid(acc, "ROUND_OFF");
                if (rnd > 0) {
                    if (diff.compareTo(BigDecimal.ZERO) > 0)
                        lines.add(new GlVoucherDAO.GlLine(rnd, BigDecimal.ZERO, diff, "Round-off"));
                    else
                        lines.add(new GlVoucherDAO.GlLine(rnd, diff.abs(), BigDecimal.ZERO, "Round-off"));
                }
            }
            tdr = BigDecimal.ZERO; tcr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) { tdr = tdr.add(z(l.debit())); tcr = tcr.add(z(l.credit())); }
            if (tdr.subtract(tcr).abs().compareTo(new BigDecimal("0.0001")) > 0) {
                throw new IllegalStateException("GL cancel voucher unbalanced: Dr " + tdr + " vs Cr " + tcr);
            }

            LocalDate vdate = inv.getInvoiceDate() != null ? inv.getInvoiceDate().toLocalDate() : LocalDate.now();
            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, vdate, "SALE_CANCEL",
                    "Sale cancelled " + invoiceNo, "SALE_CANCEL", invoiceId, invoiceNo, currentUserId(), lines);
            conn.releaseSavepoint(sp);
            logger.info("GL cancellation reversal posted for invoice {}", invoiceNo);
        } catch (SQLException e) {
            try {
                if (sp != null) conn.rollback(sp);
            } catch (SQLException ex) {
                logger.error("GL cancel rollback failed", ex);
                throw new RuntimeException("GL savepoint rollback failed; original error: " + e.getMessage(), ex);
            }
            handleGlPostingFailure(conn, "SALE_CANCEL", invoiceId, invoiceNo, null, e);
            logger.warn("GL sale cancellation posting queued for retry for {}: {}", invoiceNo, e.getMessage());
        }
    }

    // ============================================================
    // G-1 FIX: GL Posting Failure Persistence
    // Tracks silent GL failures in gl_posting_failure table so
    // operators can identify and manually reconcile unposted vouchers.
    // ============================================================

    /**
     * Records a GL posting failure to the gl_posting_failure table.
     * Uses ON CONFLICT DO UPDATE to increment retry count on repeated failures.
     * Uses the parent connection so the failure record is part of the same transaction —
     * guaranteeing the failure is recorded if and only if the parent commits.
     * Throws RuntimeException (unchecked) on insert failure so callers abort the transaction
     * without needing to declare checked exceptions.
     */
    private static void recordGlFailure(Connection conn, String sourceModule, int sourceId,
                                        String referenceNo, BigDecimal netAmount,
                                        String errorMessage) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "INSERT INTO gl_posting_failure "
                + "(tenant_id, source_module, source_id, reference_no, net_amount, error_message, voucher_type, retry_count) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?, 1) "
                + "ON CONFLICT (tenant_id, source_module, source_id) WHERE resolved = FALSE "
                + "DO UPDATE SET error_message = EXCLUDED.error_message, "
                + "retry_count = gl_posting_failure.retry_count + 1, "
                + "created_at = CURRENT_TIMESTAMP";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, sourceModule);
            ps.setInt(3, sourceId);
            ps.setString(4, referenceNo);
            ps.setBigDecimal(5, netAmount);
            ps.setString(6, errorMessage != null && errorMessage.length() > 2000
                    ? errorMessage.substring(0, 2000) : errorMessage);
            ps.setString(7, sourceModule);
            ps.executeUpdate();
            logger.warn("GL_FAILURE RECORDED module={} id={} ref={}", sourceModule, sourceId, referenceNo);
        } catch (SQLException ex) {
            // Cannot queue the GL failure — escalate as unchecked so the parent transaction aborts
            logger.error("CRITICAL: GL failure could not be recorded for {}/{} — aborting transaction",
                    sourceModule, sourceId, ex);
            throw new RuntimeException("GL failure recording failed for " + sourceModule + "/" + sourceId, ex);
        }
    }

    /**
     * Marks a previously-failed GL posting as resolved (e.g., after manual retry succeeds).
     */
    public static void resolveGlFailure(int tenantId, String sourceModule, int sourceId) {
        String sql = "UPDATE gl_posting_failure SET resolved = TRUE, resolved_at = CURRENT_TIMESTAMP "
                + "WHERE tenant_id = ? AND source_module = ? AND source_id = ? AND resolved = FALSE";
        try (Connection c = DatabaseUtil.getConnection();
             PreparedStatement ps = c.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, sourceModule);
            ps.setInt(3, sourceId);
            ps.executeUpdate();
        } catch (SQLException ex) {
            logger.error("Failed to resolve GL failure record for {}/{}: {}", sourceModule, sourceId, ex.getMessage());
        }
    }

    /**
     * Checks if there is an unresolved GL posting failure for a given transaction.
     */
    public static boolean hasUnresolvedGlFailure(Connection conn, int tenantId, String sourceModule, int sourceId) {
        String sql = "SELECT 1 FROM gl_posting_failure "
                + "WHERE tenant_id = ? AND source_module = ? AND source_id = ? AND resolved = FALSE";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, sourceModule);
            ps.setInt(3, sourceId);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException ex) {
            logger.error("Failed to check GL failure status for {}/{}: {}", sourceModule, sourceId, ex.getMessage());
            return false;
        }
    }

    public static void tryPostManualJournalVoucher(Connection conn, LocalDate voucherDate, String narration,
                                                   List<GlVoucherDAO.GlLine> lines, int createdBy) throws SQLException {
        int tenantId = TenantContext.getCurrentTenantId();
        Savepoint sp = null;
        String referenceNo = "JV-" + System.currentTimeMillis();
        int sourceId = Math.toIntExact(Math.floorMod(System.nanoTime(), Integer.MAX_VALUE));
        try {
            sp = conn.setSavepoint("gl_manual_jv");

            // Validate debits and credits
            BigDecimal dr = BigDecimal.ZERO;
            BigDecimal cr = BigDecimal.ZERO;
            for (GlVoucherDAO.GlLine l : lines) {
                dr = dr.add(l.debit() == null ? BigDecimal.ZERO : l.debit());
                cr = cr.add(l.credit() == null ? BigDecimal.ZERO : l.credit());
            }
            if (dr.compareTo(BigDecimal.ZERO) == 0 && cr.compareTo(BigDecimal.ZERO) == 0) {
                strictSkip("Manual journal voucher has no debit or credit impact");
                conn.releaseSavepoint(sp);
                return;
            }
            if (dr.subtract(cr).abs().compareTo(new BigDecimal("0.001")) > 0) {
                throw new IllegalStateException("Manual JV is unbalanced: Debit=" + dr + " Credit=" + cr);
            }

            // Ensure accounts exist and load code-to-id mapping for validation
            GlAccountDAO glAccountDAO = new GlAccountDAO();
            glAccountDAO.ensureTenantAccounts(conn, tenantId);

            new GlVoucherDAO().insertVoucherIfAbsent(conn, tenantId, voucherDate, "JOURNAL",
                    narration, "MANUAL_JV", sourceId, referenceNo, createdBy, lines);

            conn.releaseSavepoint(sp);
        } catch (SQLException e) {
            if (sp != null) {
                try {
                    conn.rollback(sp);
                } catch (SQLException ex) {
                    throw e;
                }
            }
            logger.error("Failed to post manual journal voucher: {}", narration, e);
            handleGlPostingFailure(conn, "MANUAL_JV", sourceId, referenceNo, BigDecimal.ZERO, e);
            throw e; // Rethrow because it's a manual action and the UI needs to know it failed
        }
    }
}
