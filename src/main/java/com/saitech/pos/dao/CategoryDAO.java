package com.saitech.pos.dao;

import com.saitech.pos.model.Category;
import com.saitech.pos.util.JdbcTemplate;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.QueryResultCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * CategoryDAO — optimized for Java 21+ Virtual Threads using JdbcTemplate.
 */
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
        if (rs.wasNull()) category.setParentId(null);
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
            return cached;
        }

        String sql = "SELECT * FROM category WHERE tenant_id = ? ORDER BY name";
        List<Category> categories = JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
        
        // 30 minute TTL for categories
        QueryResultCache.getInstance().put(cacheKey, categories, 1800);
        logger.debug("Categories cached for tenant {} | Count: {}", tenantId, categories.size());

        return categories;
    }

    public void invalidateCategoryCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_categories");
        logger.info("Category cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Category category) {
        boolean success;
        int tenantId = TenantContext.getCurrentTenantId();

        if (category.getId() > 0) {
            String sql = "UPDATE category SET name = ?, parent_id = ?, description = ? WHERE id = ? AND tenant_id = ?";
            success = JdbcTemplate.update(sql, 
                category.getName(), 
                category.getParentId(), 
                category.getDescription(), 
                category.getId(), 
                tenantId) > 0;
        } else {
            String sql = "INSERT INTO category (name, parent_id, description, tenant_id) VALUES (?, ?, ?, ?)";
            int id = JdbcTemplate.insertAndReturnKey(sql, 
                category.getName(), 
                category.getParentId(), 
                category.getDescription(), 
                tenantId);
            if (id > 0) {
                category.setId(id);
                success = true;
            } else {
                success = false;
            }
        }

        if (success) {
            invalidateCategoryCache();
        }
        return success;
    }

    public List<Category> getParentCategories() {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM category WHERE parent_id IS NULL AND tenant_id = ? ORDER BY name";
        return JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
    }

    public List<Category> getSubCategories() {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM category WHERE parent_id IS NOT NULL AND tenant_id = ? ORDER BY name";
        return JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
    }

    public List<Category> getSubCategoriesByParent(int parentId) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM category WHERE parent_id = ? AND tenant_id = ? ORDER BY name";
        return JdbcTemplate.query(sql, this::mapResultSetToEntity, parentId, tenantId);
    }

    public List<Category> searchParentCategories(String query) {
        if (query == null || query.trim().isEmpty()) return getParentCategories();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM category WHERE parent_id IS NULL AND tenant_id = ? AND name ILIKE ? ORDER BY name";
        return JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId, "%" + query.trim() + "%");
    }

    public List<Category> searchSubCategories(String query) {
        if (query == null || query.trim().isEmpty()) return getSubCategories();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM category WHERE parent_id IS NOT NULL AND tenant_id = ? AND name ILIKE ? ORDER BY name";
        return JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId, "%" + query.trim() + "%");
    }

    // Obsolete methods from BaseDAO that we are overriding with JdbcTemplate
    @Override protected int getId(Category c) { return c.getId(); }
    @Override protected void setId(Category c, int id) { c.setId(id); }
    @Override protected String buildInsertQuery() { return ""; }
    @Override protected String buildUpdateQuery() { return ""; }
    @Override protected void setInsertParameters(java.sql.PreparedStatement ps, Category c) {}
    @Override protected void setUpdateParameters(java.sql.PreparedStatement ps, Category c) {}
}