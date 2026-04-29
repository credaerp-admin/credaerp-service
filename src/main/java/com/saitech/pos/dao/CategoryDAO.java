package com.saitech.pos.dao;

import com.saitech.pos.model.Category;
import com.saitech.pos.util.TenantContext;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.saitech.pos.util.QueryResultCache;

public class CategoryDAO extends BaseDAO<Category> {
    private static final Logger logger = LoggerFactory.getLogger(CategoryDAO.class);

    @Override
    protected String getTableName() {
        return "category";
    }

    @Override
    protected Category mapResultSetToEntity(ResultSet rs) throws SQLException {
        Category category = new Category();
        category.setId(rs.getInt("id"));
        category.setName(rs.getString("name"));
        category.setParentId(rs.getInt("parent_id"));
        category.setDescription(rs.getString("description"));
        category.setCreatedAt(rs.getString("created_at"));
        return category;
    }

    @Override
    public List<Category> getAll() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_categories";

        List<Category> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            logger.debug("Categories retrieved from cache");
            return cached;
        }

        List<Category> categories = super.getAll();
        // 30 minute TTL for categories
        QueryResultCache.getInstance().put(cacheKey, categories, 1800);
        logger.info("Categories cached for 30 minutes | Count: {}", categories.size());

        return categories;
    }

    public void invalidateCategoryCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_categories");
        logger.info("Category cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Category category) {
        boolean success = super.save(category);
        if (success) {
            invalidateCategoryCache();
        }
        return success;
    }

    @Override
    protected int getId(Category category) {
        return category.getId();
    }

    @Override
    protected void setId(Category category, int id) {
        category.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO category (name, parent_id, description, tenant_id) VALUES (?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE category SET name = ?, parent_id = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Category category) throws SQLException {
        ps.setString(1, category.getName());
        if (category.getParentId() != null && category.getParentId() > 0) {
            ps.setInt(2, category.getParentId());
        } else {
            ps.setNull(2, java.sql.Types.INTEGER);
        }
        ps.setString(3, category.getDescription());
        ps.setInt(4, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Category category) throws SQLException {
        ps.setString(1, category.getName());
        if (category.getParentId() != null && category.getParentId() > 0) {
            ps.setInt(2, category.getParentId());
        } else {
            ps.setNull(2, java.sql.Types.INTEGER);
        }
        ps.setString(3, category.getDescription());
        ps.setInt(4, category.getId());
        ps.setInt(5, TenantContext.getCurrentTenantId());
    }

    public List<Category> getParentCategories() {
        List<Category> list = new ArrayList<>();
        String sql = "SELECT * FROM " + getTableName() + " WHERE parent_id IS NULL AND tenant_id = ? ORDER BY name";

        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(mapResultSetToEntity(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error in getParentCategories", e);
        }
        return list;
    }
}