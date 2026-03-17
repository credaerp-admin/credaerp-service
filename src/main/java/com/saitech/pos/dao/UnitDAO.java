package com.saitech.pos.dao;

import com.saitech.pos.model.Unit;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class UnitDAO extends BaseDAO<Unit> {

    @Override
    protected String getTableName() {
        return "unit";
    }

    @Override
    protected Unit mapResultSetToEntity(ResultSet rs) throws SQLException {
        Unit unit = new Unit();
        unit.setId(rs.getInt("id"));
        unit.setUnitCode(rs.getString("unit_code"));
        unit.setName(rs.getString("name"));
        unit.setSymbol(rs.getString("symbol"));
        unit.setDescription(rs.getString("description"));
        unit.setLooseUnit(rs.getBoolean("is_loose_unit"));
        unit.setPackingUnit(rs.getBoolean("is_packing_unit"));
        unit.setCreatedAt(rs.getString("created_at"));
        return unit;
    }

    @Override
    protected int getId(Unit unit) {
        return unit.getId();
    }

    @Override
    protected void setId(Unit unit, int id) {
        unit.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO unit (unit_code, name, symbol, description, is_loose_unit, is_packing_unit, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE unit SET unit_code = ?, name = ?, symbol = ?, description = ?, is_loose_unit = ?, is_packing_unit = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Unit unit) throws SQLException {
        ps.setString(1, unit.getUnitCode());
        ps.setString(2, unit.getName());
        ps.setString(3, unit.getSymbol());
        ps.setString(4, unit.getDescription());
        ps.setBoolean(5, unit.isLooseUnit());
        ps.setBoolean(6, unit.isPackingUnit());
        ps.setInt(7, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Unit unit) throws SQLException {
        ps.setString(1, unit.getUnitCode());
        ps.setString(2, unit.getName());
        ps.setString(3, unit.getSymbol());
        ps.setString(4, unit.getDescription());
        ps.setBoolean(5, unit.isLooseUnit());
        ps.setBoolean(6, unit.isPackingUnit());
        ps.setInt(7, unit.getId());
        ps.setInt(8, TenantContext.getCurrentTenantId());
    }
}