package com.saitech.pos.dao;

import com.saitech.pos.model.Brand;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.saitech.pos.util.QueryResultCache;

public class BrandDAO extends BaseDAO<Brand> {
    private static final Logger logger = LoggerFactory.getLogger(BrandDAO.class);

    @Override
    protected String getTableName() {
        return "brand";
    }

    @Override
    protected Brand mapResultSetToEntity(ResultSet rs) throws SQLException {
        Brand brand = new Brand();
        brand.setId(rs.getInt("id"));
        brand.setName(rs.getString("name"));
        brand.setDescription(rs.getString("description"));
        brand.setCreatedAt(rs.getString("created_at"));
        return brand;
    }

    @Override
    public List<Brand> getAll() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_brands";

        List<Brand> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            logger.debug("Brands retrieved from cache");
            return cached;
        }

        List<Brand> brands = super.getAll();
        // 30 minute TTL for brands
        QueryResultCache.getInstance().put(cacheKey, brands, 1800);
        logger.info("Brands cached for 30 minutes | Count: {}", brands.size());

        return brands;
    }

    public void invalidateBrandCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_brands");
        logger.info("Brand cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Brand brand) {
        boolean success = super.save(brand);
        if (success) {
            invalidateBrandCache();
        }
        return success;
    }

    @Override
    protected int getId(Brand brand) {
        return brand.getId();
    }

    @Override
    protected void setId(Brand brand, int id) {
        brand.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO brand (name, description, tenant_id) VALUES (?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE brand SET name = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Brand brand) throws SQLException {
        ps.setString(1, brand.getName());
        ps.setString(2, brand.getDescription());
        ps.setInt(3, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Brand brand) throws SQLException {
        ps.setString(1, brand.getName());
        ps.setString(2, brand.getDescription());
        ps.setInt(3, brand.getId());
        ps.setInt(4, TenantContext.getCurrentTenantId());
    }
}