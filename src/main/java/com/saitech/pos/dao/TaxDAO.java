package com.saitech.pos.dao;

import com.saitech.pos.model.Tax;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import com.saitech.pos.util.QueryResultCache;

public class TaxDAO extends BaseDAO<Tax> {
    private static final Logger logger = LoggerFactory.getLogger(TaxDAO.class);

    @Override
    protected String getTableName() {
        return "tax";
    }

    @Override
    protected Tax mapResultSetToEntity(ResultSet rs) throws SQLException {
        Tax tax = new Tax();
        tax.setId(JdbcUtil.safeGetInt(rs, "id"));
        tax.setName(JdbcUtil.safeGetString(rs, "name"));
        tax.setPercentage(JdbcUtil.safeGetBigDecimal(rs, "percentage"));
        tax.setTaxType(GstComplianceUtil.resolveSupplyCategory(JdbcUtil.safeGetString(rs, "tax_type")));
        tax.setDefault(rs.getBoolean("is_default"));
        tax.setDescription(JdbcUtil.safeGetString(rs, "description"));
        tax.setCreatedAt(JdbcUtil.safeGetString(rs, "created_at"));
        return tax;
    }

    @Override
    public List<Tax> getAll() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_tax_rates";

        // Try cache first (5-minute TTL for tax rates - stable data)
        List<Tax> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            logger.debug("Tax rates retrieved from cache (hit!)");
            return cached;
        }

        // Fetch from database if not cached
        List<Tax> taxes = super.getAll();

        // Cache for 5 minutes (300 seconds)
        QueryResultCache.getInstance().put(cacheKey, taxes, 300);
        logger.info("Tax rates cached for 5 minutes | Count: {}", taxes.size());

        return taxes;
    }

    public void invalidateTaxCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_tax_rates";
        QueryResultCache.getInstance().invalidate(cacheKey);
        logger.info("Tax cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Tax tax) {
        boolean success = super.save(tax);
        if (success) {
            invalidateTaxCache(); // Clear cache when tax changes
        }
        return success;
    }

    @Override
    protected int getId(Tax tax) {
        return tax.getId();
    }

    @Override
    protected void setId(Tax tax, int id) {
        tax.setId(id);
    }

    @Override
    protected String buildInsertQuery() {
        return "INSERT INTO tax (name, percentage, tax_type, is_default, description, tenant_id) VALUES (?, ?, ?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE tax SET name = ?, percentage = ?, tax_type = ?, is_default = ?, description = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Tax tax) throws SQLException {
        ps.setString(1, tax.getName());
        ps.setBigDecimal(2, tax.getPercentage());
        ps.setString(3, GstComplianceUtil.resolveSupplyCategory(tax.getTaxType()));
        ps.setBoolean(4, tax.isDefault());
        ps.setString(5, tax.getDescription());
        ps.setInt(6, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Tax tax) throws SQLException {
        ps.setString(1, tax.getName());
        ps.setBigDecimal(2, tax.getPercentage());
        ps.setString(3, GstComplianceUtil.resolveSupplyCategory(tax.getTaxType()));
        ps.setBoolean(4, tax.isDefault());
        ps.setString(5, tax.getDescription());
        ps.setInt(6, tax.getId());
        ps.setInt(7, TenantContext.getCurrentTenantId());
    }

    public Tax getDefaultTax() {
        String sql = "SELECT * FROM " + getTableName() + " WHERE is_default = true AND tenant_id = ? LIMIT 1";

        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToEntity(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving default tax", e);
        }
        return null;
    }
}
