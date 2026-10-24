package com.saitech.pos.dao;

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
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class YearEndDAOTest {
    private FakeYearEndDb fakeDb;
    private User currentUser;
    private YearEndDAO yearEndDAO;

    @BeforeEach
    void setUp() {
        fakeDb = new FakeYearEndDb();
        currentUser = new User();
        currentUser.setId(11);
        currentUser.setUsername("auditor");

        yearEndDAO = new YearEndDAO(
                fakeDb::connection,
                () -> 7,
                () -> currentUser,
                () -> LocalDateTime.of(2026, 3, 31, 18, 45));
    }

    @Test
    void closeFinancialYearCreatesSnapshotAndAudit() {
        YearEndDAO.YearEndResult result = yearEndDAO.closeFinancialYear(
                LocalDate.of(2025, 4, 1),
                LocalDate.of(2026, 3, 31));

        assertEquals(55, result.closureId());
        assertEquals("FY 2025-2026", result.financialYearLabel());
        assertEquals(3, result.itemCount());
        assertEquals(42, result.totalQuantity());
        assertEquals(new BigDecimal("1250.50"), result.totalCostValue());
        assertEquals(new BigDecimal("2100.75"), result.totalMrpValue());

        assertTrue(fakeDb.autoCommitDisabled);
        assertTrue(fakeDb.snapshotExecuted);
        assertTrue(fakeDb.summaryLoaded);
        assertTrue(fakeDb.summaryUpdated);
        assertTrue(fakeDb.auditInserted);
        assertTrue(fakeDb.committed);
        assertTrue(fakeDb.closed);
        assertEquals(Date.valueOf("2026-03-31"), fakeDb.closureDate);
        assertEquals("auditor", fakeDb.auditUsername);
    }

    @Test
    void preFlightCheckReturnsExpectedAggregates() {
        YearEndDAO.PreFlightResult result = yearEndDAO.preFlightCheck(LocalDate.of(2025, 4, 1), LocalDate.of(2026, 3, 31));

        assertEquals(0, result.unclosedShifts());
        assertEquals(0, result.heldSales());
        assertEquals(0, result.activeAdvanceOrders());
        assertEquals(0, result.unfiledGstMonths());
        assertEquals(0, result.negativeStockItems());
        assertTrue(result.alreadyClosed());
    }

    @Test
    void isYearClosedChecksDatabase() {
        assertTrue(yearEndDAO.isYearClosed(LocalDate.of(2026, 1, 1)));
    }

    @Test
    void reopenFinancialYearUpdatesStatusAndAudit() {
        boolean success = yearEndDAO.reopenFinancialYear(55, "Mistake in entries");

        assertTrue(success);
        assertTrue(fakeDb.unlocked);
        assertTrue(fakeDb.statusUpdated);
        assertTrue(fakeDb.auditInserted);
        assertTrue(fakeDb.committed);
    }

    @Test
    void closeFinancialYearRejectsDuplicateClosureDate() {
        fakeDb.throwDuplicateOnClosure = true;

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> yearEndDAO.closeFinancialYear(
                        LocalDate.of(2025, 4, 1),
                        LocalDate.of(2026, 3, 31)));

        assertTrue(ex.getMessage().contains("already been closed"));
        assertTrue(fakeDb.rolledBack);
        assertTrue(fakeDb.closed);
    }

    private static final class FakeYearEndDb {
        private boolean throwDuplicateOnClosure;
        private boolean autoCommitDisabled;
        private boolean snapshotExecuted;
        private boolean summaryLoaded;
        private boolean summaryUpdated;
        private boolean auditInserted;
        private boolean unlocked;
        private boolean statusUpdated;
        private boolean archivalExecuted;
        private boolean committed;
        private boolean rolledBack;
        private boolean closed;
        private Date closureDate;
        private String auditUsername;

        private Connection connection() {
            return (Connection) Proxy.newProxyInstance(
                    Connection.class.getClassLoader(),
                    new Class<?>[]{Connection.class},
                    new ConnectionHandler(this));
        }
    }

    private static final class ConnectionHandler implements InvocationHandler {
        private final FakeYearEndDb fakeDb;

        private ConnectionHandler(FakeYearEndDb fakeDb) {
            this.fakeDb = fakeDb;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("prepareStatement".equals(name)) {
                return createPreparedStatement(fakeDb, (String) args[0]);
            }
            if ("setAutoCommit".equals(name)) {
                fakeDb.autoCommitDisabled = Boolean.FALSE.equals(args[0]);
                return null;
            }
            if ("commit".equals(name)) {
                fakeDb.committed = true;
                return null;
            }
            if ("rollback".equals(name)) {
                fakeDb.rolledBack = true;
                return null;
            }
            if ("close".equals(name)) {
                fakeDb.closed = true;
                return null;
            }
            if ("isClosed".equals(name)) {
                return fakeDb.closed;
            }
            return defaultValue(method.getReturnType());
        }
    }

    private static PreparedStatement createPreparedStatement(FakeYearEndDb fakeDb, String sql) {
        StatementType type = StatementType.fromSql(sql);
        return (PreparedStatement) Proxy.newProxyInstance(
                PreparedStatement.class.getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                new PreparedStatementHandler(fakeDb, type, sql));
    }

    private static final class PreparedStatementHandler implements InvocationHandler {
        private final FakeYearEndDb fakeDb;
        private final StatementType type;
        private final String sql;

        private PreparedStatementHandler(FakeYearEndDb fakeDb, StatementType type, String sql) {
            this.fakeDb = fakeDb;
            this.type = type;
            this.sql = sql;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String name = method.getName();
            if ("setDate".equals(name) && type == StatementType.CLOSURE_HEADER) {
                fakeDb.closureDate = (Date) args[1];
                return null;
            }
            if ("setString".equals(name) && type == StatementType.AUDIT_LOG && Integer.valueOf(6).equals(args[0])) {
                fakeDb.auditUsername = (String) args[1];
                return null;
            }
            if ("executeQuery".equals(name) && type == StatementType.CLOSURE_HEADER) {
                if (fakeDb.throwDuplicateOnClosure) {
                    throw new SQLException("duplicate", "23505");
                }
                return createClosureResultSet();
            }
            if ("executeQuery".equals(name) && type == StatementType.SUMMARY_LOAD) {
                fakeDb.summaryLoaded = true;
                if (sql != null && sql.toUpperCase().contains("FINANCIAL_YEAR_CLOSURE") && sql.toUpperCase().contains("COUNT(*)")) {
                    return (ResultSet) Proxy.newProxyInstance(
                            ResultSet.class.getClassLoader(),
                            new Class<?>[]{ResultSet.class},
                            new ResultSetHandler(ResultSetKind.CLOSURE_CHECK));
                }
                return createSummaryResultSet();
            }
            // GL account COUNT(*) — return 1 so ensureTenantAccounts sees accounts already exist
            if ("executeQuery".equals(name) && type == StatementType.GL_ACCOUNT_COUNT) {
                return (ResultSet) Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[]{ResultSet.class},
                        new ResultSetHandler(ResultSetKind.GL_COUNT));
            }
            // All other GL / party-ledger queries — empty result set
            if ("executeQuery".equals(name) && type == StatementType.GL_NOOP) {
                return (ResultSet) Proxy.newProxyInstance(
                        ResultSet.class.getClassLoader(),
                        new Class<?>[]{ResultSet.class},
                        new ResultSetHandler(ResultSetKind.EMPTY));
            }
            if ("executeUpdate".equals(name) && type == StatementType.GL_NOOP) {
                return 0;
            }
            if ("executeBatch".equals(name) && type == StatementType.GL_NOOP) {
                return new int[0];
            }
            if ("executeUpdate".equals(name) && type == StatementType.SNAPSHOT_INSERT) {
                fakeDb.snapshotExecuted = true;
                return 3;
            }
            if ("executeUpdate".equals(name) && type == StatementType.SUMMARY_UPDATE) {
                fakeDb.summaryUpdated = true;
                return 1;
            }
            if ("executeUpdate".equals(name) && type == StatementType.AUDIT_LOG) {
                fakeDb.auditInserted = true;
                return 1;
            }
            if ("executeUpdate".equals(name) && type == StatementType.TRANSACTION_UNLOCK) {
                fakeDb.unlocked = true;
                return 10;
            }
            if ("executeUpdate".equals(name) && type == StatementType.STATUS_UPDATE) {
                fakeDb.statusUpdated = true;
                return 1;
            }
            if ("executeUpdate".equals(name) && type == StatementType.ARCHIVAL) {
                fakeDb.archivalExecuted = true;
                return 100;
            }
            return defaultValue(method.getReturnType());
        }
    }

    private static ResultSet createClosureResultSet() {
        return (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                new ResultSetHandler(ResultSetKind.CLOSURE_KEY));
    }

    private static ResultSet createSummaryResultSet() {
        return (ResultSet) Proxy.newProxyInstance(
                ResultSet.class.getClassLoader(),
                new Class<?>[]{ResultSet.class},
                new ResultSetHandler(ResultSetKind.SUMMARY));
    }

    private static final class ResultSetHandler implements InvocationHandler {
        private final ResultSetKind kind;
        private boolean consumed;

        private ResultSetHandler(ResultSetKind kind) {
            this.kind = kind;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) {
            String name = method.getName();
            // EMPTY kind — simulates zero rows (used for GL queries in unit tests)
            if (kind == ResultSetKind.EMPTY) {
                if ("next".equals(name) || "close".equals(name)) return false;
                return defaultValue(method.getReturnType());
            }
            if ("next".equals(name)) {
                if (consumed) {
                    return false;
                }
                consumed = true;
                return true;
            }
            if ("getInt".equals(name)) {
                // GL_COUNT kind — used by ensureTenantAccounts COUNT(*) FROM gl_account
                if (kind == ResultSetKind.GL_COUNT) {
                    return 5; // Any value > 0 means "accounts exist, skip copy"
                }
                if (kind == ResultSetKind.CLOSURE_KEY) {
                    return 55;
                }
                if (kind == ResultSetKind.CLOSURE_CHECK) {
                    return 1;
                }
                String column = String.valueOf(args[0]);
                if ("item_count".equals(column)) {
                    return 3;
                }
                if ("total_quantity".equals(column)) {
                    return 42;
                }
            }
            if ("getBigDecimal".equals(name) && kind == ResultSetKind.SUMMARY) {
                String column = String.valueOf(args[0]);
                if ("total_cost_value".equals(column)) {
                    return new BigDecimal("1250.50");
                }
                if ("total_mrp_value".equals(column)) {
                    return new BigDecimal("2100.75");
                }
            }
            if ("getDate".equals(name)) {
                return java.sql.Date.valueOf(LocalDate.of(2026, 3, 31));
            }
            if ("getString".equals(name)) {
                if (kind == ResultSetKind.CLOSURE_KEY) {
                    return "FY 2025-2026";
                }
                String column = String.valueOf(args[0]);
                if ("status".equals(column)) {
                    return "CLOSED";
                }
                return "FY 2025-2026";
            }
            return defaultValue(method.getReturnType());
        }
    }

    private enum StatementType {
        CLOSURE_HEADER,
        SNAPSHOT_INSERT,
        SUMMARY_LOAD,
        SUMMARY_UPDATE,
        AUDIT_LOG,
        TRANSACTION_UNLOCK,
        STATUS_UPDATE,
        ARCHIVAL,
        GL_ACCOUNT_COUNT,   // COUNT(*) FROM gl_account — return 1 so ensureTenantAccounts skips copy
        GL_NOOP;            // Any other GL / party-ledger query — silently returns empty result

        private static StatementType fromSql(String sql) {
            String cleanSql = sql.trim().toUpperCase();
            // GL account bootstrap check must be classified before the generic COUNT(*) branch
            if (cleanSql.contains("FROM GL_ACCOUNT") && cleanSql.contains("COUNT(*)")) {
                return GL_ACCOUNT_COUNT;
            }
            // All other GL / party-ledger reads or writes during closing/reopening
            if (cleanSql.contains("GL_ACCOUNT") || cleanSql.contains("GL_VOUCHER")
                    || cleanSql.contains("CUSTOMER_LEDGER") || cleanSql.contains("VENDOR_LEDGER")
                    || cleanSql.contains("ITC_") || cleanSql.contains("GST_FILING")
                    || cleanSql.contains("GST_PERIOD") || cleanSql.contains("INVOICE_COUNTER")
                    || cleanSql.contains("FINANCIAL_YEAR_CLOSURE_GST")
                    || cleanSql.contains("FROM CUSTOMER") || cleanSql.contains("FROM VENDOR")
                    || cleanSql.contains("INTO CUSTOMER") || cleanSql.contains("INTO VENDOR")) {
                return GL_NOOP;
            }
            if (cleanSql.startsWith("INSERT INTO FINANCIAL_YEAR_CLOSURE ")) {
                return CLOSURE_HEADER;
            }
            if (cleanSql.startsWith("INSERT INTO FINANCIAL_YEAR_CLOSURE_BATCH") || cleanSql.startsWith("INSERT INTO FINANCIAL_YEAR_CLOSURE_ITEM")) {
                return SNAPSHOT_INSERT;
            }
            if (cleanSql.contains("COUNT(*)")) {
                return SUMMARY_LOAD;
            }
            if (cleanSql.startsWith("UPDATE FINANCIAL_YEAR_CLOSURE SET STATUS")) {
                return STATUS_UPDATE;
            }
            if (cleanSql.startsWith("UPDATE FINANCIAL_YEAR_CLOSURE SET")) {
                return SUMMARY_UPDATE;
            }
            if (cleanSql.startsWith("UPDATE SALES_INVOICE SET LOCKED") || cleanSql.startsWith("UPDATE PURCHASE_INVOICE SET LOCKED")) {
                return TRANSACTION_UNLOCK;
            }
            if (cleanSql.startsWith("INSERT INTO AUDIT_LOG")) {
                return AUDIT_LOG;
            }
            if (cleanSql.startsWith("INSERT INTO AUDIT_LOG_ARCHIVE") || cleanSql.startsWith("DELETE FROM AUDIT_LOG") ||
                cleanSql.startsWith("INSERT INTO INVENTORY_LEDGER_ARCHIVE") || cleanSql.startsWith("DELETE FROM INVENTORY_LEDGER")) {
                return ARCHIVAL;
            }
            // Add catch-all for complex pre-flight queries if needed
            return SUMMARY_LOAD;
        }
    }

    private enum ResultSetKind {
        CLOSURE_KEY,
        SUMMARY,
        CLOSURE_CHECK,
        GL_COUNT,  // Returns getInt(1)=1 — simulates gl_account COUNT(*) > 0
        EMPTY      // Returns next()=false immediately — simulates no rows from GL queries
    }

    private static Object defaultValue(Class<?> returnType) {
        if (!returnType.isPrimitive()) {
            return null;
        }
        if (returnType == boolean.class) {
            return false;
        }
        if (returnType == int.class) {
            return 0;
        }
        if (returnType == long.class) {
            return 0L;
        }
        if (returnType == double.class) {
            return 0D;
        }
        if (returnType == float.class) {
            return 0F;
        }
        if (returnType == short.class) {
            return (short) 0;
        }
        if (returnType == byte.class) {
            return (byte) 0;
        }
        if (returnType == char.class) {
            return '\0';
        }
        return null;
    }
}
