package com.saitech.pos.dao;

import com.saitech.pos.model.Brand;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class BrandDAO extends BaseDAO<Brand> {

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