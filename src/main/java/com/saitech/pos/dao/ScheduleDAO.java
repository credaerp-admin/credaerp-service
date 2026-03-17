package com.saitech.pos.dao;

import com.saitech.pos.model.Schedule;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

public class ScheduleDAO extends BaseDAO<Schedule> {

    @Override
    protected String getTableName() {
        return "drug_schedule";
    }

    @Override
    protected Schedule mapResultSetToEntity(ResultSet rs) throws SQLException {
        Schedule schedule = new Schedule();
        schedule.setId(rs.getInt("id"));
        schedule.setName(rs.getString("name"));
        schedule.setDescription(rs.getString("description"));
        schedule.setPrescriptionRequired(true); // all drug schedules require prescription
        return schedule;
    }

    @Override
    protected int getId(Schedule schedule) {
        return schedule.getId();
    }

    @Override
    protected void setId(Schedule schedule, int id) {
        schedule.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO drug_schedule (name, description, tenant_id) VALUES (?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE drug_schedule SET name = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Schedule schedule) throws SQLException {
        ps.setString(1, schedule.getName());
        ps.setString(2, schedule.getDescription());
        ps.setInt(3, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Schedule schedule) throws SQLException {
        ps.setString(1, schedule.getName());
        ps.setString(2, schedule.getDescription());
        ps.setInt(3, schedule.getId());
        ps.setInt(4, TenantContext.getCurrentTenantId());
    }
}