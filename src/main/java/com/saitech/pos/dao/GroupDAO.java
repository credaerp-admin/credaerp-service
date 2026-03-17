package com.saitech.pos.dao;

import com.saitech.pos.model.ItemGroup;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class GroupDAO extends BaseDAO<ItemGroup> {

    @Override
    protected String getTableName() {
        return "item_group";
    }

    @Override
    protected ItemGroup mapResultSetToEntity(ResultSet rs) throws SQLException {
        ItemGroup group = new ItemGroup();
        group.setId(rs.getInt("id"));
        group.setName(rs.getString("name"));
        group.setDescription(rs.getString("description"));
        group.setCreatedAt(rs.getString("created_at"));
        return group;
    }

    @Override
    protected int getId(ItemGroup group) {
        return group.getId();
    }

    @Override
    protected void setId(ItemGroup group, int id) {
        group.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO item_group (name, description, tenant_id) VALUES (?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE item_group SET name = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, ItemGroup group) throws SQLException {
        ps.setString(1, group.getName());
        ps.setString(2, group.getDescription());
        ps.setInt(3, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, ItemGroup group) throws SQLException {
        ps.setString(1, group.getName());
        ps.setString(2, group.getDescription());
        ps.setInt(3, group.getId());
        ps.setInt(4, TenantContext.getCurrentTenantId());
    }
}