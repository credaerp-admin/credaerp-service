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

    private static final java.util.Set<String> PHARMACY_SYSTEM_CATEGORIES = java.util.Set.of(
            "ALLOPATHIC", "AYURVEDIC", "SURGICALS & DISPOSABLES", "VETERINARY", "PHARMACEUTICALS", "SCHEDULED DRUGS"
    );

    private static final java.util.Set<String> RETAIL_SYSTEM_CATEGORIES = java.util.Set.of(
            "MEN'S WEAR", "WOMEN'S WEAR", "KIDS' WEAR", "ACCESSORIES", "FOOTWEAR", "WINTER WEAR", "FABRICS & MATERIALS"
    );

    public void ensureDefaultRetailCategories() {
        if (com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            return;
        }
        int tenantId = TenantContext.getCurrentTenantId();
        String checkSql = "SELECT COUNT(*) FROM category WHERE parent_id IS NULL AND tenant_id = ? " +
                "AND UPPER(name) IN ('MEN''S WEAR', 'WOMEN''S WEAR', 'KIDS'' WEAR')";
        Integer count = JdbcTemplate.queryForObject(checkSql, rs -> rs.getInt(1), tenantId);
        if (count != null && count > 0) {
            return;
        }

        logger.info("Seeding default retail clothing categories for tenant {}", tenantId);
        seedRetailCategoryWithSubs("Men's Wear", List.of("Shirts", "T-Shirts", "Jeans & Trousers", "Kurtas & Ethnic", "Suits & Blazers", "Innerwear"), tenantId);
        seedRetailCategoryWithSubs("Women's Wear", List.of("Sarees", "Kurtis & Suits", "Tops & Tunics", "Jeans & Jeggings", "Dresses", "Ethnic Wear"), tenantId);
        seedRetailCategoryWithSubs("Kids' Wear", List.of("Boys Wear", "Girls Wear", "Infants & Toddlers"), tenantId);
        seedRetailCategoryWithSubs("Accessories", List.of("Belts & Wallets", "Caps & Hats", "Socks & Handkerchiefs", "Bags & Backpacks"), tenantId);
        seedRetailCategoryWithSubs("Footwear", List.of("Formal Shoes", "Casual Shoes", "Sandals & Slippers", "Sports Shoes"), tenantId);
        seedRetailCategoryWithSubs("Winter Wear", List.of("Jackets & Coats", "Sweaters & Cardigans", "Shawls & Stoles"), tenantId);
        seedRetailCategoryWithSubs("Fabrics & Materials", List.of("Suiting & Shirting", "Dress Materials", "Cotton Fabrics"), tenantId);
        invalidateCategoryCache();
    }

    private void seedRetailCategoryWithSubs(String parentName, List<String> subNames, int tenantId) {
        String insertParent = "INSERT INTO category (name, tenant_id) " +
                "SELECT ?, ? WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = ? AND parent_id IS NULL AND tenant_id = ?)";
        JdbcTemplate.update(insertParent, parentName, tenantId, parentName, tenantId);

        String getParentId = "SELECT id FROM category WHERE name = ? AND parent_id IS NULL AND tenant_id = ? LIMIT 1";
        Integer parentId = JdbcTemplate.queryForObject(getParentId, rs -> rs.getInt(1), parentName, tenantId);
        if (parentId != null && parentId > 0 && subNames != null) {
            String insertSub = "INSERT INTO category (name, parent_id, tenant_id) " +
                    "SELECT ?, ?, ? WHERE NOT EXISTS (SELECT 1 FROM category WHERE name = ? AND parent_id = ? AND tenant_id = ?)";
            for (String sub : subNames) {
                JdbcTemplate.update(insertSub, sub, parentId, tenantId, sub, parentId, tenantId);
            }
        }
    }

    @Override
    public List<Category> getAll() {
        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            ensureDefaultRetailCategories();
        }
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_categories_" + (com.saitech.pos.util.FeatureFlags.isPharmacy() ? "pharma" : "retail");

        List<Category> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            return cached;
        }

        String sql = "SELECT * FROM category WHERE tenant_id = ? ORDER BY name";
        List<Category> all = JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        List<Category> categories = (all == null ? List.<Category>of() : all).stream()
                .filter(c -> {
                    if (c.getName() == null) return false;
                    String upper = c.getName().trim().toUpperCase();
                    if (!isPharma) {
                        return !PHARMACY_SYSTEM_CATEGORIES.contains(upper);
                    } else {
                        return !RETAIL_SYSTEM_CATEGORIES.contains(upper);
                    }
                })
                .toList();

        // 30 minute TTL for categories
        QueryResultCache.getInstance().put(cacheKey, categories, 1800);
        logger.debug("Categories cached for tenant {} | Count: {}", tenantId, categories.size());

        return categories;
    }

    public void invalidateCategoryCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_categories_pharma");
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_categories_retail");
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
        if (!com.saitech.pos.util.FeatureFlags.isPharmacy()) {
            ensureDefaultRetailCategories();
        }
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM category WHERE parent_id IS NULL AND tenant_id = ? ORDER BY name";
        List<Category> allParents = JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
        if (allParents == null) return List.of();

        boolean isPharma = com.saitech.pos.util.FeatureFlags.isPharmacy();
        return allParents.stream()
                .filter(c -> {
                    if (c.getName() == null) return false;
                    String upper = c.getName().trim().toUpperCase();
                    if (!isPharma) {
                        return !PHARMACY_SYSTEM_CATEGORIES.contains(upper);
                    } else {
                        return !RETAIL_SYSTEM_CATEGORIES.contains(upper);
                    }
                })
                .toList();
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
        String lower = query.trim().toLowerCase();
        return getParentCategories().stream()
                .filter(c -> c.getName() != null && c.getName().toLowerCase().contains(lower))
                .toList();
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