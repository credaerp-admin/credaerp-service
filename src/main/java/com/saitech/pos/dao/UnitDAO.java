package com.saitech.pos.dao;

import com.saitech.pos.model.Unit;
import com.saitech.pos.util.JdbcTemplate;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.QueryResultCache;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;

/**
 * UnitDAO — optimized for Java 21+ Virtual Threads using JdbcTemplate.
 */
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
            createDefaultUnit("TAB", "TABLET", "TAB", "Tablet based sale unit", true, false, "OTH"),
            createDefaultUnit("SET", "SET", "SET", "Set based sale unit", true, false, "SET"),
            createDefaultUnit("MTR", "METERS", "MTR", "Meter based sale unit", true, false, "MTR"),
            createDefaultUnit("KGS", "KILOGRAMS", "KGS", "Kilogram based decimal weight unit", true, false, "KGS"),
            createDefaultUnit("NOS", "NOS", "NOS", "Numbers / piece count unit", true, false, "NOS"),
            createDefaultUnit("LTR", "LITRES", "LTR", "Litre based decimal volume unit", true, false, "LTR"),
            createDefaultUnit("DOZ", "DOZEN", "DOZ", "Dozen based sale unit", true, false, "DOZ"),
            createDefaultUnit("PAIR", "PAIR", "PAIR", "Pair based sale unit", true, false, "PRS"),
            createDefaultUnit("PKT", "PACKET", "PKT", "Packet based sale unit", true, false, "PAC")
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
            return cached;
        }

        String sql = "SELECT * FROM unit WHERE tenant_id = ? ORDER BY name";
        List<Unit> units = JdbcTemplate.query(sql, this::mapResultSetToEntity, tenantId);
        
        // 1 hour TTL for units (change very rarely)
        QueryResultCache.getInstance().put(cacheKey, units, 3600);
        logger.debug("Units cached for tenant {} | Count: {}", tenantId, units.size());

        return units;
    }

    public void invalidateUnitCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        QueryResultCache.getInstance().invalidate("tenant_" + tenantId + "_units");
        logger.info("Unit cache invalidated for tenant {}", tenantId);
    }

    @Override
    public boolean save(Unit unit) {
        boolean success;
        int tenantId = TenantContext.getCurrentTenantId();

        if (unit.getId() > 0) {
            String sql = "UPDATE unit SET unit_code = ?, name = ?, symbol = ?, description = ?, " +
                         "is_loose_unit = ?, is_packing_unit = ?, uqc_code = ? " +
                         "WHERE id = ? AND tenant_id = ?";
            success = JdbcTemplate.update(sql, 
                unit.getUnitCode(), 
                unit.getName(), 
                unit.getSymbol(), 
                unit.getDescription(), 
                unit.isLooseUnit(), 
                unit.isPackingUnit(), 
                unit.getUqcCode(),
                unit.getId(), 
                tenantId) > 0;
        } else {
            String sql = "INSERT INTO unit (unit_code, name, symbol, description, is_loose_unit, is_packing_unit, uqc_code, tenant_id) " +
                         "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";
            int id = JdbcTemplate.insertAndReturnKey(sql, 
                unit.getUnitCode(), 
                unit.getName(), 
                unit.getSymbol(), 
                unit.getDescription(), 
                unit.isLooseUnit(), 
                unit.isPackingUnit(), 
                unit.getUqcCode(),
                tenantId);
            if (id > 0) {
                unit.setId(id);
                success = true;
            } else {
                success = false;
            }
        }

        if (success) {
            invalidateUnitCache();
        }
        return success;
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

        return JdbcTemplate.queryForObject(sql, this::mapResultSetToEntity, 
            TenantContext.getCurrentTenantId(),
            blankToNull(unitCode), blankToNull(unitCode),
            blankToNull(symbol), blankToNull(symbol),
            blankToNull(name), blankToNull(name)
        );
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
        if (value == null) return null;
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    // Obsolete methods from BaseDAO
    @Override protected int getId(Unit u) { return u.getId(); }
    @Override protected void setId(Unit u, int id) { u.setId(id); }
    @Override protected String buildInsertQuery() { return ""; }
    @Override protected String buildUpdateQuery() { return ""; }
    @Override protected void setInsertParameters(java.sql.PreparedStatement ps, Unit u) {}
    @Override protected void setUpdateParameters(java.sql.PreparedStatement ps, Unit u) {}
}
