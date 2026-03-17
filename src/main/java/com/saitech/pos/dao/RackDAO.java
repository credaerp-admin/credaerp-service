package com.saitech.pos.dao;

import com.saitech.pos.model.Rack;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class RackDAO extends BaseDAO<Rack> {

    @Override
    protected String getTableName() {
        return "rack";
    }

    @Override
    protected Rack mapResultSetToEntity(ResultSet rs) throws SQLException {
        Rack rack = new Rack();
        rack.setId(rs.getInt("id"));
        rack.setName(rs.getString("name"));
        rack.setLocation(rs.getString("location"));
        rack.setDescription(rs.getString("description"));
        rack.setCreatedAt(rs.getString("created_at"));
        return rack;
    }

    @Override
    protected int getId(Rack rack) {
        return rack.getId();
    }

    @Override
    protected void setId(Rack rack, int id) {
        rack.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO rack (name, location, description, tenant_id) VALUES (?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE rack SET name = ?, location = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Rack rack) throws SQLException {
        ps.setString(1, rack.getName());
        ps.setString(2, rack.getLocation());
        ps.setString(3, rack.getDescription());
        ps.setInt(4, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Rack rack) throws SQLException {
        ps.setString(1, rack.getName());
        ps.setString(2, rack.getLocation());
        ps.setString(3, rack.getDescription());
        ps.setInt(4, rack.getId());
        ps.setInt(5, TenantContext.getCurrentTenantId());
    }
}