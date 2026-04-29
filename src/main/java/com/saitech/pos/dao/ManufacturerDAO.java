package com.saitech.pos.dao;

import com.saitech.pos.model.Manufacturer;
import com.saitech.pos.util.TenantContext;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.saitech.pos.util.QueryResultCache;

public class ManufacturerDAO extends BaseDAO<Manufacturer> {
    private static final Logger logger = LoggerFactory.getLogger(ManufacturerDAO.class);

    @Override
    protected String getTableName() {
        return "manufacturer";
    }

    @Override
    protected Manufacturer mapResultSetToEntity(ResultSet rs) throws SQLException {
        Manufacturer mfr = new Manufacturer();
        mfr.setId(rs.getInt("id"));
        mfr.setName(rs.getString("name"));
        mfr.setContactPerson(rs.getString("contact_person"));
        mfr.setPhone(rs.getString("phone"));
        mfr.setEmail(rs.getString("email"));
        mfr.setAddress(rs.getString("address"));
        mfr.setGstNo(rs.getString("gst_no"));
        mfr.setCreatedAt(rs.getString("created_at"));
        return mfr;
    }

    @Override
    public List<Manufacturer> getAll() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_manufacturers";

        List<Manufacturer> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            logger.debug("Manufacturers retrieved from cache");
            return cached;
        }

        List<Manufacturer> mfrs = super.getAll();
        // 1 hour TTL for manufacturers
        QueryResultCache.getInstance().put(cacheKey, mfrs, 3600);
        logger.info("Manufacturers cached for 1 hour | Count: {}", mfrs.size());

        return mfrs;
    }

    public void invalidateManufacturerCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_manufacturers");
        logger.info("Manufacturer cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Manufacturer mfr) {
        boolean success = super.save(mfr);
        if (success) {
            invalidateManufacturerCache();
        }
        return success;
    }

    @Override
    protected int getId(Manufacturer mfr) {
        return mfr.getId();
    }

    @Override
    protected void setId(Manufacturer mfr, int id) {
        mfr.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO manufacturer (name, contact_person, phone, email, address, gst_no, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE manufacturer SET name = ?, contact_person = ?, phone = ?, email = ?, address = ?, gst_no = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Manufacturer mfr) throws SQLException {
        ps.setString(1, mfr.getName());
        ps.setString(2, mfr.getContactPerson());
        ps.setString(3, mfr.getPhone());
        ps.setString(4, mfr.getEmail());
        ps.setString(5, mfr.getAddress());
        ps.setString(6, mfr.getGstNo());
        ps.setInt(7, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Manufacturer mfr) throws SQLException {
        ps.setString(1, mfr.getName());
        ps.setString(2, mfr.getContactPerson());
        ps.setString(3, mfr.getPhone());
        ps.setString(4, mfr.getEmail());
        ps.setString(5, mfr.getAddress());
        ps.setString(6, mfr.getGstNo());
        ps.setInt(7, mfr.getId());
        ps.setInt(8, TenantContext.getCurrentTenantId());
    }
}