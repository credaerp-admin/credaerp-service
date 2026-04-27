package com.saitech.pos.util;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.sql.CallableStatement;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * JDBC proxy wrappers that automatically feed health diagnostics metrics.
 */
public final class MonitoringJdbc {
    private static final String QUERY_TYPE = "JDBC_QUERY";

    private MonitoringJdbc() {
    }

    public static Connection wrapConnection(Connection delegate) {
        if (delegate == null) {
            return null;
        }
        if (Proxy.isProxyClass(delegate.getClass())) {
            return delegate;
        }
        ResourceAuditor.getInstance().trackConnection(delegate);
        InvocationHandler handler = new ConnectionHandler(delegate);
        return (Connection) Proxy.newProxyInstance(
                delegate.getClass().getClassLoader(),
                new Class<?>[]{Connection.class},
                handler
        );
    }

    private static final class ConnectionHandler implements InvocationHandler {
        private final Connection delegate;

        private ConnectionHandler(Connection delegate) {
            this.delegate = delegate;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String methodName = method.getName();
            if ("close".equals(methodName)) {
                try {
                    return method.invoke(delegate, args);
                } finally {
                    ResourceAuditor.getInstance().markClosed(delegate);
                }
            }

            if ("prepareStatement".equals(methodName) || "prepareCall".equals(methodName)) {
                String sql = extractSql(args);
                try {
                    Object stmt = method.invoke(delegate, args);
                    if (stmt instanceof CallableStatement callableStatement) {
                        return wrapCallableStatement(callableStatement, sql);
                    }
                    if (stmt instanceof PreparedStatement preparedStatement) {
                        return wrapPreparedStatement(preparedStatement, sql);
                    }
                    return stmt;
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }

            if ("createStatement".equals(methodName)) {
                try {
                    Object stmt = method.invoke(delegate, args);
                    if (stmt instanceof Statement statement) {
                        return wrapStatement(statement, null);
                    }
                    return stmt;
                } catch (InvocationTargetException e) {
                    throw e.getCause();
                }
            }

            return invokeDelegate(delegate, method, args);
        }
    }

    private static PreparedStatement wrapPreparedStatement(PreparedStatement delegate, String sqlTemplate) {
        ResourceAuditor.getInstance().trackPreparedStatement(delegate);
        InvocationHandler handler = new StatementHandler(delegate, sqlTemplate, PreparedStatement.class);
        return (PreparedStatement) Proxy.newProxyInstance(
                delegate.getClass().getClassLoader(),
                new Class<?>[]{PreparedStatement.class},
                handler
        );
    }

    private static CallableStatement wrapCallableStatement(CallableStatement delegate, String sqlTemplate) {
        ResourceAuditor.getInstance().trackPreparedStatement(delegate);
        InvocationHandler handler = new StatementHandler(delegate, sqlTemplate, CallableStatement.class);
        return (CallableStatement) Proxy.newProxyInstance(
                delegate.getClass().getClassLoader(),
                new Class<?>[]{CallableStatement.class},
                handler
        );
    }

    private static Statement wrapStatement(Statement delegate, String sqlTemplate) {
        InvocationHandler handler = new StatementHandler(delegate, sqlTemplate, Statement.class);
        return (Statement) Proxy.newProxyInstance(
                delegate.getClass().getClassLoader(),
                new Class<?>[]{Statement.class},
                handler
        );
    }

    private static ResultSet wrapResultSet(ResultSet delegate) {
        if (delegate == null) {
            return null;
        }
        ResourceAuditor.getInstance().trackResultSet(delegate);
        InvocationHandler handler = new ResultSetHandler(delegate);
        return (ResultSet) Proxy.newProxyInstance(
                delegate.getClass().getClassLoader(),
                new Class<?>[]{ResultSet.class},
                handler
        );
    }

    private static final class StatementHandler implements InvocationHandler {
        private final Statement delegate;
        private final String sqlTemplate;
        private final Class<?> apiType;

        private StatementHandler(Statement delegate, String sqlTemplate, Class<?> apiType) {
            this.delegate = delegate;
            this.sqlTemplate = sqlTemplate;
            this.apiType = apiType;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String methodName = method.getName();

            if ("close".equals(methodName)) {
                try {
                    return method.invoke(delegate, args);
                } finally {
                    ResourceAuditor.getInstance().markClosed(delegate);
                }
            }

            if ("executeQuery".equals(methodName)
                    || "executeUpdate".equals(methodName)
                    || "execute".equals(methodName)
                    || "executeLargeUpdate".equals(methodName)
                    || "executeBatch".equals(methodName)
                    || "executeLargeBatch".equals(methodName)) {
                String query = resolveQuery(args, sqlTemplate);
                long startNs = System.nanoTime();
                try {
                    Object result = method.invoke(delegate, args);
                    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    ApplicationHealthMonitor.getInstance().recordQueryExecution(query, elapsedMs);
                    ApplicationHealthMonitor.getInstance().recordTransactionSuccess();

                    if (result instanceof ResultSet resultSet) {
                        return wrapResultSet(resultSet);
                    }
                    return result;
                } catch (InvocationTargetException e) {
                    long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;
                    ApplicationHealthMonitor.getInstance().recordQueryExecution(query, elapsedMs);
                    Throwable cause = e.getCause();
                    if (cause instanceof SQLException sqlException) {
                        ApplicationHealthMonitor.getInstance().recordTransactionFailure(QUERY_TYPE, sqlException.getMessage());
                    } else {
                        ApplicationHealthMonitor.getInstance().recordTransactionFailure(QUERY_TYPE, String.valueOf(cause));
                    }
                    throw cause;
                }
            }

            if ("getResultSet".equals(methodName)) {
                Object result = invokeDelegate(delegate, method, args);
                if (result instanceof ResultSet resultSet) {
                    return wrapResultSet(resultSet);
                }
                return result;
            }

            if ("unwrap".equals(methodName) || "isWrapperFor".equals(methodName)) {
                return handleWrapperMethods(methodName, args, delegate, apiType);
            }

            return invokeDelegate(delegate, method, args);
        }
    }

    private static final class ResultSetHandler implements InvocationHandler {
        private final ResultSet delegate;

        private ResultSetHandler(ResultSet delegate) {
            this.delegate = delegate;
        }

        @Override
        public Object invoke(Object proxy, Method method, Object[] args) throws Throwable {
            String methodName = method.getName();
            if ("close".equals(methodName)) {
                try {
                    return method.invoke(delegate, args);
                } finally {
                    ResourceAuditor.getInstance().markClosed(delegate);
                }
            }
            if ("unwrap".equals(methodName) || "isWrapperFor".equals(methodName)) {
                return handleWrapperMethods(methodName, args, delegate, ResultSet.class);
            }
            return invokeDelegate(delegate, method, args);
        }
    }

    private static Object invokeDelegate(Object delegate, Method method, Object[] args) throws Throwable {
        try {
            return method.invoke(delegate, args);
        } catch (InvocationTargetException e) {
            throw e.getCause();
        }
    }

    private static Object handleWrapperMethods(String methodName, Object[] args, Object delegate, Class<?> apiType)
            throws SQLException {
        if (args == null || args.length == 0 || !(args[0] instanceof Class<?> requested)) {
            return "isWrapperFor".equals(methodName) ? false : null;
        }

        if ("isWrapperFor".equals(methodName)) {
            return requested.isAssignableFrom(delegate.getClass()) || requested.isAssignableFrom(apiType);
        }

        if (requested.isAssignableFrom(delegate.getClass())) {
            return delegate;
        }
        throw new SQLException("Not a wrapper for " + requested.getName());
    }

    private static String extractSql(Object[] args) {
        if (args != null && args.length > 0 && args[0] instanceof String sql && !sql.isBlank()) {
            return sql;
        }
        return "<prepared-statement>";
    }

    private static String resolveQuery(Object[] args, String fallback) {
        if (args != null && args.length > 0 && args[0] instanceof String sql && !sql.isBlank()) {
            return sql;
        }
        return fallback != null ? fallback : "<statement>";
    }
}
