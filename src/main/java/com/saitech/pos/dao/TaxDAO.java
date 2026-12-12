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
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import com.saitech.pos.util.JdbcTemplate;
import com.saitech.pos.util.QueryResultCache;

public class TaxDAO extends BaseDAO<Tax> {
    private static final Logger logger = LoggerFactory.getLogger(TaxDAO.class);
    private static final Map<Integer, List<Tax>> STATIC_CACHE = new ConcurrentHashMap<>();
    private static final java.util.Set<Integer> SEEDED_TENANTS = ConcurrentHashMap.newKeySet();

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
        
        // Try static local cache first
        List<Tax> cached = STATIC_CACHE.get(tenantId);
        if (cached != null) {
            return cached;
        }

        // Fetch from database using JdbcTemplate
        String sql = "SELECT * FROM tax WHERE tenant_id = ? ORDER BY percentage ASC, name ASC";
        List<Tax> taxes = JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);

        if (SEEDED_TENANTS.add(tenantId) && ensureDefaultGstSlabs(tenantId, taxes)) {
            taxes = JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
        }

        if (!taxes.isEmpty()) {
            STATIC_CACHE.put(tenantId, taxes);
            logger.info("Tax rates cached locally | Count: {}", taxes.size());
        }

        return taxes;
    }

    /**
     * Ensures standard Indian GST slabs (0%, 5%, 12%, 18%, 28%) exist for the tenant
     * without duplicating or overwriting any user-configured tax rates.
     */
    private boolean ensureDefaultGstSlabs(int tenantId, List<Tax> existing) {
        Object[][] defaults = {
                {"GST 0% (Exempt)", new java.math.BigDecimal("0.00"), GstComplianceUtil.SUPPLY_CATEGORY_EXEMPT, "Exempt / 0% GST"},
                {"GST 3%", new java.math.BigDecimal("3.00"), GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE, "Standard 3% GST slab (Jewellery / HSN 7117)"},
                {"GST 5%", new java.math.BigDecimal("5.00"), GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE, "Standard 5% GST slab"},
                {"GST 12%", new java.math.BigDecimal("12.00"), GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE, "Standard 12% GST slab"},
                {"GST 18%", new java.math.BigDecimal("18.00"), GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE, "Standard 18% GST slab"},
                {"GST 28%", new java.math.BigDecimal("28.00"), GstComplianceUtil.SUPPLY_CATEGORY_TAXABLE, "Standard 28% GST slab"}
        };
        boolean inserted = false;
        for (Object[] row : defaults) {
            java.math.BigDecimal pct = (java.math.BigDecimal) row[1];
            boolean exists = existing.stream().anyMatch(t ->
                    t.getPercentage() != null && t.getPercentage().compareTo(pct) == 0);
            if (!exists) {
                Tax tax = new Tax();
                tax.setName((String) row[0]);
                tax.setPercentage(pct);
                tax.setTaxType((String) row[2]);
                tax.setDefault(pct.compareTo(new java.math.BigDecimal("5.00")) == 0);
                tax.setDescription((String) row[3]);
                if (super.save(tax)) {
                    inserted = true;
                }
            }
        }
        return inserted;
    }

    public void invalidateTaxCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        STATIC_CACHE.remove(tenantId);
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_tax_rates");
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
        String sql = "SELECT * FROM tax WHERE is_default = true AND tenant_id = ? LIMIT 1";
        return JdbcTemplate.queryForObject(sql, this::mapResultSetToEntity, TenantContext.getCurrentTenantId());
    }
}
