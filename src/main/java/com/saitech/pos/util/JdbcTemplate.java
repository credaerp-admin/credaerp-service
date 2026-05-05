package com.saitech.pos.util;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * A lightweight JDBC template to safely manage Connection, PreparedStatement, 
 * and ResultSet lifecycles. Prevents connection leaks and reduces DAO boilerplate.
 */
public class JdbcTemplate {
    private static final Logger logger = LoggerFactory.getLogger(JdbcTemplate.class);

    @FunctionalInterface
    public interface RowMapper<T> {
        T mapRow(ResultSet rs) throws SQLException;
    }

    /**
     * Executes a query that is expected to return a list of objects.
     */
    public static <T> List<T> query(String sql, RowMapper<T> rowMapper, Object... params) {
        List<T> results = new ArrayList<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
             
            setParameters(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    results.add(rowMapper.mapRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database query failed: {}", sql, e);
        }
        return results;
    }

    /**
     * Executes a query that is expected to return a single object or null.
     */
    public static <T> T queryForObject(String sql, RowMapper<T> rowMapper, Object... params) {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
             
            setParameters(ps, params);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rowMapper.mapRow(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database queryForObject failed: {}", sql, e);
        }
        return null;
    }

    /**
     * Executes an insert, update, or delete operation.
     * @return the number of affected rows.
     */
    public static int update(String sql, Object... params) {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
             
            setParameters(ps, params);
            return ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Database update failed: {}", sql, e);
            return 0;
        }
    }

    /**
     * Executes an insert operation and returns the generated primary key.
     * @return the generated ID, or -1 if failed.
     */
    public static int insertAndReturnKey(String sql, Object... params) {
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
             
            setParameters(ps, params);
            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet rs = ps.getGeneratedKeys()) {
                    if (rs.next()) {
                        return rs.getInt(1);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Database insertAndReturnKey failed: {}", sql, e);
        }
        return -1;
    }

    private static void setParameters(PreparedStatement ps, Object... params) throws SQLException {
        if (params != null) {
            for (int i = 0; i < params.length; i++) {
                ps.setObject(i + 1, params[i]);
            }
        }
    }
}
