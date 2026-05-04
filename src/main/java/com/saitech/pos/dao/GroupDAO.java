package com.saitech.pos.dao;

import com.saitech.pos.model.ItemGroup;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.QueryResultCache;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

public class GroupDAO extends BaseDAO<ItemGroup> {

    private static final String CACHE_KEY = "ALL_GROUPS_";

    @Override
    protected String getTableName() {
        return "item_group";
    }

    @Override
    public List<ItemGroup> getAll() {
        String key = CACHE_KEY + TenantContext.getCurrentTenantId();
        List<ItemGroup> cached = QueryResultCache.getInstance().get(key);
        if (cached != null) return cached;

        List<ItemGroup> results = super.getAll();
        QueryResultCache.getInstance().put(key, results, 3600); // 1 hour TTL
        return results;
    }

    @Override
    public boolean save(ItemGroup entity) {
        boolean success = super.save(entity);
        if (success) {
            QueryResultCache.getInstance().invalidate(CACHE_KEY + TenantContext.getCurrentTenantId());
        }
        return success;
    }

    @Override
    public boolean update(ItemGroup entity) {
        boolean success = super.update(entity);
        if (success) {
            QueryResultCache.getInstance().invalidate(CACHE_KEY + TenantContext.getCurrentTenantId());
        }
        return success;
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