package com.saitech.pos.dao;

import com.saitech.pos.model.Doctor;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.QueryResultCache;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;

public class DoctorDAO extends BaseDAO<Doctor> {

    private static final String CACHE_KEY_ALL = "ALL_DOCTORS_";
    private static final String CACHE_KEY_BY_NAME = "DOCTOR_BY_NAME_";

    @Override
    protected String getTableName() {
        return "doctor";
    }

    @Override
    public List<Doctor> getAll() {
        String key = CACHE_KEY_ALL + TenantContext.getCurrentTenantId();
        List<Doctor> cached = QueryResultCache.getInstance().get(key);
        if (cached != null) return cached;

        List<Doctor> results = super.getAll();
        QueryResultCache.getInstance().put(key, results, 900); // 15 mins
        return results;
    }

    @Override
    public boolean save(Doctor entity) {
        boolean success = super.save(entity);
        if (success) {
            invalidateCache();
        }
        return success;
    }

    @Override
    protected boolean update(Doctor entity) {
        boolean success = super.update(entity);
        if (success) {
            invalidateCache();
        }
        return success;
    }

    private void invalidateCache() {
        QueryResultCache.getInstance().invalidate(CACHE_KEY_ALL + TenantContext.getCurrentTenantId());
    }

    public Doctor findByNameExact(String doctorName) {
        if (doctorName == null || doctorName.isBlank()) {
            return null;
        }
        
        String cleanName = doctorName.trim().toLowerCase(Locale.ROOT);
        String key = CACHE_KEY_BY_NAME + TenantContext.getCurrentTenantId() + "_" + cleanName;
        Doctor cached = QueryResultCache.getInstance().get(key);
        if (cached != null) return cached;

        String sql = "SELECT * FROM doctor WHERE tenant_id = ? AND LOWER(name) = ? " +
                "AND COALESCE(is_active, TRUE) = TRUE ORDER BY id LIMIT 1";
        try (var conn = DatabaseUtil.getConnection();
             var ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, cleanName);
            try (var rs = ps.executeQuery()) {
                if (rs.next()) {
                    Doctor doctor = mapResultSetToEntity(rs);
                    QueryResultCache.getInstance().put(key, doctor, 900); // 15 mins
                    return doctor;
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException("Failed to resolve doctor by name: " + doctorName, e);
        }
        return null;
    }

    @Override
    protected Doctor mapResultSetToEntity(ResultSet rs) throws SQLException {
        Doctor doctor = new Doctor();
        doctor.setId(rs.getInt("id"));
        doctor.setName(rs.getString("name"));
        doctor.setSpecialization(rs.getString("specialization"));
        doctor.setRegistrationNo(rs.getString("registration_no"));
        doctor.setPhone(rs.getString("phone"));
        doctor.setEmail(rs.getString("email"));
        doctor.setAddress(rs.getString("address"));
        doctor.setClinicName(rs.getString("clinic_name"));
        doctor.setCreatedAt(rs.getString("created_at"));
        return doctor;
    }

    @Override
    protected int getId(Doctor doctor) {
        return doctor.getId();
    }

    @Override
    protected void setId(Doctor doctor, int id) {
        doctor.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO doctor (name, specialization, registration_no, phone, email, address, clinic_name, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE doctor SET name = ?, specialization = ?, registration_no = ?, phone = ?, email = ?, address = ?, clinic_name = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Doctor doctor) throws SQLException {
        ps.setString(1, doctor.getName());
        ps.setString(2, doctor.getSpecialization());
        ps.setString(3, doctor.getRegistrationNo());
        ps.setString(4, doctor.getPhone());
        ps.setString(5, doctor.getEmail());
        ps.setString(6, doctor.getAddress());
        ps.setString(7, doctor.getClinicName());
        ps.setInt(8, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Doctor doctor) throws SQLException {
        ps.setString(1, doctor.getName());
        ps.setString(2, doctor.getSpecialization());
        ps.setString(3, doctor.getRegistrationNo());
        ps.setString(4, doctor.getPhone());
        ps.setString(5, doctor.getEmail());
        ps.setString(6, doctor.getAddress());
        ps.setString(7, doctor.getClinicName());
        ps.setInt(8, doctor.getId());
        ps.setInt(9, TenantContext.getCurrentTenantId());
    }
}
