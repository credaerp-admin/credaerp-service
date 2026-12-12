package com.saitech.pos.dao;

import com.saitech.pos.model.ItemVariant;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

public class ItemVariantDAO {
    private static final Logger logger = LoggerFactory.getLogger(ItemVariantDAO.class);
    private final AuditDAO auditDAO = new AuditDAO();

    private static final String VARIANT_SELECT_FIELDS = "SELECT * FROM item_variant ";

    public List<ItemVariant> getVariantsByItem(int itemId) {
        List<ItemVariant> variants = new ArrayList<>();
        String sql = VARIANT_SELECT_FIELDS + "WHERE item_id = ? AND is_active = true AND tenant_id = ? ORDER BY id";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    variants.add(mapResultSetToVariant(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving variants for item: {}", itemId, e);
        }
        return variants;
    }

    public List<ItemVariant> findByItemId(int itemId) {
        return getVariantsByItem(itemId);
    }

    public List<ItemVariant> getVariantsByItemId(int itemId) {
        return getVariantsByItem(itemId);
    }

    public ItemVariant getVariantById(int id) {
        String sql = VARIANT_SELECT_FIELDS + "WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapResultSetToVariant(rs);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving variant by ID: {}", id, e);
        }
        return null;
    }

    public ItemVariant getVariantByBarcode(String barcode) {
        String sql = VARIANT_SELECT_FIELDS + "WHERE lower(btrim(barcode)) = lower(btrim(?)) AND is_active = true AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, barcode);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ItemVariant first = mapResultSetToVariant(rs);
                    if (rs.next()) {
                        logger.error("Ambiguous active variant barcode '{}' for tenant {}; refusing first-row resolution",
                                barcode, TenantContext.getCurrentTenantId());
                        return null;
                    }
                    return first;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving variant by barcode: {}", barcode, e);
        }
        return null;
    }

    public ItemVariant getVariantBySku(String sku) {
        String sql = VARIANT_SELECT_FIELDS + "WHERE lower(btrim(sku)) = lower(btrim(?)) AND is_active = true AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, sku);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    ItemVariant first = mapResultSetToVariant(rs);
                    if (rs.next()) {
                        logger.error("Ambiguous active variant SKU '{}' for tenant {}; refusing first-row resolution",
                                sku, TenantContext.getCurrentTenantId());
                        return null;
                    }
                    return first;
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving variant by SKU: {}", sku, e);
        }
        return null;
    }

    public boolean saveVariant(ItemVariant variant) {
        try (Connection conn = DatabaseUtil.getConnection()) {
            return saveVariant(conn, variant);
        } catch (SQLException e) {
            logger.error("Error connecting for saveVariant", e);
            return false;
        }
    }

    public boolean saveVariant(Connection conn, ItemVariant variant) {
        if (variant.getId() == null || variant.getId() == 0) {
            return insertVariant(conn, variant);
        } else {
            return updateVariant(conn, variant);
        }
    }

    private boolean insertVariant(Connection conn, ItemVariant variant) {
        String sql = "INSERT INTO item_variant (item_id, sku, color, size, variant_name, barcode, mrp, selling_rate, purchase_rate, current_stock, reorder_level, tenant_id, wholesale_rate) " +
                     "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        try (PreparedStatement ps = conn.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, variant.getItemId());
            ps.setString(2, variant.getSku());
            ps.setString(3, variant.getColor());
            ps.setString(4, variant.getSize());
            ps.setString(5, variant.getVariantName());
            ps.setString(6, variant.getBarcode());
            ps.setBigDecimal(7, variant.getMrp());
            ps.setBigDecimal(8, variant.getSellingRate());
            ps.setBigDecimal(9, variant.getPurchaseRate());
            ps.setInt(10, variant.getCurrentStock());
            ps.setInt(11, variant.getReorderLevel() != null ? variant.getReorderLevel() : 0);
            ps.setInt(12, TenantContext.getCurrentTenantId());
            ps.setBigDecimal(13, variant.getWholesaleRate());

            int affected = ps.executeUpdate();
            if (affected > 0) {
                try (ResultSet keys = ps.getGeneratedKeys()) {
                    if (keys.next()) {
                        variant.setId(keys.getInt(1));
                    }
                }
                auditDAO.log(conn, "item_variant", variant.getId(), "INSERT", "Created variant: " + variant.getVariantName());
                return true;
            }
        } catch (SQLException e) {
            logger.error("Error inserting variant: {}", variant.getVariantName(), e);
        }
        return false;
    }

    private boolean updateVariant(Connection conn, ItemVariant variant) {
        String sql = "UPDATE item_variant SET sku=?, color=?, size=?, variant_name=?, barcode=?, mrp=?, selling_rate=?, purchase_rate=?, current_stock=?, reorder_level=?, wholesale_rate=? " +
                     "WHERE id=? AND tenant_id=?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, variant.getSku());
            ps.setString(2, variant.getColor());
            ps.setString(3, variant.getSize());
            ps.setString(4, variant.getVariantName());
            ps.setString(5, variant.getBarcode());
            ps.setBigDecimal(6, variant.getMrp());
            ps.setBigDecimal(7, variant.getSellingRate());
            ps.setBigDecimal(8, variant.getPurchaseRate());
            ps.setInt(9, variant.getCurrentStock());
            ps.setInt(10, variant.getReorderLevel() != null ? variant.getReorderLevel() : 0);
            ps.setBigDecimal(11, variant.getWholesaleRate());
            ps.setInt(12, variant.getId());
            ps.setInt(13, TenantContext.getCurrentTenantId());

            boolean success = ps.executeUpdate() > 0;
            if (success) {
                auditDAO.log(conn, "item_variant", variant.getId(), "UPDATE", "Updated variant: " + variant.getVariantName());
            }
            return success;
        } catch (SQLException e) {
            logger.error("Error updating variant: {}", variant.getId(), e);
        }
        return false;
    }

    public boolean deleteVariant(int id) {
        String sql = "UPDATE item_variant SET is_active = false WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, id);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            boolean success = ps.executeUpdate() > 0;
            if (success) {
                auditDAO.log("item_variant", id, "DELETE", "Soft deleted variant with ID: " + id);
            }
            return success;
        } catch (SQLException e) {
            logger.error("Error deleting variant: {}", id, e);
        }
        return false;
    }

    public boolean updateStock(int variantId, int quantity, boolean isAddition) {
        String sql = "UPDATE item_variant SET current_stock = current_stock " + (isAddition ? "+" : "-") + " ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, quantity);
            ps.setInt(2, variantId);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error updating stock for variant ID: {}", variantId, e);
        }
        return false;
    }

    public record VariantOverview(
            String summary,
            java.math.BigDecimal minMrp,
            java.math.BigDecimal maxMrp,
            java.math.BigDecimal minSalePrice,
            java.math.BigDecimal maxSalePrice
    ) {}

    public java.util.Map<Integer, String> getVariantSummaryMap(List<Integer> itemIds) {
        java.util.Map<Integer, String> map = new java.util.HashMap<>();
        getVariantOverviewMap(itemIds).forEach((id, overview) -> map.put(id, overview.summary()));
        return map;
    }

    public java.util.Map<Integer, VariantOverview> getVariantOverviewMap(List<Integer> itemIds) {
        java.util.Map<Integer, VariantOverview> map = new java.util.HashMap<>();
        if (itemIds == null || itemIds.isEmpty()) {
            return map;
        }
        String sql = "SELECT item_id, COUNT(*) AS cnt, " +
                "STRING_AGG(" +
                "  COALESCE(NULLIF(variant_name, ''), NULLIF(CONCAT_WS(' / ', NULLIF(size, ''), NULLIF(color, '')), ''), sku) " +
                "  || ' (' || COALESCE(current_stock, 0) || ')' " +
                "  || CASE WHEN COALESCE(NULLIF(selling_rate, 0), mrp, 0) > 0 " +
                "          THEN ' ₹' || REGEXP_REPLACE(ROUND(COALESCE(NULLIF(selling_rate, 0), mrp), 2)::text, '\\.00$', '') " +
                "          ELSE '' END, " +
                "  ', ' ORDER BY id) AS labels, " +
                "MIN(NULLIF(mrp, 0)) AS min_mrp, " +
                "MAX(NULLIF(mrp, 0)) AS max_mrp, " +
                "MIN(NULLIF(COALESCE(NULLIF(selling_rate, 0), mrp), 0)) AS min_sale, " +
                "MAX(NULLIF(COALESCE(NULLIF(selling_rate, 0), mrp), 0)) AS max_sale " +
                "FROM item_variant " +
                "WHERE is_active = true AND tenant_id = ? AND item_id = ANY(?) " +
                "GROUP BY item_id";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setArray(2, conn.createArrayOf("integer", itemIds.toArray(new Integer[0])));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int itemId = rs.getInt("item_id");
                    int cnt = rs.getInt("cnt");
                    String labels = rs.getString("labels");
                    if (cnt > 0) {
                        String summary = cnt + (cnt == 1 ? " Variant" : " Variants")
                                + (labels != null && !labels.isBlank() ? ": " + labels : "");
                        map.put(itemId, new VariantOverview(
                                summary,
                                JdbcUtil.safeGetBigDecimal(rs, "min_mrp"),
                                JdbcUtil.safeGetBigDecimal(rs, "max_mrp"),
                                JdbcUtil.safeGetBigDecimal(rs, "min_sale"),
                                JdbcUtil.safeGetBigDecimal(rs, "max_sale")
                        ));
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading variant overview map", e);
        }
        return map;
    }

    private ItemVariant mapResultSetToVariant(ResultSet rs) throws SQLException {
        return ItemVariant.builder()
                .id(JdbcUtil.safeGetInt(rs, "id"))
                .itemId(JdbcUtil.safeGetInt(rs, "item_id"))
                .sku(JdbcUtil.safeGetString(rs, "sku"))
                .color(JdbcUtil.safeGetString(rs, "color"))
                .size(JdbcUtil.safeGetString(rs, "size"))
                .variantName(JdbcUtil.safeGetString(rs, "variant_name"))
                .barcode(JdbcUtil.safeGetString(rs, "barcode"))
                .mrp(JdbcUtil.safeGetBigDecimal(rs, "mrp"))
                .sellingRate(JdbcUtil.safeGetBigDecimal(rs, "selling_rate"))
                .purchaseRate(JdbcUtil.safeGetBigDecimal(rs, "purchase_rate"))
                .wholesaleRate(JdbcUtil.safeGetBigDecimal(rs, "wholesale_rate"))
                .currentStock(JdbcUtil.safeGetInt(rs, "current_stock"))
                .reorderLevel(JdbcUtil.safeGetInt(rs, "reorder_level"))
                .active(rs.getBoolean("is_active"))
                .tenantId(JdbcUtil.safeGetInt(rs, "tenant_id"))
                .createdAt(rs.getTimestamp("created_at") != null ? rs.getTimestamp("created_at").toLocalDateTime() : null)
                .build();
    }
}
