package com.saitech.pos.dao;

import com.saitech.pos.model.GenericContent;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class GenericContentDAO extends BaseDAO<GenericContent> {

    @Override
    protected String getTableName() {
        return "generic_content";
    }

    @Override
    protected GenericContent mapResultSetToEntity(ResultSet rs) throws SQLException {
        GenericContent content = new GenericContent();
        content.setId(rs.getInt("id"));
        content.setName(rs.getString("name"));
        content.setDescription(rs.getString("description"));
        content.setCreatedAt(rs.getString("created_at"));
        return content;
    }

    @Override
    protected int getId(GenericContent content) {
        return content.getId();
    }

    @Override
    protected void setId(GenericContent content, int id) {
        content.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO generic_content (name, description, tenant_id) VALUES (?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE generic_content SET name = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, GenericContent content) throws SQLException {
        ps.setString(1, content.getName());
        ps.setString(2, content.getDescription());
        ps.setInt(3, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, GenericContent content) throws SQLException {
        ps.setString(1, content.getName());
        ps.setString(2, content.getDescription());
        ps.setInt(3, content.getId());
        ps.setInt(4, TenantContext.getCurrentTenantId());
    }
}
