package com.saitech.pos.dao;

import com.saitech.pos.model.Unit;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.saitech.pos.util.QueryResultCache;

public class UnitDAO extends BaseDAO<Unit> {
    private static final Logger logger = LoggerFactory.getLogger(UnitDAO.class);
    private static final List<Unit> DEFAULT_UNITS = List.of(
            createDefaultUnit("PCS", "PCS", "PCS", "Piece based sale unit", true, false, "PCS"),
            createDefaultUnit("ML", "ML", "ML", "Millilitre based sale unit", true, false, "MLT"),
            createDefaultUnit("GM", "GM", "GM", "Gram based sale unit", true, false, "GMS"),
            createDefaultUnit("BOX", "BOX", "BOX", "Box based packing unit", false, true, "BOX"),
            createDefaultUnit("STRIP", "STRIP", "STRIP", "Strip based packing unit", false, true, "OTH"),
            createDefaultUnit("BOTTLE", "BOTTLE", "BTL", "Bottle based packing unit", false, true, "BTL"),
            createDefaultUnit("VIAL", "VIAL", "VIAL", "Vial based packing unit", false, true, "OTH"),
            createDefaultUnit("CAP", "CAPSULE", "CAP", "Capsule based sale unit", true, false, "OTH"),
            createDefaultUnit("TAB", "TABLET", "TAB", "Tablet based sale unit", true, false, "OTH")
    );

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
        unit.setUqcCode(rs.getString("uqc_code"));
        unit.setCreatedAt(rs.getString("created_at"));
        return unit;
    }

    @Override
    public List<Unit> getAll() {
        int tenantId = TenantContext.getCurrentTenantId();
        String cacheKey = "tenant_" + tenantId + "_units";

        List<Unit> cached = QueryResultCache.getInstance().get(cacheKey);
        if (cached != null) {
            logger.debug("Units retrieved from cache");
            return cached;
        }

        List<Unit> units = super.getAll();
        // Longer TTL for units (1 hour = 3600 seconds) - change very rarely
        QueryResultCache.getInstance().put(cacheKey, units, 3600);
        logger.info("Units cached for 1 hour | Count: {}", units.size());

        return units;
    }

    public void invalidateUnitCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_units");
        logger.info("Unit cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Unit unit) {
        boolean success = super.save(unit);
        if (success) {
            invalidateUnitCache();
        }
        return success;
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
        return "INSERT INTO unit (unit_code, name, symbol, description, is_loose_unit, is_packing_unit, uqc_code, tenant_id) VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
    }

    @Override
    protected String buildUpdateQuery() {
        return "UPDATE unit SET unit_code = ?, name = ?, symbol = ?, description = ?, is_loose_unit = ?, is_packing_unit = ?, uqc_code = ? WHERE id = ? AND tenant_id = ?";
    }

    @Override
    protected void setInsertParameters(PreparedStatement ps, Unit unit) throws SQLException {
        ps.setString(1, unit.getUnitCode());
        ps.setString(2, unit.getName());
        ps.setString(3, unit.getSymbol());
        ps.setString(4, unit.getDescription());
        ps.setBoolean(5, unit.isLooseUnit());
        ps.setBoolean(6, unit.isPackingUnit());
        ps.setString(7, unit.getUqcCode());
        ps.setInt(8, TenantContext.getCurrentTenantId());
    }

    @Override
    protected void setUpdateParameters(PreparedStatement ps, Unit unit) throws SQLException {
        ps.setString(1, unit.getUnitCode());
        ps.setString(2, unit.getName());
        ps.setString(3, unit.getSymbol());
        ps.setString(4, unit.getDescription());
        ps.setBoolean(5, unit.isLooseUnit());
        ps.setBoolean(6, unit.isPackingUnit());
        ps.setString(7, unit.getUqcCode());
        ps.setInt(8, unit.getId());
        ps.setInt(9, TenantContext.getCurrentTenantId());
    }

    public void ensureDefaultUnits() {
        for (Unit defaultUnit : DEFAULT_UNITS) {
            ensureUnit(defaultUnit.getUnitCode(), defaultUnit.getName(), defaultUnit.getSymbol(),
                    defaultUnit.getDescription(), defaultUnit.isLooseUnit(), defaultUnit.isPackingUnit(), defaultUnit.getUqcCode());
        }
    }

    public Unit ensureUnit(String unitCode, String name, String symbol, String description,
                           boolean isLooseUnit, boolean isPackingUnit, String uqcCode) {
        Unit existing = findByCodeOrSymbolOrName(unitCode, symbol, name);
        if (existing != null) {
            // Update UQC if missing
            if (existing.getUqcCode() == null || existing.getUqcCode().isEmpty()) {
                existing.setUqcCode(uqcCode);
                save(existing);
            }
            return existing;
        }

        Unit unit = new Unit();
        unit.setUnitCode(unitCode);
        unit.setName(name);
        unit.setSymbol(symbol);
        unit.setDescription(description);
        unit.setLooseUnit(isLooseUnit);
        unit.setPackingUnit(isPackingUnit);
        unit.setUqcCode(uqcCode);
        return save(unit) ? unit : findByCodeOrSymbolOrName(unitCode, symbol, name);
    }

    public Unit findByCodeOrSymbolOrName(String unitCode, String symbol, String name) {
        String sql = "SELECT * FROM unit WHERE tenant_id = ? AND (" +
                "(? IS NOT NULL AND unit_code IS NOT NULL AND UPPER(unit_code) = UPPER(?)) OR " +
                "(? IS NOT NULL AND symbol IS NOT NULL AND UPPER(symbol) = UPPER(?)) OR " +
                "(? IS NOT NULL AND name IS NOT NULL AND UPPER(name) = UPPER(?))" +
                ") ORDER BY id LIMIT 1";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, blankToNull(unitCode));
            ps.setString(3, blankToNull(unitCode));
            ps.setString(4, blankToNull(symbol));
            ps.setString(5, blankToNull(symbol));
            ps.setString(6, blankToNull(name));
            ps.setString(7, blankToNull(name));
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToEntity(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error resolving unit by code/symbol/name", e);
        }
        return null;
    }

    private static Unit createDefaultUnit(String code, String name, String symbol,
                                          String description, boolean loose, boolean packing, String uqc) {
        Unit unit = new Unit();
        unit.setUnitCode(code);
        unit.setName(name);
        unit.setSymbol(symbol);
        unit.setDescription(description);
        unit.setLooseUnit(loose);
        unit.setPackingUnit(packing);
        unit.setUqcCode(uqc);
        return unit;
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
