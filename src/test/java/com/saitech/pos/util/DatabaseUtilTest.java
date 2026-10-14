package com.saitech.pos.util;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

public class DatabaseUtilTest {
    @AfterEach
    void tearDown() {
        DatabaseUtil.resetTestHooks();
        DatabaseUtil.closePool();
    }

    @Test
    void retriesWhenPoolInitializationThrowsRuntimeException() throws SQLException {
        Connection mockConnection = createNoOpConnection();
        AtomicInteger attempts = new AtomicInteger();

        DatabaseUtil.setRetrySleeperForTest(delayMs -> {});
        DatabaseUtil.setDataSourceFactoryForTest((HikariConfig config) -> {
            if (attempts.getAndIncrement() == 0) {
                throw new RuntimeException("database unavailable");
            }
            return new FixedConnectionDataSource(mockConnection);
        });

        Connection connection = DatabaseUtil.getConnection();

        assertSame(mockConnection, connection);
        assertEquals(2, attempts.get());
    }

    @Test
    void wrapsPoolInitializationFailureAsSQLExceptionAfterRetries() {
        AtomicInteger attempts = new AtomicInteger();

        DatabaseUtil.setRetrySleeperForTest(delayMs -> {});
        DatabaseUtil.setDataSourceFactoryForTest((HikariConfig config) -> {
            attempts.incrementAndGet();
            throw new RuntimeException("database unavailable");
        });

        SQLException exception = assertThrows(SQLException.class, DatabaseUtil::getConnection);

        assertEquals(3, attempts.get());
        assertNotNull(exception.getCause());
        assertEquals("database unavailable", exception.getCause().getMessage());
    }

    @Test
    void closesBorrowedConnectionWhenTenantSessionSetupFails() {
        AtomicInteger closeCalls = new AtomicInteger();
        Connection failingConnection = (Connection) Proxy.newProxyInstance(
                DatabaseUtilTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("close")) {
                        closeCalls.incrementAndGet();
                        return null;
                    }
                    if (method.getName().equals("prepareStatement")) {
                        return createFailingPreparedStatement();
                    }
                    return defaultValue(method.getReturnType());
                });

        DatabaseUtil.setRetrySleeperForTest(delayMs -> {});
        DatabaseUtil.setDataSourceFactoryForTest(config -> new FixedConnectionDataSource(failingConnection));

        assertThrows(SQLException.class, DatabaseUtil::getConnection);
        assertEquals(1, closeCalls.get(), "a failed session setup must return its borrowed connection without retrying");
    }

    private static Connection createNoOpConnection() {
        return (Connection) Proxy.newProxyInstance(
                DatabaseUtilTest.class.getClassLoader(),
                new Class<?>[]{Connection.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("prepareStatement")) {
                        return createNoOpPreparedStatement();
                    }
                    Class<?> returnType = method.getReturnType();
                    if (returnType == boolean.class) {
                        return false;
                    }
                    if (returnType == int.class) {
                        return 0;
                    }
                    if (returnType == long.class) {
                        return 0L;
                    }
                    if (returnType == float.class) {
                        return 0f;
                    }
                    if (returnType == double.class) {
                        return 0d;
                    }
                    return null;
                });
    }

    private static java.sql.PreparedStatement createNoOpPreparedStatement() {
        return (java.sql.PreparedStatement) Proxy.newProxyInstance(
                DatabaseUtilTest.class.getClassLoader(),
                new Class<?>[]{java.sql.PreparedStatement.class},
                (proxy, method, args) -> {
                    Class<?> returnType = method.getReturnType();
                    if (returnType == boolean.class) {
                        return false;
                    }
                    if (returnType == int.class) {
                        return 0;
                    }
                    if (returnType == long.class) {
                        return 0L;
                    }
                    if (returnType == float.class) {
                        return 0f;
                    }
                    if (returnType == double.class) {
                        return 0d;
                    }
                    return null;
                });
    }

    private static java.sql.PreparedStatement createFailingPreparedStatement() {
        return (java.sql.PreparedStatement) Proxy.newProxyInstance(
                DatabaseUtilTest.class.getClassLoader(),
                new Class<?>[]{java.sql.PreparedStatement.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("execute")) {
                        throw new SQLException("session setup failed");
                    }
                    return defaultValue(method.getReturnType());
                });
    }

    private static Object defaultValue(Class<?> returnType) {
        if (returnType == boolean.class) return false;
        if (returnType == int.class) return 0;
        if (returnType == long.class) return 0L;
        if (returnType == float.class) return 0f;
        if (returnType == double.class) return 0d;
        return null;
    }

    private static final class FixedConnectionDataSource extends HikariDataSource {
        private final Connection connection;

        private FixedConnectionDataSource(Connection connection) {
            this.connection = connection;
        }

        @Override
        public Connection getConnection() {
            return connection;
        }
    }
}
