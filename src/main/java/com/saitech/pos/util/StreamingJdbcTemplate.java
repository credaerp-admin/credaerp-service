package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * JDBC helper for large reports. PostgreSQL only streams result sets when the
 * connection is outside auto-commit and the statement is forward-only with a
 * positive fetch size.
 */
public final class StreamingJdbcTemplate {
    private static final Logger logger = LoggerFactory.getLogger(StreamingJdbcTemplate.class);
    public static final int DEFAULT_FETCH_SIZE = 1_000;

    private StreamingJdbcTemplate() {
    }

    @FunctionalInterface
    public interface ParameterBinder {
        void bind(PreparedStatement ps) throws SQLException;
    }

    @FunctionalInterface
    public interface RowHandler {
        void handle(ResultSet rs) throws Exception;
    }

    public record StreamOptions(int fetchSize, int queryTimeoutSeconds) {
        public static StreamOptions defaults() {
            return new StreamOptions(DEFAULT_FETCH_SIZE, 0);
        }

        public StreamOptions {
            if (fetchSize <= 0) {
                fetchSize = DEFAULT_FETCH_SIZE;
            }
            if (queryTimeoutSeconds < 0) {
                queryTimeoutSeconds = 0;
            }
        }
    }

    public static long streamQuery(String sql, ParameterBinder binder, RowHandler handler) throws Exception {
        return streamQuery(sql, binder, handler, StreamOptions.defaults());
    }

    public static long streamQuery(String sql, ParameterBinder binder, RowHandler handler, StreamOptions options)
            throws Exception {
        long rows = 0;
        long start = System.currentTimeMillis();
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            boolean completed = false;
            try {
                try (PreparedStatement ps = conn.prepareStatement(
                        sql,
                        ResultSet.TYPE_FORWARD_ONLY,
                        ResultSet.CONCUR_READ_ONLY)) {
                    ps.setFetchSize(options.fetchSize());
                    if (options.queryTimeoutSeconds() > 0) {
                        ps.setQueryTimeout(options.queryTimeoutSeconds());
                    }
                    if (binder != null) {
                        binder.bind(ps);
                    }
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            handler.handle(rs);
                            rows++;
                        }
                    }
                }
                conn.commit();
                completed = true;
            } finally {
                if (!completed) {
                    conn.rollback();
                }
                conn.setAutoCommit(previousAutoCommit);
            }
        } catch (Exception e) {
            logger.error("Streaming query failed after {} rows: {}", rows, sql, e);
            throw e;
        } finally {
            long elapsed = System.currentTimeMillis() - start;
            if (elapsed > 5_000) {
                logger.info("Streaming query completed rows={} elapsedMs={}", rows, elapsed);
            }
        }
        return rows;
    }
}
