package com.saitech.pos.dao;

import com.saitech.pos.model.Item;
import com.saitech.pos.model.ItemBatch;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.GstComplianceUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import com.saitech.pos.util.CacheManager;
import com.saitech.pos.util.EventBus;
import com.saitech.pos.event.ItemUpdatedEvent;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Date;
import java.sql.Timestamp;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ItemDAO {
    private static final Logger logger = LoggerFactory.getLogger(ItemDAO.class);
    private static final int SEARCH_RESULT_LIMIT = 20;
    private static final String ITEM_SELECT_FIELDS = "SELECT i.*, b.name as brand_name, c.name as category_name, " +
            "m.name as manufacturer_name, t.name as tax_name, t.percentage as tax_percentage, t.tax_type as tax_type, " +
            "ds.name as drug_schedule_name, r.name as rack_name, u.unit_code as unit_code ";
    private static final String ITEM_DETAIL_JOINS =
            "LEFT JOIN brand b ON i.brand_id = b.id AND b.tenant_id = i.tenant_id " +
            "LEFT JOIN category c ON i.category_id = c.id AND c.tenant_id = i.tenant_id " +
            "LEFT JOIN manufacturer m ON i.manufacturer_id = m.id AND m.tenant_id = i.tenant_id " +
            "LEFT JOIN tax t ON i.tax_id = t.id AND t.tenant_id = i.tenant_id " +
            "LEFT JOIN drug_schedule ds ON i.drug_schedule_id = ds.id AND ds.tenant_id = i.tenant_id " +
            "LEFT JOIN rack r ON i.rack_id = r.id AND r.tenant_id = i.tenant_id " +
            "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id ";

    private static final String ITEM_MASTER_JOINS = "FROM item i " + ITEM_DETAIL_JOINS;
    private AuditDAO auditDAO = new AuditDAO();

    public record InventoryPage(List<Item> items, int totalCount) {}

    public List<Item> searchItems(String query) {
        String trimmedQuery = query == null ? "" : query.trim();
        if (trimmedQuery.isEmpty()) {
            return Collections.emptyList();
        }
        
        String cacheKey = "item_search_" + TenantContext.getCurrentTenantId() + "_" + trimmedQuery.toLowerCase();
        List<Item> cached = CacheManager.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        List<Item> results = getInventorySearchItems(trimmedQuery, null, null, 0, SEARCH_RESULT_LIMIT);
        CacheManager.put(cacheKey, results, 60000); // cache for 1 minute
        return results;
    }

    public Item findByBarcode(String barcode) {
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE lower(btrim(i.barcode)) = lower(btrim(?)) AND i.is_active = true AND i.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, barcode);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToItem(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding item by barcode: {}", barcode, e);
        }
        return null;
    }

    public com.saitech.pos.model.VariantResolution findVariantByBarcode(String barcode) {
        String sql = ITEM_SELECT_FIELDS + ", iv.id as variant_id, iv.variant_name, iv.sku as variant_sku, " +
                "iv.barcode as variant_barcode, iv.selling_rate as variant_price, iv.current_stock as variant_stock, " +
                "iv.color as variant_color, iv.size as variant_size, iv.mrp as variant_mrp, " +
                "iv.purchase_rate as variant_purchase_rate, iv.wholesale_rate as variant_wholesale_rate " +
                "FROM item_variant iv " +
                "JOIN item i ON iv.item_id = i.id " +
                ITEM_DETAIL_JOINS +
                "WHERE (lower(btrim(iv.barcode)) = lower(btrim(?)) OR lower(btrim(iv.sku)) = lower(btrim(?))) "
                + "AND i.is_active = true AND iv.is_active = true AND iv.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setString(1, barcode);
            ps.setString(2, barcode);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    Item item = mapResultSetToItem(rs);
                    com.saitech.pos.model.ItemVariant variant = new com.saitech.pos.model.ItemVariant();
                    variant.setId(rs.getInt("variant_id"));
                    variant.setItemId(item.getId());
                    variant.setVariantName(rs.getString("variant_name"));
                    variant.setSku(rs.getString("variant_sku"));
                    variant.setBarcode(rs.getString("variant_barcode"));
                    variant.setColor(rs.getString("variant_color"));
                    variant.setSize(rs.getString("variant_size"));
                    variant.setSellingRate(rs.getBigDecimal("variant_price"));
                    variant.setSellingPrice(rs.getBigDecimal("variant_price"));
                    variant.setMrp(rs.getBigDecimal("variant_mrp") != null ? rs.getBigDecimal("variant_mrp") : item.getMrp());
                    variant.setPurchaseRate(rs.getBigDecimal("variant_purchase_rate") != null ? rs.getBigDecimal("variant_purchase_rate") : item.getPurchaseRate());
                    variant.setWholesaleRate(rs.getBigDecimal("variant_wholesale_rate"));
                    variant.setCurrentStock(rs.getInt("variant_stock"));
                    variant.setTenantId(tenantId);
                    variant.setActive(true);
                    if (rs.next()) {
                        logger.error("Ambiguous active variant barcode/SKU '{}' for tenant {}; refusing first-row resolution",
                                barcode, tenantId);
                        return null;
                    }
                    
                    return new com.saitech.pos.model.VariantResolution(item, variant);
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding variant by barcode: {}", barcode, e);
        }
        return null;
    }

    public Item findBestTemplateForMedicine(String tradeName, String genericName, String manufacturerName) {
        Item exactTradeAndManufacturer = findSingleTemplate(
                "WHERE i.is_active = true AND i.tenant_id = ? " +
                        "AND (UPPER(i.name) = UPPER(?) OR UPPER(COALESCE(b.name, '')) = UPPER(?)) " +
                        "AND UPPER(COALESCE(m.name, '')) = UPPER(?) " +
                        "ORDER BY i.id DESC LIMIT 1",
                tradeName, tradeName, manufacturerName);
        if (exactTradeAndManufacturer != null) {
            return exactTradeAndManufacturer;
        }

        if (genericName != null && !genericName.trim().isEmpty() && manufacturerName != null && !manufacturerName.trim().isEmpty()) {
            Item exactGenericAndManufacturer = findSingleTemplate(
                    "WHERE i.is_active = true AND i.tenant_id = ? " +
                            "AND UPPER(COALESCE(i.generic_name, '')) = UPPER(?) " +
                            "AND UPPER(COALESCE(m.name, '')) = UPPER(?) " +
                            "ORDER BY i.id DESC LIMIT 1",
                    genericName, manufacturerName);
            if (exactGenericAndManufacturer != null) {
                return exactGenericAndManufacturer;
            }
        }

        Item exactTrade = findSingleTemplate(
                "WHERE i.is_active = true AND i.tenant_id = ? " +
                        "AND (UPPER(i.name) = UPPER(?) OR UPPER(COALESCE(b.name, '')) = UPPER(?)) " +
                        "ORDER BY i.id DESC LIMIT 1",
                tradeName, tradeName);
        if (exactTrade != null) {
            return exactTrade;
        }

        if (genericName != null && !genericName.trim().isEmpty()) {
            return findSingleTemplate(
                    "WHERE i.is_active = true AND i.tenant_id = ? " +
                            "AND UPPER(COALESCE(i.generic_name, '')) = UPPER(?) " +
                            "ORDER BY i.id DESC LIMIT 1",
                    genericName);
        }
        return null;
    }

    public List<Item> getAllItems() {
        String cacheKey = "item_all_" + TenantContext.getCurrentTenantId();
        List<Item> cached = CacheManager.get(cacheKey);
        if (cached != null) {
            return cached;
        }

        List<Item> items = new ArrayList<>();
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.is_active = true AND i.tenant_id = ? " +
                "ORDER BY i.name";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving all items", e);
        }
        
        CacheManager.put(cacheKey, items, 300000); // 5 minutes cache
        return items;
    }

    /**
     * Loads the active catalog without the general-purpose item cache. Stock
     * changes must be visible immediately to connected mobile catalog clients.
     */
    public List<Item> getAllItemsFresh() {
        List<Item> items = new ArrayList<>();
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.is_active = true AND i.tenant_id = ? " +
                "ORDER BY i.name";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving fresh catalog items", e);
        }
        return items;
    }

    /**
     * Loads stocked items (current_stock > 0) for mobile sync to prevent
     * pushing all 600,000+ items over WebSocket to mobile devices.
     */
    public List<Item> getStockedItemsFresh() {
        List<Item> items = new ArrayList<>();
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.is_active = true AND i.current_stock > 0 AND i.tenant_id = ? " +
                "ORDER BY i.name";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving stocked catalog items for mobile", e);
        }
        return items;
    }

    private Item findSingleTemplate(String whereClause, Object... params) {
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS + whereClause;

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int parameterIndex = 1;
            ps.setInt(parameterIndex++, TenantContext.getCurrentTenantId());
            for (Object param : params) {
                ps.setObject(parameterIndex++, param);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToItem(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding historical template item", e);
    }
    return null;
}

public Item findExactByName(String name) {
    if (name == null || name.trim().isEmpty()) {
        return null;
    }
    return findSingleTemplate(
            "WHERE i.is_active = true AND i.tenant_id = ? AND LOWER(i.name) = LOWER(?) ORDER BY i.id ASC LIMIT 1",
            name.trim());
}

public List<Item> findResolutionCandidates(String searchText, int limit) {
    if (searchText == null || searchText.trim().isEmpty()) {
        return Collections.emptyList();
    }
    String trimmed = searchText.trim();
    List<Item> items = new ArrayList<>();
    String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
            "WHERE i.is_active = true AND i.tenant_id = ? " +
            "  AND (i.name % ? OR i.name ILIKE ?) " +
            "ORDER BY similarity(i.name, ?) DESC " +
            "LIMIT ?";

    try (Connection conn = DatabaseUtil.getConnection();
         PreparedStatement ps = conn.prepareStatement(sql)) {
        int tenantId = TenantContext.getCurrentTenantId();
        ps.setInt(1, tenantId);
        ps.setString(2, trimmed);
        ps.setString(3, trimmed + "%");
        ps.setString(4, trimmed);
        ps.setInt(5, Math.max(1, limit));
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                items.add(mapResultSetToItem(rs));
            }
        }
    } catch (SQLException e) {
        logger.error("Error finding resolution candidates for: {}", trimmed, e);
    }
    return items;
}

    public List<Item> getItemsPaginated(int offset, int limit) {
        List<Item> items = new ArrayList<>();
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.is_active = true AND i.tenant_id = ? " +
                "ORDER BY i.name LIMIT ? OFFSET ?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setInt(2, limit);
            ps.setInt(3, offset);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving paginated items", e);
        }
        return items;
    }

    public int getTotalItemCount() {
        String sql = "SELECT COUNT(*) FROM item WHERE is_active = true AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting items", e);
        }
        return 0;
    }

    public Item getItemById(int id) {
        String sql = ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.id = ? AND i.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToItem(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving item by ID: {}", id, e);
        }
        return null;
    }

    public InventoryPage getInventoryPage(String searchText, String categoryName, String stockStatus, int offset, int limit) {
        List<Item> items = getInventoryItemsPage(searchText, categoryName, stockStatus, offset, limit);
        int totalCount = getInventoryItemCountForFilters(searchText, categoryName, stockStatus);
        return new InventoryPage(items, totalCount);
    }

    public List<Item> getInventoryItemsPage(String searchText, String categoryName, String stockStatus, int offset, int limit) {
        return getInventoryItemsByCriteria(searchText, categoryName, stockStatus, offset, limit);
    }

    public int getInventoryItemCountForFilters(String searchText, String categoryName, String stockStatus) {
        return getInventoryItemCount(searchText, categoryName, stockStatus);
    }

    public List<Item> getInventoryItemsByCriteria(String searchText, String categoryName, String stockStatus) {
        return getInventoryItemsByCriteria(searchText, categoryName, stockStatus, 0, Integer.MAX_VALUE);
    }

    /**
     * Finds or creates a manufacturer by name (case-insensitive). Used during migration CSV import.
     * Returns the manufacturer id, or 0 on failure.
     */
    public int findOrCreateManufacturer(Connection conn, String name) {
        if (name == null || name.trim().isEmpty()) return 0;
        name = name.trim();
        int tenantId = TenantContext.getCurrentTenantId();
        try {
            // Try find first
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "SELECT id FROM manufacturer WHERE LOWER(name) = LOWER(?) AND tenant_id = ? LIMIT 1")) {
                ps.setString(1, name);
                ps.setInt(2, tenantId);
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt(1);
                }
            }
            // Not found — create it
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO manufacturer (name, tenant_id) VALUES (?, ?) RETURNING id")) {
                ps.setString(1, name);
                ps.setInt(2, tenantId);
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt(1);
                }
            }
        } catch (java.sql.SQLException e) {
            logger.warn("findOrCreateManufacturer failed for '{}': {}", name, e.getMessage());
        }
        return 0;
    }

    /**
     * Finds or creates a category by name (case-insensitive). Used during migration CSV import.
     * Returns the category id, or 0 on failure.
     */
    public int findOrCreateCategory(Connection conn, String name) {
        if (name == null || name.trim().isEmpty()) return 0;
        name = name.trim();
        int tenantId = TenantContext.getCurrentTenantId();
        try {
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "SELECT id FROM category WHERE LOWER(name) = LOWER(?) AND tenant_id = ? LIMIT 1")) {
                ps.setString(1, name);
                ps.setInt(2, tenantId);
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt(1);
                }
            }
            try (java.sql.PreparedStatement ps = conn.prepareStatement(
                    "INSERT INTO category (name, tenant_id) VALUES (?, ?) RETURNING id")) {
                ps.setString(1, name);
                ps.setInt(2, tenantId);
                try (java.sql.ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) return rs.getInt(1);
                }
            }
        } catch (java.sql.SQLException e) {
            logger.warn("findOrCreateCategory failed for '{}': {}", name, e.getMessage());
        }
        return 0;
    }

    /**
     * Finds a drug schedule id by schedule name (H, H1, X, G, etc.). Used during migration CSV import.
     * Returns the schedule id, or 0 if not found.
     */
    public int findDrugScheduleId(Connection conn, String scheduleName) {
        if (scheduleName == null || scheduleName.trim().isEmpty()) return 0;
        scheduleName = scheduleName.trim();
        int tenantId = TenantContext.getCurrentTenantId();
        try (java.sql.PreparedStatement ps = conn.prepareStatement(
                "SELECT id FROM drug_schedule WHERE LOWER(name) = LOWER(?) AND (tenant_id = ? OR tenant_id IS NULL) LIMIT 1")) {
            ps.setString(1, scheduleName);
            ps.setInt(2, tenantId);
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (java.sql.SQLException e) {
            logger.warn("findDrugScheduleId failed for '{}': {}", scheduleName, e.getMessage());
        }
        return 0;
    }


    /**
     * Looks up a tax record by its GST percentage (e.g. 5, 12, 18, 28).
     * Used during CSV migration auto-create to resolve tax_id from the CSV column.
     * Returns 0 if no matching tax rate is found.
     */
    public int findTaxIdByPercent(java.math.BigDecimal percent) {
        if (percent == null) return 0;
        String sql = "SELECT id FROM tax WHERE percentage = ? AND is_active = true AND tenant_id = ? ORDER BY id LIMIT 1";
        try (Connection conn = DatabaseUtil.getConnection();
             java.sql.PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBigDecimal(1, percent);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (java.sql.ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (java.sql.SQLException e) {
            logger.warn("Could not resolve tax_id for {}%: {}", percent, e.getMessage());
        }
        return 0;
    }

    public boolean saveItem(Item item) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return saveItem(conn, item);
        } catch (SQLException e) {
            logger.error("Error connecting for saveItem", e);
            return false;
        }
    }

    public boolean saveItem(Connection conn, Item item) {
        boolean success;
        if (item.getId() == 0) {
            success = insertItem(conn, item);
        } else {
            success = updateItem(conn, item);
        }

        if (success) {
            invalidateItemCaches();
            EventBus.publish(new ItemUpdatedEvent(item));
        }
        return success;
    }

    public static void invalidateItemCaches() {
        int tenantId = TenantContext.getCurrentTenantId();
        CacheManager.removeByPrefix("item_search_" + tenantId + "_");
        CacheManager.remove("item_all_" + tenantId);
    }

    /**
     * Returns true if an active item with the same name (case-insensitive) already
     * exists under the same manufacturer and tenant, excluding {@code excludeId}
     * (pass 0 when creating a new item).
     *
     * <p>For legacy/non-pharmacy callers this preserves the original
     * name/manufacturer/tenant rule. Pharmacy callers should use the overload
     * that also supplies pack size and net content.
     */
    public boolean existsByNameAndManufacturer(String name, int manufacturerId, int excludeId) {
        return existsByNameAndManufacturer(name, manufacturerId, null, null, excludeId);
    }

    /**
     * Checks the medicine identity including pack/net-content size. The same
     * medicine from the same manufacturer may legitimately exist as 100 ml
     * and 250 ml, but the same name/manufacturer/pack must remain unique.
     */
    public boolean existsByNameAndManufacturer(String name, int manufacturerId,
                                               BigDecimal packSize, String netContent, int excludeId) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        StringBuilder sql = new StringBuilder(
                "SELECT 1 FROM item WHERE is_active = true AND tenant_id = ? " +
                "AND UPPER(name) = UPPER(?) ");
        if (manufacturerId > 0) {
            sql.append("AND manufacturer_id = ? ");
        } else {
            // No manufacturer provided — match items that also have no manufacturer
            sql.append("AND manufacturer_id IS NULL ");
        }
        if (packSize != null || netContent != null) {
            sql.append("AND COALESCE(NULLIF(pack_size, 0), NULLIF(ratio, 0), 1) = COALESCE(?, 1) ");
            sql.append("AND UPPER(BTRIM(COALESCE(net_content, ''))) = UPPER(BTRIM(COALESCE(?, ''))) ");
        }
        if (excludeId > 0) {
            sql.append("AND id <> ? ");
        }
        sql.append("LIMIT 1");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int idx = 1;
            ps.setInt(idx++, TenantContext.getCurrentTenantId());
            ps.setString(idx++, name.trim());
            if (manufacturerId > 0) {
                ps.setInt(idx++, manufacturerId);
            }
            if (packSize != null || netContent != null) {
                ps.setBigDecimal(idx++, packSize != null && packSize.compareTo(BigDecimal.ZERO) > 0
                        ? packSize : BigDecimal.ONE);
                ps.setString(idx++, netContent != null ? netContent.trim() : "");
            }
            if (excludeId > 0) {
                ps.setInt(idx, excludeId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        } catch (SQLException e) {
            logger.error("Error checking item duplicate for name='{}' manufacturerId={}", name, manufacturerId, e);
            return false;
        }
    }

    private boolean insertItem(Connection conn, Item item) {
        if (item == null || item.getName() == null || item.getName().trim().isEmpty() || item.getMrp() == null) {
            logger.warn("Validation failed: Item name and MRP cannot be null or empty.");
            return false;
        }
        normalizeRatioForPersistence(item);
        normalizeHsnForPersistence(item);

        String sql = "INSERT INTO item (name, barcode, generic_name, hsn_code, brand_id, category_id, " +
                "manufacturer_id, unit_id, tax_id, reorder_level, current_stock, mrp, purchase_rate, selling_rate, " +
                "is_prescription_required, drug_schedule_id, ratio, is_loose_sale, net_content, markup_percentage, note, rack_id, style_code, material, gender, cess_percent, tenant_id, pack_size, wholesale_rate, season, gsm, composition, image_path) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";


        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, item.getName());
            ps.setString(2, item.getBarcode());
            ps.setString(3, item.getGenericName());
            ps.setString(4, item.getHsnCode());
            ps.setObject(5, item.getBrandId() > 0 ? item.getBrandId() : null);
            ps.setObject(6, item.getCategoryId() > 0 ? item.getCategoryId() : null);
            ps.setObject(7, item.getManufacturerId() > 0 ? item.getManufacturerId() : null);
            ps.setObject(8, item.getUnitId() > 0 ? item.getUnitId() : null);
            ps.setObject(9, item.getTaxId() > 0 ? item.getTaxId() : null);
            ps.setInt(10, item.getReorderLevel());
            ps.setInt(11, item.getCurrentStock());
            ps.setBigDecimal(12, item.getMrp());
            ps.setBigDecimal(13, item.getPurchaseRate());
            ps.setBigDecimal(14, item.getSellingRate());
            ps.setBoolean(15, item.isPrescriptionRequired());
            ps.setObject(16, item.getDrugScheduleId() > 0 ? item.getDrugScheduleId() : null);
            ps.setBigDecimal(17, item.getRatio());
            ps.setBoolean(18, item.isLooseSale());
            ps.setString(19, item.getNetContent());
            ps.setBigDecimal(20, item.getMarkupPercentage());
            ps.setString(21, item.getNote());
            ps.setObject(22, item.getRackId() != null && item.getRackId() > 0 ? item.getRackId() : null);
            ps.setString(23, item.getStyleCode());
            ps.setString(24, item.getMaterial());
            ps.setString(25, item.getGender());
            ps.setBigDecimal(26, item.getCessPercent() != null ? item.getCessPercent() : java.math.BigDecimal.ZERO);
            ps.setInt(27, TenantContext.getCurrentTenantId());
            ps.setBigDecimal(28, item.getEffectivePackSize());
            ps.setBigDecimal(29, item.getWholesaleRate());
            ps.setString(30, item.getSeason());
            ps.setString(31, item.getGsm());
            ps.setString(32, item.getComposition());
            ps.setString(33, item.getImagePath());


            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next())
                        item.setId(keys.getInt(1));
                }
                auditDAO.log(conn, "item", item.getId(), "INSERT", "Created item: " + item.getName());
                return true;
            }
        } catch (SQLException e) {
            logger.error("Error inserting item: {}", item.getName(), e);
        }
        return false;
    }

    private boolean updateItem(Connection conn, Item item) {
        if (item == null || item.getId() <= 0 || item.getName() == null || item.getName().trim().isEmpty() || item.getMrp() == null) {
            logger.warn("Validation failed for update: Item ID must be > 0 and Name/MRP cannot be null or empty.");
            return false;
        }
        normalizeRatioForPersistence(item);
        normalizeHsnForPersistence(item);

        String sql = "UPDATE item SET name=?, barcode=?, generic_name=?, hsn_code=?, brand_id=?, category_id=?, " +
                "manufacturer_id=?, unit_id=?, tax_id=?, reorder_level=?, current_stock=?, mrp=?, " +
                "purchase_rate=?, selling_rate=?, is_prescription_required=?, drug_schedule_id=?, " +
                "ratio=?, is_loose_sale=?, net_content=?, markup_percentage=?, note=?, rack_id=?, style_code=?, material=?, gender=?, cess_percent=?, pack_size=?, wholesale_rate=?, season=?, gsm=?, composition=?, image_path=? " +
                "WHERE id=? AND tenant_id=?";


        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, item.getName());
            ps.setString(2, item.getBarcode());
            ps.setString(3, item.getGenericName());
            ps.setString(4, item.getHsnCode());
            ps.setObject(5, item.getBrandId() > 0 ? item.getBrandId() : null);
            ps.setObject(6, item.getCategoryId() > 0 ? item.getCategoryId() : null);
            ps.setObject(7, item.getManufacturerId() > 0 ? item.getManufacturerId() : null);
            ps.setObject(8, item.getUnitId() > 0 ? item.getUnitId() : null);
            ps.setObject(9, item.getTaxId() > 0 ? item.getTaxId() : null);
            ps.setInt(10, item.getReorderLevel());
            ps.setInt(11, item.getCurrentStock());
            ps.setBigDecimal(12, item.getMrp());
            ps.setBigDecimal(13, item.getPurchaseRate());
            ps.setBigDecimal(14, item.getSellingRate());
            ps.setBoolean(15, item.isPrescriptionRequired());
            ps.setObject(16, item.getDrugScheduleId() > 0 ? item.getDrugScheduleId() : null);
            ps.setBigDecimal(17, item.getRatio());
            ps.setBoolean(18, item.isLooseSale());
            ps.setString(19, item.getNetContent());
            ps.setBigDecimal(20, item.getMarkupPercentage());
            ps.setString(21, item.getNote());
            ps.setObject(22, item.getRackId() != null && item.getRackId() > 0 ? item.getRackId() : null);
            ps.setString(23, item.getStyleCode());
            ps.setString(24, item.getMaterial());
            ps.setString(25, item.getGender());
            ps.setBigDecimal(26, item.getCessPercent() != null ? item.getCessPercent() : java.math.BigDecimal.ZERO);
            ps.setBigDecimal(27, item.getEffectivePackSize());
            ps.setBigDecimal(28, item.getWholesaleRate());
            ps.setString(29, item.getSeason());
            ps.setString(30, item.getGsm());
            ps.setString(31, item.getComposition());
            ps.setString(32, item.getImagePath());
            ps.setInt(33, item.getId());
            ps.setInt(34, TenantContext.getCurrentTenantId());

            // Audit for price changes before update
            BigDecimal oldMrp = null;
            BigDecimal oldSellingPrice = null;
            String sqlCheck = "SELECT mrp, selling_rate FROM item WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement psCheck = conn.prepareStatement(sqlCheck)) {
                psCheck.setInt(1, item.getId());
                psCheck.setInt(2, TenantContext.getCurrentTenantId());
                try (ResultSet rs = psCheck.executeQuery()) {
                    if (rs.next()) {
                        oldMrp = rs.getBigDecimal("mrp");
                        oldSellingPrice = rs.getBigDecimal("selling_rate");
                    }
                }
            }

            boolean success = ps.executeUpdate() > 0;
            if (success) {
                StringBuilder auditDesc = new StringBuilder("Updated item: " + item.getName());
                if (oldMrp != null && item.getMrp() != null && oldMrp.compareTo(item.getMrp()) != 0) {
                    auditDesc.append(String.format(" | MRP changed from %.2f to %.2f", oldMrp, item.getMrp()));
                }
                if (oldSellingPrice != null && item.getSellingRate() != null && oldSellingPrice.compareTo(item.getSellingRate()) != 0) {
                    auditDesc.append(String.format(" | Selling Price changed from %.2f to %.2f", oldSellingPrice, item.getSellingRate()));
                }
                auditDAO.log(conn, "item", item.getId(), "UPDATE", auditDesc.toString());
            }
            return success;
        } catch (SQLException e) {
            logger.error("Error updating item: {}", item.getId(), e);
        }
        return false;
    }

    private void normalizeRatioForPersistence(Item item) {
        BigDecimal ratio = item.getRatio();
        if (ratio == null || ratio.compareTo(BigDecimal.ZERO) <= 0) {
            logger.warn("Item {} (ID: {}) had invalid or missing ratio {}. Persisting safe default 1.",
                    item.getName(), item.getId(), ratio);
            item.setRatio(BigDecimal.ONE);
        }
    }

    private void normalizeHsnForPersistence(Item item) {
        String normalized = HsnMasterDAO.normalizeHsnCode(item.getHsnCode());
        item.setHsnCode(normalized.isEmpty() ? null : normalized);
    }

    public boolean deleteItem(int id) {
        com.saitech.pos.model.User user = com.saitech.pos.util.SessionManager.getCurrentUser();
        int userId = user != null ? user.getId() : 0;
        return archiveItem(id, userId, "Item soft-deleted from inventory master");
    }

    public boolean archiveItem(int id, int userId, String reason) {
        int tenantId = TenantContext.getCurrentTenantId();
        try (Connection conn = DatabaseUtil.getConnection()) {
            validateItemCanBeArchived(conn, id, tenantId);

            String sql = "UPDATE item SET is_active = false, archived_at = CURRENT_TIMESTAMP, archived_by = ?, archive_reason = ? WHERE id = ? AND tenant_id = ?";
            try (PreparedStatement ps = conn.prepareStatement(sql)) {
                if (userId > 0) {
                    ps.setInt(1, userId);
                } else {
                    ps.setNull(1, java.sql.Types.INTEGER);
                }
                ps.setString(2, reason != null ? reason : "Archived");
                ps.setInt(3, id);
                ps.setInt(4, tenantId);
                boolean success = ps.executeUpdate() > 0;
                if (success) {
                    auditDAO.log("item", id, "DELETE", "Archived item ID: " + id + " Reason: " + reason);
                    CacheManager.removeByPrefix("item_search_" + tenantId + "_");
                    CacheManager.remove("item_all_" + tenantId);

                    Item deletedItem = new Item();
                    deletedItem.setId(id);
                    deletedItem.setActive(false);
                    EventBus.publish(new ItemUpdatedEvent(deletedItem));
                }
                return success;
            }
        } catch (SQLException e) {
            logger.error("Error archiving item: {}", id, e);
        } catch (IllegalStateException e) {
            logger.warn("Blocked deactivation for item {}: {}", id, e.getMessage());
            throw e;
        }
        return false;
    }

    private void validateItemCanBeArchived(Connection conn, int itemId, int tenantId) throws SQLException {
        String sql = "SELECT COUNT(*) AS blocked_count FROM (" +
                "SELECT 1 FROM item_batch WHERE item_id = ? AND tenant_id = ? " +
                "UNION ALL " +
                "SELECT 1 FROM inventory_ledger WHERE item_id = ? AND tenant_id = ? " +
                "UNION ALL " +
                "SELECT 1 FROM purchase_item WHERE item_id = ? AND tenant_id = ? " +
                "UNION ALL " +
                "SELECT 1 FROM sales_item WHERE item_id = ? AND tenant_id = ? " +
                "UNION ALL " +
                "SELECT 1 FROM sales_return_item WHERE item_id = ? AND tenant_id = ? " +
                "UNION ALL " +
                "SELECT 1 FROM purchase_return_item WHERE item_id = ? AND tenant_id = ?" +
                ") refs";

        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            int index = 1;
            for (int i = 0; i < 6; i++) {
                ps.setInt(index++, itemId);
                ps.setInt(index++, tenantId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next() && rs.getInt(1) > 0) {
                    throw new IllegalStateException("Item has stock or transactional references and cannot be deactivated.");
                }
            }
        }
    }

    public List<ItemBatch> getBatchesForItem(int itemId) {
        List<ItemBatch> batches = new ArrayList<>();
        // Select ib.pack_size first (batch-specific), fall back to item.pack_size and item.ratio.
        // This allows each batch to carry its own pack configuration independently of
        // the current item master value (e.g. old 10-pack batches and new 15-pack batches
        // can coexist for the same medicine).
        String sql = "SELECT ib.*, i.name as item_name, i.net_content, u.unit_code as unit_code, " +
                "COALESCE(NULLIF(ib.pack_size, 0), NULLIF(i.pack_size, 0), i.ratio) as effective_pack_size, " +
                "i.ratio, v.name as vendor_name FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "LEFT JOIN vendor v ON ib.vendor_id = v.id AND v.tenant_id = ib.tenant_id " +
                "WHERE ib.item_id = ? AND ib.quantity > 0 AND i.tenant_id = ? AND ib.tenant_id = ? " +
                "ORDER BY ib.expiry_date, COALESCE(v.name, ''), ib.id";

        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, itemId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemBatch batch = new ItemBatch();
                    batch.setId(JdbcUtil.safeGetInt(rs, "id"));
                    batch.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    batch.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
                    batch.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
                    batch.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
                    batch.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    batch.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    batch.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
                    batch.setPurchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    batch.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    batch.setNetContent(JdbcUtil.safeGetString(rs, "net_content"));
                    batch.setUnitCode(JdbcUtil.safeGetString(rs, "unit_code"));
                    // effective_pack_size = ib.pack_size ?? i.pack_size ?? i.ratio
                    BigDecimal psVal = JdbcUtil.safeGetBigDecimal(rs, "effective_pack_size");
                    batch.setPackSize(psVal);
                    batches.add(batch);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving batches for item: {}", itemId, e);
        }
        return batches;
    }


    public List<ItemBatch> getBatchesForSale(int itemId) {
        return getBatchesForSale(itemId, null);
    }

    public List<ItemBatch> getBatchesForSale(int itemId, Integer excludedAdvanceOrderId) {
        List<ItemBatch> rawBatches = getBatchesForItem(itemId);
        if (rawBatches.isEmpty()) {
            return rawBatches;
        }
        Map<Integer, Integer> exactBatchReservations = getActiveBatchReservations(itemId, excludedAdvanceOrderId);
        int reservedQuantity = getActiveReservedQuantity(itemId, excludedAdvanceOrderId);
        return applyReservedQuantityToBatches(rawBatches, exactBatchReservations, reservedQuantity);
    }

    static List<ItemBatch> applyReservedQuantityToBatches(List<ItemBatch> rawBatches, int reservedQuantity) {
        return applyReservedQuantityToBatches(rawBatches, Collections.emptyMap(), reservedQuantity);
    }

    static List<ItemBatch> applyReservedQuantityToBatches(List<ItemBatch> rawBatches,
                                                          Map<Integer, Integer> exactBatchReservations,
                                                          int reservedQuantity) {
        if (rawBatches == null || rawBatches.isEmpty()) {
            return Collections.emptyList();
        }

        int exactReservedApplied = 0;
        List<ItemBatch> exactAdjusted = new ArrayList<>();
        for (ItemBatch batch : rawBatches) {
            if (batch == null) {
                continue;
            }
            int originalQty = Math.max(0, batch.getQuantity());
            int exactReservedQty = 0;
            if (exactBatchReservations != null && batch.getId() > 0) {
                exactReservedQty = Math.max(0, exactBatchReservations.getOrDefault(batch.getId(), 0));
            }
            int appliedExactQty = Math.min(originalQty, exactReservedQty);
            exactReservedApplied += appliedExactQty;
            int availableQty = originalQty - appliedExactQty;
            if (availableQty <= 0) {
                continue;
            }
            exactAdjusted.add(copyBatchWithQuantity(batch, availableQty));
        }

        int remainingReserved = Math.max(0, reservedQuantity);
        remainingReserved = Math.max(0, remainingReserved - exactReservedApplied);
        List<ItemBatch> adjusted = new ArrayList<>();
        for (ItemBatch batch : exactAdjusted) {
            if (batch == null) {
                continue;
            }
            int originalQty = Math.max(0, batch.getQuantity());
            int availableQty = originalQty;
            if (remainingReserved > 0) {
                int consumed = Math.min(remainingReserved, originalQty);
                availableQty -= consumed;
                remainingReserved -= consumed;
            }
            if (availableQty <= 0) {
                continue;
            }
            adjusted.add(copyBatchWithQuantity(batch, availableQty));
        }
        return adjusted;
    }

    private Map<Integer, Integer> getActiveBatchReservations(int itemId, Integer excludedAdvanceOrderId) {
        if (itemId <= 0) {
            return Collections.emptyMap();
        }

        StringBuilder sql = new StringBuilder(
                "SELECT aor.batch_id, COALESCE(SUM(aor.quantity_received), 0) AS reserved_qty " +
                "FROM advance_order_item_receipt aor " +
                "JOIN advance_order_item aoi ON aor.advance_order_item_id = aoi.id AND aoi.tenant_id = aor.tenant_id " +
                "JOIN advance_order ao ON ao.id = aoi.advance_order_id AND ao.tenant_id = aor.tenant_id " +
                "WHERE aoi.item_id = ? AND aor.tenant_id = ? " +
                "AND aor.batch_id IS NOT NULL " +
                "AND aoi.item_status NOT IN ('CANCELLED', 'CONVERTED') " +
                "AND ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED')");
        if (excludedAdvanceOrderId != null && excludedAdvanceOrderId > 0) {
            sql.append(" AND ao.id <> ?");
        }
        sql.append(" GROUP BY aor.batch_id");

        Map<Integer, Integer> reservations = new LinkedHashMap<>();
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, itemId);
            ps.setInt(paramIndex++, TenantContext.getCurrentTenantId());
            if (excludedAdvanceOrderId != null && excludedAdvanceOrderId > 0) {
                ps.setInt(paramIndex, excludedAdvanceOrderId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int batchId = rs.getInt("batch_id");
                    if (batchId <= 0) {
                        continue;
                    }
                    reservations.put(batchId, Math.max(0, rs.getInt("reserved_qty")));
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating exact batch reservations for item {}", itemId, e);
        }
        return reservations;
    }

    private int getActiveReservedQuantity(int itemId, Integer excludedAdvanceOrderId) {
        if (itemId <= 0) {
            return 0;
        }
        StringBuilder sql = new StringBuilder(
                "SELECT COALESCE(SUM(GREATEST(COALESCE(aoi.reserved_quantity, 0), COALESCE(aoi.procured_quantity, 0))), 0) AS reserved_qty " +
                "FROM advance_order_item aoi " +
                "JOIN advance_order ao ON ao.id = aoi.advance_order_id AND ao.tenant_id = aoi.tenant_id " +
                "WHERE aoi.item_id = ? AND aoi.tenant_id = ? " +
                "AND ao.status NOT IN ('CANCELLED','EXPIRED','CONVERTED')");
        if (excludedAdvanceOrderId != null && excludedAdvanceOrderId > 0) {
            sql.append(" AND ao.id <> ?");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int paramIndex = 1;
            ps.setInt(paramIndex++, itemId);
            ps.setInt(paramIndex++, TenantContext.getCurrentTenantId());
            if (excludedAdvanceOrderId != null && excludedAdvanceOrderId > 0) {
                ps.setInt(paramIndex, excludedAdvanceOrderId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return Math.max(0, rs.getInt("reserved_qty"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating reserved quantity for item {}", itemId, e);
        }
        return 0;
    }

    private static ItemBatch copyBatchWithQuantity(ItemBatch source, int quantity) {
        ItemBatch copy = new ItemBatch();
        copy.setId(source.getId());
        copy.setItemId(source.getItemId());
        copy.setItemName(source.getItemName());
        copy.setVendorId(source.getVendorId());
        copy.setVendorName(source.getVendorName());
        copy.setBatchNo(source.getBatchNo());
        copy.setExpiryDate(source.getExpiryDate());
        copy.setQuantity(quantity);
        copy.setPurchaseRate(source.getPurchaseRate());
        copy.setMrp(source.getMrp());
        copy.setNetContent(source.getNetContent());
        copy.setCreatedAt(source.getCreatedAt());
        // Reservation adjustment must not lose the batch-specific pack size.
        // POS uses this value to convert the batch's base-unit stock back to
        // sellable packs after the quantity has been reduced.
        copy.setPackSize(source.getPackSize());
        return copy;
    }

    public boolean updateStock(int itemId, int quantity, boolean isAddition) {
        String sql = "UPDATE item SET current_stock = current_stock " + (isAddition ? "+" : "-") + " ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, quantity);
            ps.setInt(2, itemId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error updating stock for item ID: {}", itemId, e);
        }
        return false;
    }

    public List<Item> getItemsForStockValuation() {
        List<Item> items = new ArrayList<>();
        String sql = "SELECT id, name, current_stock, purchase_rate, mrp, ratio " +
                "FROM item WHERE is_active = true AND current_stock > 0 AND tenant_id = ? " +
                "ORDER BY name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Item item = new Item();
                    item.setId(JdbcUtil.safeGetInt(rs, "id"));
                    item.setName(JdbcUtil.safeGetString(rs, "name"));
                    item.setCurrentStock(JdbcUtil.safeGetInt(rs, "current_stock"));
                    item.setPurchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    item.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    item.setRatio(JdbcUtil.safeGetBigDecimal(rs, "ratio"));
                    items.add(item);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving items for stock valuation", e);
        }
        return items;
    }

    private Item mapResultSetToItem(ResultSet rs) throws SQLException {
        Item item = new Item();
        item.setId(JdbcUtil.safeGetInt(rs, "id"));
        item.setName(JdbcUtil.safeGetString(rs, "name"));
        item.setBarcode(JdbcUtil.safeGetString(rs, "barcode"));
        item.setGenericName(JdbcUtil.safeGetString(rs, "generic_name"));
        item.setHsnCode(JdbcUtil.safeGetString(rs, "hsn_code"));
        item.setBrandId(JdbcUtil.safeGetInt(rs, "brand_id"));
        item.setBrandName(JdbcUtil.safeGetString(rs, "brand_name"));
        item.setCategoryId(JdbcUtil.safeGetInt(rs, "category_id"));
        item.setCategoryName(JdbcUtil.safeGetString(rs, "category_name"));
        item.setManufacturerId(JdbcUtil.safeGetInt(rs, "manufacturer_id"));
        item.setManufacturerName(JdbcUtil.safeGetString(rs, "manufacturer_name"));
        item.setUnitId(JdbcUtil.safeGetInt(rs, "unit_id"));
        item.setTaxId(JdbcUtil.safeGetInt(rs, "tax_id"));
        item.setTaxName(JdbcUtil.safeGetString(rs, "tax_name"));
        item.setTaxPercentage(JdbcUtil.safeGetBigDecimal(rs, "tax_percentage"));
        item.setCessPercent(JdbcUtil.safeGetBigDecimal(rs, "cess_percent"));
        item.setTaxType(GstComplianceUtil.resolveSupplyCategory(JdbcUtil.safeGetString(rs, "tax_type")));
        item.setReorderLevel(JdbcUtil.safeGetInt(rs, "reorder_level"));
        item.setCurrentStock(JdbcUtil.safeGetInt(rs, "current_stock"));
        item.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
        item.setPurchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
        item.setSellingRate(JdbcUtil.safeGetBigDecimal(rs, "selling_rate"));
        item.setRatio(JdbcUtil.safeGetBigDecimal(rs, "ratio"));
        item.setLooseSale(rs.getBoolean("is_loose_sale"));
        item.setNetContent(JdbcUtil.safeGetString(rs, "net_content"));
        item.setUnitCode(JdbcUtil.safeGetString(rs, "unit_code"));
        item.setMarkupPercentage(JdbcUtil.safeGetBigDecimal(rs, "markup_percentage"));
        item.setNote(JdbcUtil.safeGetString(rs, "note"));
        item.setPrescriptionRequired(rs.getBoolean("is_prescription_required"));
        item.setDrugScheduleId(JdbcUtil.safeGetInt(rs, "drug_schedule_id"));
        item.setDrugScheduleName(JdbcUtil.safeGetString(rs, "drug_schedule_name"));
        item.setRackId(JdbcUtil.safeGetInt(rs, "rack_id"));
        item.setRackName(JdbcUtil.safeGetString(rs, "rack_name"));
        item.setActive(rs.getBoolean("is_active"));
        item.setStyleCode(JdbcUtil.safeGetString(rs, "style_code"));
        item.setMaterial(JdbcUtil.safeGetString(rs, "material"));
        item.setGender(JdbcUtil.safeGetString(rs, "gender"));
        item.setPackSize(JdbcUtil.safeGetBigDecimal(rs, "pack_size"));
        item.setPurchasePackPrice(JdbcUtil.safeGetBigDecimal(rs, "purchase_pack_price"));
        item.setSalePackPrice(JdbcUtil.safeGetBigDecimal(rs, "sale_pack_price"));
        item.setUnitPurchasePrice(JdbcUtil.safeGetBigDecimal(rs, "unit_purchase_price"));
        item.setUnitSalePrice(JdbcUtil.safeGetBigDecimal(rs, "unit_sale_price"));
        item.setArchivedAt(JdbcUtil.safeGetLocalDateTime(rs, "archived_at"));
        item.setArchivedBy(JdbcUtil.safeGetInt(rs, "archived_by"));
        item.setArchiveReason(JdbcUtil.safeGetString(rs, "archive_reason"));
        try {
            item.setWholesaleRate(rs.getBigDecimal("wholesale_rate"));
        } catch (SQLException ignored) {}
        try {
            item.setSeason(rs.getString("season"));
            item.setGsm(rs.getString("gsm"));
            item.setComposition(rs.getString("composition"));
            item.setImagePath(rs.getString("image_path"));
        } catch (SQLException ignored) {}

        return item;
    }

    public List<ItemBatch> getExpiringSoonBatches(int days) {
        return getExpiringSoonBatches(days, 0);
    }

    public List<ItemBatch> getExpiringSoonBatches(int days, int limit) {
        List<ItemBatch> batches = new ArrayList<>();
        LocalDate expiryThreshold = LocalDate.now().plusDays(days);

        StringBuilder sql = new StringBuilder("SELECT ib.*, i.name as item_name, i.net_content, u.unit_code as unit_code, i.pack_size, i.ratio, v.name as vendor_name FROM item_batch ib " +
                "JOIN item i ON ib.item_id = i.id " +
                "LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id " +
                "LEFT JOIN vendor v ON ib.vendor_id = v.id AND v.tenant_id = ib.tenant_id " +
                "WHERE ib.expiry_date <= ? AND ib.quantity > 0 AND i.tenant_id = ? AND ib.tenant_id = ? " +
                "ORDER BY ib.expiry_date ASC NULLS LAST, COALESCE(v.name, ''), ib.id ASC");
        if (limit > 0) {
            sql.append(" LIMIT ?");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setDate(1, Date.valueOf(expiryThreshold));
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            if (limit > 0) {
                ps.setInt(4, limit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    ItemBatch batch = new ItemBatch();
                    batch.setId(JdbcUtil.safeGetInt(rs, "id"));
                    batch.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    batch.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
                    batch.setVendorId(JdbcUtil.safeGetInt(rs, "vendor_id"));
                    batch.setVendorName(JdbcUtil.safeGetString(rs, "vendor_name"));
                    batch.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    batch.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    batch.setQuantity(JdbcUtil.safeGetInt(rs, "quantity"));
                    batch.setPurchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"));
                    batch.setMrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"));
                    batch.setNetContent(JdbcUtil.safeGetString(rs, "net_content"));
                    batch.setUnitCode(JdbcUtil.safeGetString(rs, "unit_code"));
                    BigDecimal psVal = JdbcUtil.safeGetBigDecimal(rs, "pack_size");
                    if (psVal == null || psVal.compareTo(BigDecimal.ONE) <= 0) {
                        psVal = JdbcUtil.safeGetBigDecimal(rs, "ratio");
                    }
                    batch.setPackSize(psVal);
                    batches.add(batch);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving expiring batches for days: {}", days, e);
        }
        return batches;
    }
    public boolean removeExpiredStock(List<ItemBatch> expiredBatches, int userId) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {
                String sqlUpdateBatch = "UPDATE item_batch SET quantity = 0 WHERE id = ? AND tenant_id = ?";
                String sqlUpdateMaster = "UPDATE item SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ? AND current_stock >= ?";
                String sqlAudit = "INSERT INTO stock_adjustment_log (batch_id, item_id, old_quantity, new_quantity, difference, reason, adjusted_by, tenant_id) " +
                        "VALUES (?, ?, ?, 0, ?, ?, ?, ?)";

                try (PreparedStatement psBatch = conn.prepareStatement(sqlUpdateBatch);
                     PreparedStatement psMaster = conn.prepareStatement(sqlUpdateMaster);
                     PreparedStatement psAudit = conn.prepareStatement(sqlAudit);
                     PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {

                    int tenantId = TenantContext.getCurrentTenantId();
                    for (ItemBatch batch : expiredBatches) {
                        psBatch.setInt(1, batch.getId());
                        psBatch.setInt(2, tenantId);
                        psBatch.addBatch();

                        psMaster.setInt(1, batch.getQuantity());
                        psMaster.setInt(2, batch.getItemId());
                        psMaster.setInt(3, tenantId);
                        psMaster.setInt(4, batch.getQuantity());
                        psMaster.addBatch();

                        psAudit.setInt(1, batch.getId());
                        psAudit.setInt(2, batch.getItemId());
                        psAudit.setInt(3, batch.getQuantity());
                        psAudit.setInt(4, -batch.getQuantity());
                        psAudit.setString(5, "Auto-removal of expired stock");
                        psAudit.setInt(6, userId);
                        psAudit.setInt(7, tenantId);
                        psAudit.addBatch();

                        com.saitech.pos.model.Item tempItem = new com.saitech.pos.model.Item();
                        tempItem.setNetContent(batch.getNetContent());
                        BigDecimal packSize = tempItem.getEffectivePackSize();
                        BigDecimal unitCost = (batch.getPurchaseRate() != null && packSize.compareTo(BigDecimal.ZERO) > 0)
                                ? batch.getPurchaseRate().divide(packSize, 4, java.math.RoundingMode.HALF_UP)
                                : (batch.getPurchaseRate() != null ? batch.getPurchaseRate() : BigDecimal.ZERO);

                        InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, batch.getItemId(), batch.getId(),
                                batch.getBatchNo(), "EXPIRY_WRITEOFF", "SYSTEM", -batch.getQuantity(), unitCost);
                        psLedger.addBatch();
                    }

                    ensureUpdatesApplied(psBatch.executeBatch(), "expired batch write-down");
                    ensureUpdatesApplied(psMaster.executeBatch(), "expired master stock write-down");
                    ensureUpdatesApplied(psAudit.executeBatch(), "expired stock audit log");
                    psLedger.executeBatch();
                }

                conn.commit();
                return true;
            } catch (SQLException e) {
                try { conn.rollback(); } catch (SQLException ex) { logger.error("Rollback failed", ex); }
                throw e;
            } finally {
                try { conn.setAutoCommit(previousAutoCommit); } catch (SQLException ex) { logger.warn("Could not restore auto-commit after expired stock removal", ex); }
            }
        } catch (SQLException e) {
            logger.error("Error removing expired stock", e);
            return false;
        }
    }
    public List<com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem> getAllBatchesForAdjustment() {
        return getBatchesForAdjustment(null, 0);
    }

    public List<com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem> getBatchesForAdjustment(String query, int limit) {
        List<com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem> items = new ArrayList<>();
        String trimmedQuery = query != null ? query.trim() : "";
        
        // Use UNION to get both batches and variant-level stock for retail.
        StringBuilder sql = new StringBuilder();
        sql.append("SELECT batch_id, variant_id, item_id, item_name, variant_name, batch_no, expiry_date, quantity, pack_size, ratio, net_content, unit_code, tenant_id FROM (");
        sql.append("  SELECT ib.id AS batch_id, CAST(NULL AS INTEGER) AS variant_id, ib.item_id, i.name AS item_name, ");
        sql.append("         CAST(NULL AS VARCHAR) AS variant_name, ib.batch_no, ib.expiry_date, ib.quantity, ");
        sql.append("         i.pack_size, i.ratio, i.net_content, u.unit_code, ib.tenant_id ");
        sql.append("  FROM item_batch ib JOIN item i ON ib.item_id = i.id AND i.tenant_id = ib.tenant_id ");
        sql.append("  LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id ");
        sql.append("  WHERE ib.quantity > 0 AND ib.tenant_id = ? ");
        if (!trimmedQuery.isEmpty()) {
            sql.append("  AND (i.name ILIKE ? OR ib.batch_no ILIKE ?) ");
        }
        sql.append("  UNION ALL ");
        sql.append("  SELECT CAST(NULL AS INTEGER) AS batch_id, iv.id AS variant_id, iv.item_id, i.name AS item_name, ");
        sql.append("         iv.variant_name, CAST(NULL AS VARCHAR) AS batch_no, CAST(NULL AS DATE) AS expiry_date, ");
        sql.append("         iv.current_stock AS quantity, i.pack_size, i.ratio, i.net_content, u.unit_code, iv.tenant_id ");
        sql.append("  FROM item_variant iv JOIN item i ON iv.item_id = i.id AND i.tenant_id = iv.tenant_id ");
        sql.append("  LEFT JOIN unit u ON i.unit_id = u.id AND u.tenant_id = i.tenant_id ");
        sql.append("  WHERE iv.current_stock >= 0 AND iv.is_active = true AND iv.tenant_id = ? ");
        if (!trimmedQuery.isEmpty()) {
            sql.append("  AND (i.name ILIKE ? OR iv.variant_name ILIKE ? OR iv.sku ILIKE ?) ");
        }
        sql.append(") combined ");
        sql.append("ORDER BY item_name, variant_name NULLS FIRST, expiry_date NULLS LAST, batch_id NULLS LAST ");
        if (limit > 0) {
            sql.append("LIMIT ?");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int tenantId = TenantContext.getCurrentTenantId();
            int parameterIndex = 1;
            ps.setInt(parameterIndex++, tenantId);
            if (!trimmedQuery.isEmpty()) {
                String likeQuery = "%" + trimmedQuery + "%";
                ps.setString(parameterIndex++, likeQuery);
                ps.setString(parameterIndex++, likeQuery);
            }
            ps.setInt(parameterIndex++, tenantId);
            if (!trimmedQuery.isEmpty()) {
                String likeQuery = "%" + trimmedQuery + "%";
                ps.setString(parameterIndex++, likeQuery);
                ps.setString(parameterIndex++, likeQuery);
                ps.setString(parameterIndex++, likeQuery);
            }
            if (limit > 0) {
                ps.setInt(parameterIndex, limit);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem item = new com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem();
                    item.setBatchId(JdbcUtil.safeGetInt(rs, "batch_id"));
                    item.setVariantId((Integer) rs.getObject("variant_id"));
                    item.setItemId(JdbcUtil.safeGetInt(rs, "item_id"));
                    item.setItemName(JdbcUtil.safeGetString(rs, "item_name"));
                    item.setVariantName(JdbcUtil.safeGetString(rs, "variant_name"));
                    item.setBatchNo(JdbcUtil.safeGetString(rs, "batch_no"));
                    item.setExpiryDate(JdbcUtil.safeGetLocalDate(rs, "expiry_date"));
                    String unitCode = JdbcUtil.safeGetString(rs, "unit_code");
                    BigDecimal stockMult = com.saitech.pos.util.PharmacyQuantityUtil.effectiveStockMultiplier(
                            JdbcUtil.safeGetBigDecimal(rs, "pack_size"),
                            JdbcUtil.safeGetBigDecimal(rs, "ratio"),
                            JdbcUtil.safeGetString(rs, "net_content"),
                            unitCode,
                            item.getItemName());
                    item.setUnitRatio(stockMult);
                    item.setUnitCode(unitCode);
                    item.setSystemStock(JdbcUtil.safeGetInt(rs, "quantity"));
                    item.setPhysicalStock(JdbcUtil.safeGetInt(rs, "quantity"));
                    item.setDifference(0);
                    items.add(item);
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading stock batches for adjustment", e);
        }
        return items;
    }

    public boolean saveStockAdjustments(List<com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem> adjustmentList, String reason, String reference, int userId) {
        if (adjustmentList == null) {
            return false;
        }
        for (com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem item : adjustmentList) {
            if (item == null) {
                continue;
            }
            if (item.getPhysicalStock() < 0) {
                logger.warn("Rejected stock adjustment because physical stock was negative for batch {} / item {}.",
                        item.getBatchId(), item.getItemId());
                return false;
            }
        }
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean previousAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try {

            String sqlBatch = "UPDATE item_batch SET quantity = quantity + ? WHERE id = ? AND tenant_id = ? AND quantity + ? >= 0";
            String sqlVariant = "UPDATE item_variant SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ? AND current_stock + ? >= 0";
            String sqlItem = "UPDATE item SET current_stock = current_stock + ? WHERE id = ? AND tenant_id = ? AND current_stock + ? >= 0";
            String sqlLog = "INSERT INTO stock_adjustment_log " +
                    "(batch_id, variant_id, item_id, old_quantity, new_quantity, difference, reason, reference, adjusted_by, adjustment_date, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (PreparedStatement psBatch = conn.prepareStatement(sqlBatch);
                 PreparedStatement psVariant = conn.prepareStatement(sqlVariant);
                 PreparedStatement psItem = conn.prepareStatement(sqlItem);
                 PreparedStatement psLog = conn.prepareStatement(sqlLog);
                 PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {

                int tenantId = TenantContext.getCurrentTenantId();

                for (com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem item : adjustmentList) {
                    if (item.getDifference() == 0) continue;

                    // 1. Update batch/variant
                    if (item.getVariantId() != null && item.getVariantId() > 0) {
                        psVariant.setInt(1, item.getDifference());
                        psVariant.setInt(2, item.getVariantId());
                        psVariant.setInt(3, tenantId);
                        psVariant.setInt(4, item.getDifference());
                        psVariant.addBatch();
                    } else if (item.getBatchId() > 0) {
                        psBatch.setInt(1, item.getDifference());
                        psBatch.setInt(2, item.getBatchId());
                        psBatch.setInt(3, tenantId);
                        psBatch.setInt(4, item.getDifference());
                        psBatch.addBatch();
                    }

                    // 2. Update master
                    psItem.setInt(1, item.getDifference());
                    psItem.setInt(2, item.getItemId());
                    psItem.setInt(3, tenantId);
                    psItem.setInt(4, item.getDifference());
                    psItem.addBatch();

                    // 3. Log
                    if (item.getBatchId() > 0) {
                        psLog.setInt(1, item.getBatchId());
                        psLog.setNull(2, java.sql.Types.INTEGER);
                    } else {
                        psLog.setNull(1, java.sql.Types.INTEGER);
                        if (item.getVariantId() != null) {
                            psLog.setInt(2, item.getVariantId());
                        } else {
                            psLog.setNull(2, java.sql.Types.INTEGER);
                        }
                    }
                    psLog.setInt(3, item.getItemId());
                    psLog.setInt(4, item.getSystemStock());
                    psLog.setInt(5, item.getPhysicalStock());
                    psLog.setInt(6, item.getDifference());
                    psLog.setString(7, reason);
                    psLog.setString(8, reference);
                    psLog.setInt(9, userId);
                    psLog.setTimestamp(10, new java.sql.Timestamp(System.currentTimeMillis()));
                    psLog.setInt(11, tenantId);
                    psLog.addBatch();

                    if (item.getVariantId() != null && item.getVariantId() > 0) {
                         InventoryLedgerDAO.bindLedgerVariant(psLedger, 1, item.getItemId(), item.getVariantId(),
                                "ADJUSTMENT", reference, item.getDifference(), null);
                    } else {
                        InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(), item.getBatchId(),
                                item.getBatchNo(), "ADJUSTMENT", reference, item.getDifference(), null);
                    }
                    psLedger.addBatch();
                }

                psBatch.executeBatch();
                psVariant.executeBatch();
                ensureUpdatesApplied(psItem.executeBatch(), "stock adjustment master update");
                ensureUpdatesApplied(psLog.executeBatch(), "stock adjustment audit log");
                psLedger.executeBatch();

                // Requirement: Regulatory Audit Log for Manual Inventory Correction
                new AuditDAO().log(conn, "item", 0, "STOCK_ADJUST", 
                    "Manual adjustment of " + adjustmentList.size() + " batch(es). Reason: " + reason + " / Ref: " + reference);
            }

            conn.commit();
            return true;
            } catch (SQLException e) {
                try { conn.rollback(); } catch (SQLException ex) { logger.error("Rollback failed", ex); }
                throw e;
            } finally {
                try { conn.setAutoCommit(previousAutoCommit); } catch (SQLException ex) { logger.warn("Could not restore auto-commit after stock adjustment", ex); }
            }
        } catch (SQLException e) {
            logger.error("Error saving stock adjustments", e);
            return false;
        }
    }

    private void ensureUpdatesApplied(int[] results, String operation) throws SQLException {
        if (results == null) {
            return;
        }
        for (int result : results) {
            if (result == 0) {
                throw new SQLException("Unable to complete " + operation + " because one or more stock records were not updated.");
            }
        }
    }

    private List<Item> loadItemsByIds(List<Integer> itemIds) {
        if (itemIds.isEmpty()) {
            return Collections.emptyList();
        }

        List<Item> items = new ArrayList<>();
        StringBuilder rankedValues = new StringBuilder("VALUES ");
        for (int i = 0; i < itemIds.size(); i++) {
            if (i > 0) {
                rankedValues.append(", ");
            }
            rankedValues.append("(?, ?)");
        }

        String sql = ITEM_SELECT_FIELDS +
                ITEM_MASTER_JOINS +
                "JOIN (" + rankedValues + ") AS ranked(id, ord) ON ranked.id = i.id " +
                "ORDER BY ranked.ord";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int index = 1;
            for (int i = 0; i < itemIds.size(); i++) {
                ps.setInt(index++, itemIds.get(i));
                ps.setInt(index++, i);
            }

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading ranked item search results", e);
        }
        return items;
    }

    public void streamInventoryItems(String searchText, String categoryName, String stockStatus, java.util.function.Consumer<Item> consumer) {
        StringBuilder sql = new StringBuilder(ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.is_active = true AND i.tenant_id = ? ");
        appendInventoryCriteria(sql, searchText, categoryName, stockStatus);
        sql.append(" ORDER BY i.name ");

        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            try {
                // PostgreSQL streaming requirements
                conn.setAutoCommit(false);
                try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
                    ps.setFetchSize(1000); 
                    bindInventoryCriteria(ps, searchText, categoryName, stockStatus);
                    try (ResultSet rs = ps.executeQuery()) {
                        while (rs.next()) {
                            consumer.accept(mapResultSetToItem(rs));
                        }
                    }
                }
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (SQLException e) {
            logger.error("Error streaming filtered inventory items", e);
        }
    }

    private List<Item> getInventoryItemsByCriteria(String searchText, String categoryName, String stockStatus, int offset, int limit) {
        if (searchText != null && !searchText.trim().isEmpty()) {
            return getInventorySearchItems(searchText, categoryName, stockStatus, offset, limit);
        }

        List<Item> items = new ArrayList<>();
        StringBuilder sql = new StringBuilder(ITEM_SELECT_FIELDS + ITEM_MASTER_JOINS +
                "WHERE i.is_active = true AND i.tenant_id = ? ");
        appendInventoryPageCriteria(sql, searchText, categoryName, stockStatus);
        appendInventoryPageOrdering(sql, searchText);
        if (limit > 0 && limit < Integer.MAX_VALUE) {
            sql.append(" LIMIT ? OFFSET ? ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = bindInventoryPageCriteria(ps, searchText, categoryName, stockStatus);
            index = bindInventoryPageOrdering(ps, index, searchText);
            if (limit > 0 && limit < Integer.MAX_VALUE) {
                ps.setInt(index++, limit);
                ps.setInt(index, Math.max(offset, 0));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving filtered inventory item ids", e);
        }
        return items;
    }

    private List<Item> getInventorySearchItems(String searchText, String categoryName, String stockStatus, int offset, int limit) {
        List<InventorySearchClause> clauses = buildInventorySearchClauses(searchText);
        if (clauses.isEmpty()) {
            return Collections.emptyList();
        }

        List<Item> items = new ArrayList<>();
        StringBuilder sql = new StringBuilder(buildInventorySearchCteSql(clauses, categoryName, stockStatus));
        sql.append(ITEM_SELECT_FIELDS);
        sql.append("FROM (SELECT id, MIN(rank) AS rank FROM matched GROUP BY id) ranked ");
        sql.append("JOIN item i ON i.id = ranked.id ");
        sql.append(ITEM_DETAIL_JOINS);
        sql.append("ORDER BY ranked.rank, i.name, i.id ");
        if (limit > 0 && limit < Integer.MAX_VALUE) {
            sql.append("LIMIT ? OFFSET ? ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = bindInventorySearchClauses(ps, clauses, categoryName, stockStatus);
            if (limit > 0 && limit < Integer.MAX_VALUE) {
                ps.setInt(index++, limit);
                ps.setInt(index, Math.max(offset, 0));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    items.add(mapResultSetToItem(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving optimized inventory search items", e);
        }
        return items;
    }

    private int getInventoryItemCount(String searchText, String categoryName, String stockStatus) {
        if (searchText != null && !searchText.trim().isEmpty()) {
            return getInventorySearchCount(searchText, categoryName, stockStatus);
        }

        StringBuilder sql = new StringBuilder("SELECT COUNT(*) FROM item i " +
                "WHERE i.is_active = true AND i.tenant_id = ? ");
        appendInventoryPageCriteria(sql, searchText, categoryName, stockStatus);

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bindInventoryPageCriteria(ps, searchText, categoryName, stockStatus);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting filtered inventory items", e);
        }
        return 0;
    }

    private List<Integer> getInventorySearchPageIds(String searchText, String categoryName, String stockStatus, int offset, int limit) {
        List<InventorySearchClause> clauses = buildInventorySearchClauses(searchText);
        if (clauses.isEmpty()) {
            return Collections.emptyList();
        }

        List<Integer> itemIds = new ArrayList<>();
        StringBuilder sql = new StringBuilder(buildInventorySearchCteSql(clauses, categoryName, stockStatus));
        sql.append(" SELECT i.id ");
        sql.append("FROM (SELECT id, MIN(rank) AS rank FROM matched GROUP BY id) ranked ");
        sql.append("JOIN item i ON i.id = ranked.id ");
        sql.append("ORDER BY ranked.rank, i.name, i.id ");
        if (limit > 0 && limit < Integer.MAX_VALUE) {
            sql.append("LIMIT ? OFFSET ? ");
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = bindInventorySearchClauses(ps, clauses, categoryName, stockStatus);
            if (limit > 0 && limit < Integer.MAX_VALUE) {
                ps.setInt(index++, limit);
                ps.setInt(index, Math.max(offset, 0));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    itemIds.add(rs.getInt(1));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving optimized inventory search page", e);
        }
        return itemIds;
    }

    private int getInventorySearchCount(String searchText, String categoryName, String stockStatus) {
        List<InventorySearchClause> clauses = buildInventorySearchClauses(searchText);
        if (clauses.isEmpty()) {
            return 0;
        }

        StringBuilder sql = new StringBuilder(buildInventorySearchCteSql(clauses, categoryName, stockStatus));
        sql.append(" SELECT COUNT(*) FROM (SELECT DISTINCT id FROM matched) matched_ids");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            bindInventorySearchClauses(ps, clauses, categoryName, stockStatus);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting optimized inventory search results", e);
        }
        return 0;
    }

    private List<InventorySearchClause> buildInventorySearchClauses(String searchText) {
        String trimmed = searchText == null ? "" : searchText.trim();
        if (trimmed.isEmpty()) {
            return Collections.emptyList();
        }

        String normalized = trimmed.toLowerCase(Locale.ROOT);
        String prefix = normalized + "%";
        String contains = "%" + normalized + "%";
        List<InventorySearchClause> clauses = new ArrayList<>();
        clauses.add(new InventorySearchClause(0, "i.barcode IS NOT NULL AND LOWER(i.barcode) = ?", normalized));
        clauses.add(new InventorySearchClause(1, "i.barcode IS NOT NULL AND LOWER(i.barcode) LIKE ?", prefix));
        clauses.add(new InventorySearchClause(2, "LOWER(i.name) LIKE ?", prefix));
        clauses.add(new InventorySearchClause(3, "i.generic_name IS NOT NULL AND LOWER(i.generic_name) LIKE ?", prefix));
        clauses.add(new InventorySearchClause(4,
                "EXISTS (SELECT 1 FROM brand b WHERE b.id = i.brand_id AND b.tenant_id = i.tenant_id AND LOWER(b.name) LIKE ?)",
                prefix));
        clauses.add(new InventorySearchClause(5,
                "EXISTS (SELECT 1 FROM manufacturer m WHERE m.id = i.manufacturer_id AND m.tenant_id = i.tenant_id AND LOWER(m.name) LIKE ?)",
                prefix));
        clauses.add(new InventorySearchClause(6, "i.barcode IS NOT NULL AND LOWER(i.barcode) LIKE ?", contains));
        clauses.add(new InventorySearchClause(7, "LOWER(i.name) LIKE ?", contains));
        clauses.add(new InventorySearchClause(8, "i.generic_name IS NOT NULL AND LOWER(i.generic_name) LIKE ?", contains));
        clauses.add(new InventorySearchClause(9,
                "EXISTS (SELECT 1 FROM brand b WHERE b.id = i.brand_id AND b.tenant_id = i.tenant_id AND LOWER(b.name) LIKE ?)",
                contains));
        clauses.add(new InventorySearchClause(10,
                "EXISTS (SELECT 1 FROM manufacturer m WHERE m.id = i.manufacturer_id AND m.tenant_id = i.tenant_id AND LOWER(m.name) LIKE ?)",
                contains));
        
        // Retail Integration: Search in Variations
        clauses.add(new InventorySearchClause(1, 
                "EXISTS (SELECT 1 FROM item_variant iv WHERE iv.item_id = i.id AND iv.tenant_id = i.tenant_id AND (LOWER(iv.barcode) = ? OR LOWER(iv.sku) = ?))",
                normalized, normalized));
        clauses.add(new InventorySearchClause(5, 
                "EXISTS (SELECT 1 FROM item_variant iv WHERE iv.item_id = i.id AND iv.tenant_id = i.tenant_id AND (LOWER(iv.variant_name) LIKE ? OR LOWER(iv.sku) LIKE ?))",
                prefix, prefix));
        clauses.add(new InventorySearchClause(9, 
                "EXISTS (SELECT 1 FROM item_variant iv WHERE iv.item_id = i.id AND iv.tenant_id = i.tenant_id AND (LOWER(iv.variant_name) LIKE ?))",
                contains));

        return clauses;
    }

    private String buildInventorySearchCteSql(List<InventorySearchClause> clauses, String categoryName, String stockStatus) {
        StringBuilder sql = new StringBuilder("WITH matched AS (");
        for (int i = 0; i < clauses.size(); i++) {
            InventorySearchClause clause = clauses.get(i);
            if (i > 0) {
                sql.append(" UNION ALL ");
            }
            sql.append("SELECT i.id, ").append(clause.rank()).append(" AS rank ");
            sql.append("FROM item i WHERE i.is_active = true AND i.tenant_id = ? ");
            appendInventorySearchSharedFilters(sql, categoryName, stockStatus);
            sql.append(" AND ").append(clause.conditionSql()).append(" ");
        }
        sql.append(")");
        return sql.toString();
    }

    private void appendInventorySearchSharedFilters(StringBuilder sql, String categoryName, String stockStatus) {
        if (categoryName != null && !categoryName.isBlank() && !"All Categories".equalsIgnoreCase(categoryName)) {
            sql.append(" AND EXISTS (SELECT 1 FROM category c WHERE c.id = i.category_id AND c.tenant_id = i.tenant_id AND LOWER(c.name) = ?) ");
        }
        appendStockStatusClause(sql, stockStatus);
    }

    private int bindInventorySearchClauses(PreparedStatement ps, List<InventorySearchClause> clauses, String categoryName, String stockStatus) throws SQLException {
        int index = 1;
        int tenantId = TenantContext.getCurrentTenantId();
        boolean hasCategoryFilter = categoryName != null && !categoryName.isBlank() && !"All Categories".equalsIgnoreCase(categoryName);
        String normalizedCategory = hasCategoryFilter ? categoryName.trim().toLowerCase(Locale.ROOT) : null;

        for (InventorySearchClause clause : clauses) {
            ps.setInt(index++, tenantId);
            if (hasCategoryFilter) {
                ps.setString(index++, normalizedCategory);
            }
            for (String val : clause.parameterValues()) {
                ps.setString(index++, val);
            }
        }
        return index;
    }

    private void appendInventoryPageCriteria(StringBuilder sql, String searchText, String categoryName, String stockStatus) {
        if (searchText != null && !searchText.trim().isEmpty()) {
            sql.append(" AND (i.name ILIKE ? OR i.generic_name ILIKE ? OR i.barcode ILIKE ? ");
            sql.append("OR EXISTS (SELECT 1 FROM brand b WHERE b.id = i.brand_id AND b.tenant_id = i.tenant_id AND b.name ILIKE ?) ");
            sql.append("OR EXISTS (SELECT 1 FROM manufacturer m WHERE m.id = i.manufacturer_id AND m.tenant_id = i.tenant_id AND m.name ILIKE ?)) ");
        }
        if (categoryName != null && !categoryName.isBlank() && !"All Categories".equalsIgnoreCase(categoryName)) {
            sql.append(" AND EXISTS (SELECT 1 FROM category c WHERE c.id = i.category_id AND c.tenant_id = i.tenant_id AND LOWER(c.name) = ?) ");
        }
        appendStockStatusClause(sql, stockStatus);
    }

    private int bindInventoryPageCriteria(PreparedStatement ps, String searchText, String categoryName, String stockStatus) throws SQLException {
        int index = 1;
        ps.setInt(index++, TenantContext.getCurrentTenantId());

        if (searchText != null && !searchText.trim().isEmpty()) {
            String q = "%" + searchText.trim() + "%";
            ps.setString(index++, q);
            ps.setString(index++, q);
            ps.setString(index++, q);
            ps.setString(index++, q);
            ps.setString(index++, q);
        }
        if (categoryName != null && !categoryName.isBlank() && !"All Categories".equalsIgnoreCase(categoryName)) {
            ps.setString(index++, categoryName.trim().toLowerCase(Locale.ROOT));
        }
        return index;
    }

    private void appendInventoryPageOrdering(StringBuilder sql, String searchText) {
        if (searchText != null && !searchText.trim().isEmpty()) {
            sql.append(" ORDER BY CASE ");
            sql.append("WHEN i.barcode ILIKE ? THEN 0 ");
            sql.append("WHEN i.barcode ILIKE ? THEN 1 ");
            sql.append("WHEN i.name ILIKE ? THEN 2 ");
            sql.append("WHEN i.generic_name ILIKE ? THEN 3 ");
            sql.append("ELSE 4 END, i.name, i.id ");
            return;
        }
        sql.append(" ORDER BY i.name, i.id ");
    }

    private int bindInventoryPageOrdering(PreparedStatement ps, int index, String searchText) throws SQLException {
        if (searchText == null || searchText.trim().isEmpty()) {
            return index;
        }

        String trimmed = searchText.trim();
        String prefix = trimmed + "%";
        ps.setString(index++, trimmed);
        ps.setString(index++, prefix);
        ps.setString(index++, prefix);
        ps.setString(index++, prefix);
        return index;
    }

    private void appendInventoryCriteria(StringBuilder sql, String searchText, String categoryName, String stockStatus) {
        if (searchText != null && !searchText.trim().isEmpty()) {
            sql.append(" AND (LOWER(i.name) LIKE ? OR LOWER(COALESCE(i.generic_name, '')) LIKE ? " +
                    "OR LOWER(COALESCE(i.barcode, '')) LIKE ? OR LOWER(COALESCE(b.name, '')) LIKE ? " +
                    "OR LOWER(COALESCE(m.name, '')) LIKE ?) ");
        }
        if (categoryName != null && !categoryName.isBlank() && !"All Categories".equalsIgnoreCase(categoryName)) {
            sql.append(" AND LOWER(COALESCE(c.name, '')) = ? ");
        }
        appendStockStatusClause(sql, stockStatus);
    }

    private static void appendStockStatusClause(StringBuilder sql, String stockStatus) {
        if (stockStatus == null || stockStatus.isBlank() || "All Status".equalsIgnoreCase(stockStatus)) {
            return;
        }
        switch (stockStatus) {
            case "Needs Pricing" -> sql.append(
                    " AND (COALESCE(i.selling_rate, 0) <= 0 AND COALESCE(i.mrp, 0) <= 0 AND COALESCE(i.wholesale_rate, 0) <= 0 " +
                    "AND NOT EXISTS (SELECT 1 FROM item_variant ivp WHERE ivp.item_id = i.id AND ivp.tenant_id = i.tenant_id " +
                    "AND COALESCE(ivp.is_active, true) = true AND (COALESCE(ivp.selling_rate, 0) > 0 OR COALESCE(ivp.mrp, 0) > 0 OR COALESCE(ivp.wholesale_rate, 0) > 0))) ");
            case "In Stock" -> sql.append(" AND i.current_stock > i.reorder_level ");
            case "Low Stock" -> sql.append(" AND i.current_stock > 0 AND i.current_stock <= i.reorder_level ");
            case "Out of Stock" -> sql.append(" AND i.current_stock <= 0 ");
            default -> {
            }
        }
    }

    private int bindInventoryCriteria(PreparedStatement ps, String searchText, String categoryName, String stockStatus) throws SQLException {
        int index = 1;
        ps.setInt(index++, TenantContext.getCurrentTenantId());

        if (searchText != null && !searchText.trim().isEmpty()) {
            String q = "%" + searchText.trim().toLowerCase(Locale.ROOT) + "%";
            ps.setString(index++, q);
            ps.setString(index++, q);
            ps.setString(index++, q);
            ps.setString(index++, q);
            ps.setString(index++, q);
        }
        if (categoryName != null && !categoryName.isBlank() && !"All Categories".equalsIgnoreCase(categoryName)) {
            ps.setString(index++, categoryName.trim().toLowerCase(Locale.ROOT));
        }
        return index;
    }

    private record InventorySearchClause(int rank, String conditionSql, String... parameterValues) {
    }

    public List<com.saitech.pos.model.ItemVariant> getLowStockVariants() {
        List<com.saitech.pos.model.ItemVariant> variants = new ArrayList<>();
        String sql = "SELECT iv.*, i.name as item_name FROM item_variant iv " +
                "JOIN item i ON iv.item_id = i.id " +
                "WHERE iv.current_stock <= iv.reorder_level AND iv.is_active = true AND iv.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    com.saitech.pos.model.ItemVariant variant = new com.saitech.pos.model.ItemVariant();
                    variant.setId(rs.getInt("id"));
                    variant.setItemId(rs.getInt("item_id"));
                    variant.setVariantName(rs.getString("variant_name"));
                    variant.setSku(rs.getString("sku"));
                    variant.setCurrentStock(rs.getInt("current_stock"));
                    variant.setReorderLevel(rs.getInt("reorder_level"));
                    variants.add(variant);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving low stock variants", e);
        }
        return variants;
    }

    public void updateVariantReorderLevel(int variantId, int reorderLevel) {
        String sql = "UPDATE item_variant SET reorder_level = ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, reorderLevel);
            ps.setInt(2, variantId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error updating variant reorder level: {}", variantId, e);
        }
    }

    public void recalculateWeightedAverageCost(int itemId) {
        String sql = "UPDATE item i SET weighted_average_cost = (" +
                     "  SELECT COALESCE(SUM(ib.quantity * ib.purchase_rate) / NULLIF(SUM(ib.quantity), 0), i.purchase_rate) " +
                     "  FROM item_batch ib WHERE ib.item_id = i.id AND ib.quantity > 0 AND ib.tenant_id = i.tenant_id" +
                     ") WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Error recalculating WAC for item ID: {}", itemId, e);
        }
    }
}
