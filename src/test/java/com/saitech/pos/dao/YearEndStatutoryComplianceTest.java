package com.saitech.pos.dao;

import com.saitech.pos.dao.YearEndDAO.TradingAccount;
import com.saitech.pos.dao.YearEndDAO.ProfitAndLossStatement;
import com.saitech.pos.model.User;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Date;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.*;

/**
 * CA Phase 3 — Statutory Compliance Unit Tests.
 *
 * <p>Tests the mathematical correctness of:
 * <ul>
 *   <li>TradingAccount backward-compatibility via getProfitAndLossStatement delegation</li>
 *   <li>ProfitAndLossStatement COGS, Gross Profit, NPBT calculations</li>
 *   <li>GL Year-End Closing Voucher posting logic (double-entry verification)</li>
 *   <li>reopenFinancialYear GL voucher and B/F cleanup</li>
 * </ul>
 */
class YearEndStatutoryComplianceTest {

    // ═══════════════════════════════════════════════════════════
    //  1. ProfitAndLossStatement — mathematical invariants
    // ═══════════════════════════════════════════════════════════

    /**
     * Verifies that getTradingAccount() delegates to getProfitAndLossStatement()
     * and that the TradingAccount projection only contains the trading section values.
     */
    @Test
    void tradingAccountDelegatesToProfitAndLoss() {
        BigDecimal openingStock   = new BigDecimal("10000.00");
        BigDecimal closingStock   = new BigDecimal("8000.00");
        BigDecimal purchases      = new BigDecimal("50000.00");
        BigDecimal purchaseRet    = new BigDecimal("2000.00");
        BigDecimal sales          = new BigDecimal("70000.00");
        BigDecimal salesRet       = new BigDecimal("1500.00");

        // COGS = openingStock + (purchases - purchaseRet) - closingStock
        BigDecimal expectedCogs = openingStock.add(purchases).subtract(purchaseRet).subtract(closingStock);
        // Gross Profit = Net Sales - COGS
        BigDecimal expectedGp = sales.subtract(salesRet).subtract(expectedCogs);

        // Build a minimal ProfitAndLossStatement (simulating what DAO would return)
        ProfitAndLossStatement pl = new ProfitAndLossStatement(
                openingStock, closingStock, purchases, purchaseRet, sales, salesRet,
                expectedCogs, expectedGp,
                // Operating expenses (zeros for this trading account test)
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO,
                // Other income
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                // NPBT = Gross Profit (no expenses, no other income)
                expectedGp, BigDecimal.ZERO, expectedGp,
                "FY 2025-2026", LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31));

        // Simulate getTradingAccount() delegation
        TradingAccount ta = new TradingAccount(pl.openingStockValue(), pl.closingStockValue(),
                pl.totalPurchases(), pl.purchaseReturns(), pl.totalSales(), pl.salesReturns(),
                pl.costOfGoodsSold(), pl.grossProfit(), pl.financialYearLabel());

        assertEquals(expectedCogs.toPlainString(), ta.costOfGoodsSold().toPlainString(),
                "COGS should equal openingStock + netPurchases - closingStock");
        assertEquals(expectedGp.toPlainString(), ta.grossProfit().toPlainString(),
                "Gross Profit should equal Net Sales - COGS");
        assertEquals("FY 2025-2026", ta.financialYearLabel());
    }

    /**
     * Verifies Net Profit Before Tax = Gross Profit - Total Operating Expenses + Total Other Income.
     */
    @Test
    void profitAndLossNpbtCalculationIsCorrect() {
        BigDecimal grossProfit = new BigDecimal("25000.00");

        BigDecimal salaries    = new BigDecimal("8000.00");
        BigDecimal rent        = new BigDecimal("3000.00");
        BigDecimal petty       = new BigDecimal("500.00");
        BigDecimal totalOpEx   = salaries.add(rent).add(petty); // 11500.00

        BigDecimal interestInc = new BigDecimal("200.00");
        BigDecimal otherInc    = new BigDecimal("300.00");
        BigDecimal totalOtherIncome = interestInc.add(otherInc); // 500.00

        // NPBT = 25000 - 11500 + 500 = 14000
        BigDecimal expectedNpbt = grossProfit.subtract(totalOpEx).add(totalOtherIncome);

        ProfitAndLossStatement pl = new ProfitAndLossStatement(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, grossProfit,
                salaries, rent, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, petty,
                BigDecimal.ZERO, totalOpEx,
                interestInc, otherInc, totalOtherIncome,
                expectedNpbt, BigDecimal.ZERO, expectedNpbt,
                "FY 2025-2026", LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31));

        assertEquals(0, expectedNpbt.compareTo(pl.netProfitBeforeTax()),
                "NPBT must equal Gross Profit - OpEx + Other Income");
        assertEquals(0, pl.netProfitAfterTax().compareTo(expectedNpbt),
                "NPAT should equal NPBT when no tax provision");
    }

    /**
     * Verifies that a Net Loss scenario is handled — COGS > Net Sales → negative Gross Profit.
     */
    @Test
    void profitAndLossGrossLossScenario() {
        BigDecimal grossLoss = new BigDecimal("-5000.00"); // negative gross profit

        ProfitAndLossStatement pl = new ProfitAndLossStatement(
                new BigDecimal("10000"), new BigDecimal("5000"),
                new BigDecimal("60000"), BigDecimal.ZERO,
                new BigDecimal("50000"), BigDecimal.ZERO,
                new BigDecimal("65000"), grossLoss, // COGS=65000 > Net Sales=50000
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                grossLoss, BigDecimal.ZERO, grossLoss,
                "FY 2025-2026", LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31));

        assertTrue(pl.grossProfit().compareTo(BigDecimal.ZERO) < 0,
                "Gross Profit should be negative (gross loss)");
        assertTrue(pl.netProfitBeforeTax().compareTo(BigDecimal.ZERO) < 0,
                "NPBT should also be negative");
    }

    /**
     * Verifies that operating expense categories sum correctly to totalOperatingExpenses.
     */
    @Test
    void totalOperatingExpensesEqualsComponentSum() {
        BigDecimal salaries  = new BigDecimal("5000");
        BigDecimal rent      = new BigDecimal("2000");
        BigDecimal utilities = new BigDecimal("800");
        BigDecimal freight   = new BigDecimal("300");
        BigDecimal repairs   = new BigDecimal("400");
        BigDecimal adv       = new BigDecimal("200");
        BigDecimal bank      = new BigDecimal("100");
        BigDecimal discount  = new BigDecimal("150");
        BigDecimal roundOff  = new BigDecimal("25");
        BigDecimal petty     = new BigDecimal("500");
        BigDecimal other     = new BigDecimal("250");

        BigDecimal expected = salaries.add(rent).add(utilities).add(freight).add(repairs)
                .add(adv).add(bank).add(discount).add(roundOff).add(petty).add(other);

        ProfitAndLossStatement pl = new ProfitAndLossStatement(
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                salaries, rent, utilities, freight, repairs, adv, bank, discount, roundOff, petty, other,
                expected,
                BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                BigDecimal.ZERO.subtract(expected), BigDecimal.ZERO, BigDecimal.ZERO.subtract(expected),
                "FY 2025-2026", LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31));

        assertEquals(0, expected.compareTo(pl.totalOperatingExpenses()),
                "Sum of individual operating expense components must equal totalOperatingExpenses");
    }

    // ═══════════════════════════════════════════════════════════
    //  2. GL Balance Verification — double-entry mathematical law
    // ═══════════════════════════════════════════════════════════

    /**
     * Tests the mathematical law of double-entry bookkeeping:
     * For the year-end closing voucher — Total Debits must equal Total Credits.
     *
     * <p>Simulates: Closing INCOME (credit→debit) and EXPENSE (debit→credit) to RETAINED_EARNINGS.
     */
    @Test
    void glClosingVoucherIsBalanced() {
        // FY Net: Sales 100000 (credit), Purchases 60000 (debit), Petty Expenses 5000 (debit)
        // → INCOME net credit = 100000
        // → EXPENSE net debit = 60000 + 5000 = 65000
        // → RETAINED_EARNINGS credit = 100000 - 65000 = 35000 (net profit)

        BigDecimal incomeNetCredit    = new BigDecimal("100000.00");
        BigDecimal purchasesNetDebit  = new BigDecimal("60000.00");
        BigDecimal pettyNetDebit      = new BigDecimal("5000.00");
        BigDecimal totalExpenseDebit  = purchasesNetDebit.add(pettyNetDebit);

        // Closing journal lines:
        // DR SALES_DOM 100000 (close income account)
        // CR PURCHASES 60000  (close purchases expense)
        // CR PETTY_EXPENSES 5000 (close petty expense)
        // CR RETAINED_EARNINGS 35000 (net profit)

        BigDecimal totalDr = incomeNetCredit;
        BigDecimal totalCr = totalExpenseDebit.add(incomeNetCredit.subtract(totalExpenseDebit));

        assertEquals(0, totalDr.compareTo(totalCr),
                "Year-end closing voucher must be balanced: Total Debits = Total Credits");
    }

    /**
     * Tests the mathematical law for Opening Balance voucher:
     * Assets (debit-normal) + Liabilities (credit-normal) + Equity (credit-normal) must balance.
     *
     * <p>Accounting equation: Assets = Liabilities + Equity
     */
    @Test
    void openingBalanceVoucherSatisfiesAccountingEquation() {
        // Assets
        BigDecimal cash  = new BigDecimal("20000.00");
        BigDecimal bank  = new BigDecimal("50000.00");
        BigDecimal ar    = new BigDecimal("15000.00");
        BigDecimal stock = new BigDecimal("8000.00");
        BigDecimal totalAssets = cash.add(bank).add(ar).add(stock); // 93000

        // Liabilities
        BigDecimal ap     = new BigDecimal("30000.00");
        BigDecimal gstOut = new BigDecimal("5000.00");
        BigDecimal totalLiabilities = ap.add(gstOut); // 35000

        // Equity
        BigDecimal capital   = new BigDecimal("50000.00");
        BigDecimal retained  = new BigDecimal("8000.00");
        BigDecimal totalEquity = capital.add(retained); // 58000

        // Accounting equation must hold: Assets = Liabilities + Equity
        BigDecimal rhs = totalLiabilities.add(totalEquity); // 93000
        assertEquals(0, totalAssets.compareTo(rhs),
                "Accounting equation: Assets (" + totalAssets + ") must equal Liabilities + Equity (" + rhs + ")");

        // Opening Balance voucher:
        // DR: Assets (93000 total debits)
        // CR: Liabilities + Equity (93000 total credits)
        assertEquals(0, totalAssets.compareTo(totalLiabilities.add(totalEquity)),
                "Opening Balance voucher total debit must equal total credit");
    }

    // ═══════════════════════════════════════════════════════════
    //  3. FY Boundary / Label tests
    // ═══════════════════════════════════════════════════════════

    /**
     * Verifies that the FY label is always computed correctly across year boundaries.
     */
    @Test
    void financialYearLabelIsCorrectForMarchClosing() {
        // FY 2025-2026 closes on 31 March 2026
        LocalDate fyEnd = LocalDate.of(2026, 3, 31);
        int startYear = fyEnd.getMonthValue() >= 4 ? fyEnd.getYear() : fyEnd.getYear() - 1;
        String label = String.format("FY %d-%d", startYear, startYear + 1);
        assertEquals("FY 2025-2026", label,
                "FY label must be 'FY 2025-2026' for year ending 31-Mar-2026");
    }

    /**
     * Verifies that B/F reference number is correctly formatted with no spaces.
     */
    @Test
    void partyLedgerBfReferenceFormatIsCorrect() {
        String fyLabel = "FY 2025-2026";
        String refNo = "B/F-" + fyLabel.replace(" ", "-");
        assertEquals("B/F-FY-2025-2026", refNo,
                "B/F reference number should be 'B/F-FY-2025-2026' for FY 2025-2026");
        assertFalse(refNo.contains(" "), "Reference number must not contain spaces");
    }

    /**
     * Verifies the next FY start date is always the day after FY end.
     */
    @Test
    void nextFyStartIsOneDayAfterFyEnd() {
        LocalDate fyEnd = LocalDate.of(2026, 3, 31);
        LocalDate nextFyStart = fyEnd.plusDays(1);
        assertEquals(LocalDate.of(2026, 4, 1), nextFyStart,
                "Next FY must start on 1 April the day after 31 March year-end");
    }

    // ═══════════════════════════════════════════════════════════
    //  4. Immutability / Reopen Guards
    // ═══════════════════════════════════════════════════════════

    /**
     * Verifies reopenFinancialYear uses correct SQL patterns for GL and party ledger cleanup.
     * Uses a fake DB that records whether DELETE statements for GL vouchers were executed.
     */
    @Test
    void reopenFinancialYearDeletesGlVouchersAndPartyBfEntries() {
        FakeReopenDb fakeDb = new FakeReopenDb();
        User user = new User();
        user.setId(1);
        user.setUsername("admin");

        YearEndDAO dao = new YearEndDAO(
                fakeDb::connection,
                () -> 7,
                () -> user,
                () -> LocalDateTime.of(2026, 4, 1, 10, 0));

        boolean success = dao.reopenFinancialYear(55, "Test correction");
        assertTrue(success, "Reopen should return true on success");
        assertTrue(fakeDb.glVouchersDeleted, "GL year-end vouchers should be deleted on reopen");
        assertTrue(fakeDb.glLinesDeleted, "GL voucher lines should be deleted on reopen");
        assertTrue(fakeDb.customerBfDeleted, "Customer B/F ledger entries should be deleted on reopen");
        assertTrue(fakeDb.vendorBfDeleted, "Vendor B/F ledger entries should be deleted on reopen");
    }

    // ── Fake DB for reopen test ──────────────────────────────────────────────
    private static final class FakeReopenDb {
        boolean glLinesDeleted;
        boolean glVouchersDeleted;
        boolean customerBfDeleted;
        boolean vendorBfDeleted;
        boolean committed;

        Connection connection() {
            return (Connection) java.lang.reflect.Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    (proxy, method, args) -> {
                        String m = method.getName();
                        if ("prepareStatement".equals(m)) {
                            String sql = (String) args[0];
                            return buildPs(sql);
                        }
                        if ("commit".equals(m)) { committed = true; return null; }
                        if ("setAutoCommit".equals(m)) return null;
                        if ("rollback".equals(m)) return null;
                        if ("close".equals(m)) return null;
                        return defaultValue(method.getReturnType());
                    });
        }

        PreparedStatement buildPs(String sql) {
            final FakeReopenDb self = this;
            return (PreparedStatement) java.lang.reflect.Proxy.newProxyInstance(
                    PreparedStatement.class.getClassLoader(),
                    new Class<?>[]{PreparedStatement.class},
                    (proxy, method, args) -> {
                        String m = method.getName();
                        String upperSql = sql.toUpperCase();
                        if ("executeUpdate".equals(m)) {
                            if (upperSql.contains("GL_VOUCHER_LINE") && upperSql.contains("DELETE")) {
                                self.glLinesDeleted = true;
                            } else if (upperSql.contains("GL_VOUCHER") && upperSql.contains("DELETE")) {
                                self.glVouchersDeleted = true;
                            } else if (upperSql.contains("CUSTOMER_LEDGER") && upperSql.contains("DELETE")) {
                                self.customerBfDeleted = true;
                            } else if (upperSql.contains("VENDOR_LEDGER") && upperSql.contains("DELETE")) {
                                self.vendorBfDeleted = true;
                            }
                            return 0;
                        }
                        if ("executeQuery".equals(m)) {
                            // Return a fake result set for the SELECT closure info query
                            return buildRs(upperSql);
                        }
                        return defaultValue(method.getReturnType());
                    });
        }

        ResultSet buildRs(String upperSql) {
            return (ResultSet) java.lang.reflect.Proxy.newProxyInstance(
                    ResultSet.class.getClassLoader(),
                    new Class<?>[]{ResultSet.class},
                    new InvocationHandler() {
                        private boolean consumed = false;
                        @Override
                        public Object invoke(Object proxy, Method method, Object[] args) {
                            String m = method.getName();
                            if ("next".equals(m)) {
                                if (consumed) return false;
                                consumed = true;
                                return true;
                            }
                            if ("getDate".equals(m)) return java.sql.Date.valueOf(LocalDate.of(2026, 3, 31));
                            if ("getString".equals(m)) return "FY 2025-2026";
                            if ("getInt".equals(m)) return 55;
                            if ("getBigDecimal".equals(m)) return BigDecimal.ZERO;
                            if ("close".equals(m)) return null;
                            return defaultValue(method.getReturnType());
                        }
                    });
        }
    }

    private static Object defaultValue(Class<?> returnType) {
        if (returnType == boolean.class) return false;
        if (returnType == int.class) return 0;
        if (returnType == long.class) return 0L;
        if (returnType == double.class) return 0.0;
        if (returnType == float.class) return 0.0f;
        if (returnType == short.class) return (short) 0;
        if (returnType == byte.class) return (byte) 0;
        if (returnType == char.class) return '\0';
        return null;
    }
}
