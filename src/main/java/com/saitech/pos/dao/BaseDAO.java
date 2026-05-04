package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public abstract class BaseDAO<T> {
    private static final Logger logger = LoggerFactory.getLogger(BaseDAO.class);

    protected abstract String getTableName();
    protected abstract T mapResultSetToEntity(ResultSet rs) throws SQLException;
    protected abstract void setInsertParameters(PreparedStatement ps, T entity) throws SQLException;
    protected abstract void setUpdateParameters(PreparedStatement ps, T entity) throws SQLException;

    public List<T> getAll() {
        List<T> list = new ArrayList<>();
        String sql = "SELECT * FROM " + getTableName() + " WHERE tenant_id = ? ORDER BY name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapResultSetToEntity(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in BaseDAO for table {}: {}", getTableName(), e.getMessage(), e);
        }
        return list;
    }

    public T getById(int id) {
        String sql = "SELECT * FROM " + getTableName() + " WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToEntity(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in BaseDAO for table {}: {}", getTableName(), e.getMessage(), e);
        }
        return null;
    }

    public T findByName(String name) {
        String sql = "SELECT * FROM " + getTableName() + " WHERE name = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, name);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToEntity(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in findByName for table {}: {}", getTableName(), e.getMessage(), e);
        }
        return null;
    }

    public List<T> search(String query) {
        List<T> list = new ArrayList<>();
        String sql = "SELECT * FROM " + getTableName() + " WHERE name ILIKE ? AND tenant_id = ? ORDER BY name LIMIT 50";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, "%" + query + "%");
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapResultSetToEntity(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in BaseDAO for table {}: {}", getTableName(), e.getMessage(), e);
        }
        return list;
    }

    public boolean save(T entity) {
        if (getId(entity) == 0) {
            return insert(entity);
        } else {
            return update(entity);
        }
    }

    protected abstract int getId(T entity);

    protected boolean insert(T entity) {
        String sql = buildInsertQuery();

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            setInsertParameters(ps, entity);
            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        setId(entity, keys.getInt(1));
                    }
                }
                return true;
            }
        } catch (SQLException e) {
            logger.error("Database error in BaseDAO for table {}: {}", getTableName(), e.getMessage(), e);
        }
        return false;
    }

    protected boolean update(T entity) {
        String sql = buildUpdateQuery();

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            setUpdateParameters(ps, entity);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Database error in BaseDAO for table {}: {}", getTableName(), e.getMessage(), e);
        }
        return false;
    }

    public boolean delete(int id) {
        String sql = "DELETE FROM " + getTableName() + " WHERE id = ? AND tenant_id = ?";
        long startTime = System.currentTimeMillis();

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            boolean success = ps.executeUpdate() > 0;
            long duration = System.currentTimeMillis() - startTime;
            if (duration > 1000) {
                logger.warn("DB SLOW_QUERY time={}ms operation=DELETE table={}", duration, getTableName());
            }
            return success;
        } catch (SQLException e) {
            logger.error("Error in delete for table {} and ID {}: {}", getTableName(), id, e.getMessage(), e);
        }
        return false;
    }

    protected abstract String buildInsertQuery();
    protected abstract String buildUpdateQuery();
    protected abstract void setId(T entity, int id);
}