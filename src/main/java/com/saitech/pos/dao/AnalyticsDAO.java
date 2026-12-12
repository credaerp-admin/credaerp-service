package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class AnalyticsDAO {
    private static final Logger logger = LoggerFactory.getLogger(AnalyticsDAO.class);

    public List<Map<String, Object>> getFastMovingItems(int days, int limit) {
        List<Map<String, Object>> items = new ArrayList<>();
        int effectiveDays = positiveOrDefault(days, 30);
        int effectiveLimit = positiveOrDefault(limit, 10);
        String sql = "SELECT display_name, SUM(net_pieces) as total_qty, COUNT(DISTINCT invoice_id) as order_frequency " +
                     "FROM (" +
                     "    SELECT i.name || COALESCE(' - ' || iv.variant_name, '') as display_name, (si.quantity * COALESCE(i.ratio, 1) + COALESCE(si.loose_quantity, 0)) as net_pieces, sinv.id as invoice_id " +
                     "    FROM sales_item si " +
                     "    JOIN item i ON si.item_id = i.id " +
                     "    LEFT JOIN item_variant iv ON si.variant_id = iv.id AND iv.tenant_id = si.tenant_id " +
                     "    JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "    WHERE sinv.invoice_date >= (CURRENT_DATE - ((? - 1) * INTERVAL '1 day')) " +
                     "    AND i.tenant_id = ? AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "    UNION ALL " +
                     "    SELECT i.name || COALESCE(' - ' || iv.variant_name, '') as display_name, -(sri.quantity * COALESCE(i.ratio, 1) + COALESCE(sri.loose_quantity, 0)) as net_pieces, sr.id as invoice_id " +
                     "    FROM sales_return_item sri " +
                     "    JOIN item i ON sri.item_id = i.id " +
                     "    LEFT JOIN item_variant iv ON sri.variant_id = iv.id AND iv.tenant_id = sri.tenant_id " +
                     "    JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                     "    WHERE sr.return_date >= (CURRENT_DATE - ((? - 1) * INTERVAL '1 day')) " +
                     "    AND i.tenant_id = ? AND sri.tenant_id = ? " +
                     ") net_sales " +
                     "GROUP BY display_name " +
                     "ORDER BY total_qty DESC LIMIT ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, effectiveDays);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setInt(5, effectiveDays);
            ps.setInt(6, tenantId);
            ps.setInt(7, tenantId);
            ps.setInt(8, effectiveLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("name", JdbcUtil.safeGetString(rs, "display_name"));
                    map.put("qty", JdbcUtil.safeGetBigDecimal(rs, "total_qty"));
                    map.put("frequency", JdbcUtil.safeGetInt(rs, "order_frequency"));
                    items.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving fast moving items", e);
        }
        return items;
    }

    public List<Map<String, Object>> getSlowMovingItems(int days, int limit) {
        List<Map<String, Object>> items = new ArrayList<>();
        int effectiveDays = positiveOrDefault(days, 30);
        int effectiveLimit = positiveOrDefault(limit, 10);
        String sql = "SELECT display_name, SUM(net_pieces) as total_qty " +
                     "FROM (" +
                     "    SELECT i.name || COALESCE(' - ' || iv.variant_name, '') as display_name, (si.quantity * COALESCE(i.ratio, 1) + COALESCE(si.loose_quantity, 0)) as net_pieces " +
                     "    FROM sales_item si " +
                     "    JOIN item i ON si.item_id = i.id " +
                     "    LEFT JOIN item_variant iv ON si.variant_id = iv.id AND iv.tenant_id = si.tenant_id " +
                     "    JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "    WHERE sinv.invoice_date >= (CURRENT_DATE - ((? - 1) * INTERVAL '1 day')) " +
                     "    AND i.tenant_id = ? AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "    UNION ALL " +
                     "    SELECT i.name || COALESCE(' - ' || iv.variant_name, '') as display_name, -(sri.quantity * COALESCE(i.ratio, 1) + COALESCE(sri.loose_quantity, 0)) as net_pieces " +
                     "    FROM sales_return_item sri " +
                     "    JOIN item i ON sri.item_id = i.id " +
                     "    LEFT JOIN item_variant iv ON sri.variant_id = iv.id AND iv.tenant_id = sri.tenant_id " +
                     "    JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                     "    WHERE sr.return_date >= (CURRENT_DATE - ((? - 1) * INTERVAL '1 day')) " +
                     "    AND i.tenant_id = ? AND sri.tenant_id = ? " +
                     ") net_sales " +
                     "GROUP BY display_name " +
                     "ORDER BY total_qty ASC LIMIT ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, effectiveDays);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setInt(5, effectiveDays);
            ps.setInt(6, tenantId);
            ps.setInt(7, tenantId);
            ps.setInt(8, effectiveLimit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("name", rs.getString("display_name"));
                    map.put("total_qty", rs.getBigDecimal("total_qty"));
                    map.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    items.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving slow moving items", e);
        }
        return items;
    }

    public Map<String, BigDecimal> getCategoryWiseSales(int days) {
        Map<String, BigDecimal> stats = new HashMap<>();
        int effectiveDays = positiveOrDefault(days, 30);
        String sql = "SELECT category, SUM(net_amount) as total_sale, SUM(taxable_value) as total_taxable, SUM(tax_amount) as total_tax " +
                     "FROM (" +
                    "    SELECT c.name as category, sitem.taxable_value, sitem.tax_amount, sitem.net_amount " +
                    "    FROM sales_invoice si " +
                    "    JOIN sales_item sitem ON si.id = sitem.sales_id " +
                    "    JOIN item i ON sitem.item_id = i.id " +
                    "    JOIN category c ON i.category_id = c.id " +
                    "    WHERE si.invoice_date >= (CURRENT_DATE - (? * INTERVAL '1 day')) " +
                    "    AND si.tenant_id = ? AND i.tenant_id = ? AND c.tenant_id = ? AND sitem.tenant_id = ? " +
                    "    AND (si.status IS NULL OR si.status != 'Cancelled') " +
                    "    UNION ALL " +
                    "    SELECT c.name as category, -sri.taxable_value, -sri.tax_amount, -sri.net_amount " +
                    "    FROM sales_return sr " +
                    "    JOIN sales_return_item sri ON sr.id = sri.return_id " +
                    "    JOIN item i ON sri.item_id = i.id " +
                    "    JOIN category c ON i.category_id = c.id " +
                    "    WHERE sr.return_date >= (CURRENT_DATE - (? * INTERVAL '1 day')) " +
                    "    AND sr.tenant_id = ? AND i.tenant_id = ? AND c.tenant_id = ? AND sri.tenant_id = ? " +
                    ") net_revenue " +
                    "GROUP BY category";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, effectiveDays);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setInt(5, tenantId);
            ps.setInt(6, effectiveDays);
            ps.setInt(7, tenantId);
            ps.setInt(8, tenantId);
            ps.setInt(9, tenantId);
            ps.setInt(10, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String category = JdbcUtil.safeGetString(rs, "category");
                    BigDecimal sale = JdbcUtil.safeGetBigDecimal(rs, "total_sale");
                    stats.put(category, sale);
                    // For the summary header, we need to provide the aggregates in a way the controller can find them.
                    // However, getCategoryWiseSales returns Map<String, BigDecimal> where key is category name.
                    // This specific method is used for the pie chart and summary.
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving category wise sales", e);
        }
        return stats;
    }

    public Map<Integer, BigDecimal> getAverageDailySales(int days) {
        Map<Integer, BigDecimal> adsMap = new HashMap<>();
        int effectiveDays = positiveOrDefault(days, 30);
        String sql = "SELECT item_id, (SUM(net_pieces)::numeric / COALESCE(MAX(ratio), 1)) / ? as ads " +
                     "FROM (" +
                     "    SELECT si.item_id, (si.quantity * COALESCE(i.ratio, 1) + COALESCE(si.loose_quantity, 0)) as net_pieces, i.ratio " +
                     "    FROM sales_item si " +
                     "    JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "    JOIN item i ON si.item_id = i.id " +
                     "    WHERE sinv.invoice_date >= (CURRENT_DATE - ((? - 1) * INTERVAL '1 day')) " +
                     "    AND sinv.tenant_id = ? AND si.tenant_id = ? " +
                     "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "    UNION ALL " +
                     "    SELECT sri.item_id, -(sri.quantity * COALESCE(i.ratio, 1) + COALESCE(sri.loose_quantity, 0)) as net_pieces " +
                     "    FROM sales_return_item sri " +
                     "    JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                     "    JOIN item i ON sri.item_id = i.id " +
                     "    WHERE sr.return_date >= (CURRENT_DATE - ((? - 1) * INTERVAL '1 day')) " +
                     "    AND sr.tenant_id = ? AND sri.tenant_id = ? " +
                     ") net_sales " +
                     "GROUP BY item_id";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setBigDecimal(1, BigDecimal.valueOf(effectiveDays));
            ps.setInt(2, effectiveDays);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setInt(5, effectiveDays);
            ps.setInt(6, tenantId);
            ps.setInt(7, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    adsMap.put(JdbcUtil.safeGetInt(rs, "item_id"), JdbcUtil.safeGetBigDecimal(rs, "ads"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error calculating ADS", e);
        }
        return adsMap;
    }

    /**
     * High-Performance: Returns inventory intelligence from the cached 'item_analytics' table.
     * This avoids expensive on-the-fly subqueries for every Dashboard refresh.
     */
    public List<Map<String, Object>> getInventoryIntelligence() {
        List<Map<String, Object>> data = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        
        String sql = "SELECT i.id, i.name, COALESCE(i.current_stock, 0)::numeric as current_stock, " +
                     "COALESCE(i.reorder_level, 0)::numeric as reorder_level, " +
                     "ia.average_daily_sales as ads, ia.days_of_cover as doc, ia.inventory_risk as risk, ia.suggested_reorder as suggestion " +
                     "FROM item i " +
                     "LEFT JOIN item_analytics ia ON i.id = ia.item_id AND ia.tenant_id = i.tenant_id " +
                     "WHERE i.is_active = true AND i.tenant_id = ? " +
                     "ORDER BY CASE ia.inventory_risk " +
                     "  WHEN 'Out of Stock' THEN 0 WHEN 'CRITICAL' THEN 1 WHEN 'High' THEN 2 " +
                     "  WHEN 'Medium' THEN 3 WHEN 'No Movement' THEN 4 ELSE 5 END, i.name";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal stock = JdbcUtil.safeGetBigDecimal(rs, "current_stock");
                    BigDecimal ads = JdbcUtil.safeGetBigDecimal(rs, "ads");
                    BigDecimal reorderLevel = JdbcUtil.safeGetBigDecimal(rs, "reorder_level");
                    BigDecimal doc = ads.compareTo(BigDecimal.ZERO) > 0
                            ? stock.divide(ads, 1, RoundingMode.HALF_UP)
                            : new BigDecimal("999");
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", JdbcUtil.safeGetInt(rs, "id"));
                    map.put("name", JdbcUtil.safeGetString(rs, "name"));
                    map.put("stock", stock);
                    map.put("ads", ads);
                    map.put("reorder_level", reorderLevel);
                    map.put("doc", doc);
                    map.put("risk", classifyInventoryRisk(stock, ads, reorderLevel, doc));
                    map.put("suggestion", calculateSuggestedReorder(stock, ads, reorderLevel));
                    data.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving cached inventory intelligence", e);
        }
        return data;
    }

    public InventoryIntelligencePage getInventoryIntelligencePage(String query, int offset, int limit) {
        String trimmedQuery = query != null ? query.trim() : "";
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean cacheAvailable = hasInventoryAnalyticsCache(conn);
            List<Map<String, Object>> data = cacheAvailable
                    ? getInventoryIntelligencePage(conn, trimmedQuery, offset, limit)
                    : getInventoryIntelligenceColdPage(conn, trimmedQuery, offset, limit);
            int totalCount = cacheAvailable
                    ? getInventoryIntelligenceCount(conn, trimmedQuery)
                    : getInventoryIntelligenceColdCount(conn, trimmedQuery);
            return new InventoryIntelligencePage(data, totalCount);
        } catch (SQLException e) {
            logger.error("Error retrieving inventory intelligence page", e);
            return new InventoryIntelligencePage(new ArrayList<>(), 0);
        }
    }

    public int getInventoryIntelligenceCount(String query) {
        String trimmedQuery = query != null ? query.trim() : "";
        try (Connection conn = DatabaseUtil.getConnection()) {
            if (hasInventoryAnalyticsCache(conn)) {
                return getInventoryIntelligenceCount(conn, trimmedQuery);
            }
            return getInventoryIntelligenceColdCount(conn, trimmedQuery);
        } catch (SQLException e) {
            logger.error("Error counting inventory intelligence rows", e);
            return 0;
        }
    }

    private int getInventoryIntelligenceCount(Connection conn, String trimmedQuery) {
        InventoryIntelligenceSearchMode searchMode = resolveInventoryIntelligenceSearchMode(trimmedQuery);
        if (searchMode == InventoryIntelligenceSearchMode.NONE) {
            return countActiveItems(conn);
        }
        if (searchMode == InventoryIntelligenceSearchMode.NAME) {
            return countActiveItemsByName(conn, trimmedQuery);
        }
        String riskExpr = inventoryIntelligenceRiskExpression("base");
        StringBuilder sql = new StringBuilder(inventoryIntelligenceBaseCte(searchMode));
        sql.append("SELECT COUNT(*) FROM base WHERE 1=1 ");
        if (searchMode == InventoryIntelligenceSearchMode.RISK) {
            sql.append("AND ").append(riskExpr).append(" ILIKE ?");
        }

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = bindInventoryIntelligenceBase(ps, trimmedQuery, searchMode);
            bindInventoryIntelligenceOuterSearch(ps, index, trimmedQuery, searchMode);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting inventory intelligence rows", e);
        }
        return 0;
    }

    public InventoryIntelligenceSummary getInventoryIntelligenceSummary() {
        try (Connection conn = DatabaseUtil.getConnection()) {
            if (hasInventoryAnalyticsCache(conn)) {
                return getInventoryIntelligenceSummary(conn);
            }
            return getInventoryIntelligenceColdSummary(conn);
        } catch (SQLException e) {
            logger.error("Error retrieving inventory intelligence summary", e);
            return new InventoryIntelligenceSummary(0, 0);
        }
    }

    private InventoryIntelligenceSummary getInventoryIntelligenceSummary(Connection conn) {
        String riskExpr = inventoryIntelligenceRiskExpression("base");
        String suggestionExpr = inventoryIntelligenceSuggestionExpression("base");
        StringBuilder sql = new StringBuilder(inventoryIntelligenceBaseCte(InventoryIntelligenceSearchMode.NONE));
        sql.append("SELECT ");
        sql.append("COUNT(*) FILTER (WHERE ").append(riskExpr).append(" IN ('Out of Stock', 'CRITICAL', 'High')) AS risk_count, ");
        sql.append("COUNT(*) FILTER (WHERE ").append(suggestionExpr).append(" > 0) AS reorder_count ");
        sql.append("FROM base");

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new InventoryIntelligenceSummary(rs.getInt("risk_count"), rs.getInt("reorder_count"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving inventory intelligence summary", e);
        }
        return new InventoryIntelligenceSummary(0, 0);
    }

    private List<Map<String, Object>> getInventoryIntelligencePage(Connection conn, String trimmedQuery, int offset, int limit) {
        List<Map<String, Object>> data = new ArrayList<>();
        InventoryIntelligenceSearchMode searchMode = resolveInventoryIntelligenceSearchMode(trimmedQuery);
        String riskExpr = inventoryIntelligenceRiskExpression("base");
        String suggestionExpr = inventoryIntelligenceSuggestionExpression("base");

        StringBuilder sql = new StringBuilder(inventoryIntelligenceBaseCte(searchMode));
        sql.append("SELECT base.id, base.name, base.ratio, base.net_content, base.current_stock, ");
        sql.append("base.stock, base.reorder_level, base.ads, base.doc, ");
        sql.append(riskExpr).append(" AS risk, ");
        sql.append(suggestionExpr).append(" AS suggestion ");
        sql.append("FROM base WHERE 1=1 ");
        if (searchMode == InventoryIntelligenceSearchMode.RISK) {
            sql.append("AND ").append(riskExpr).append(" ILIKE ? ");
        }
        sql.append("ORDER BY CASE ").append(riskExpr);
        sql.append(" WHEN 'Out of Stock' THEN 0 WHEN 'CRITICAL' THEN 1 WHEN 'High' THEN 2 ");
        sql.append(" WHEN 'Medium' THEN 3 WHEN 'No Movement' THEN 4 ELSE 5 END, base.name ");
        sql.append("LIMIT ? OFFSET ?");

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = bindInventoryIntelligenceBase(ps, trimmedQuery, searchMode);
            index = bindInventoryIntelligenceOuterSearch(ps, index, trimmedQuery, searchMode);
            ps.setInt(index++, positiveOrDefault(limit, 100));
            ps.setInt(index, Math.max(offset, 0));

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    data.add(mapInventoryIntelligenceRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving inventory intelligence page", e);
        }
        return data;
    }

    private List<Map<String, Object>> getInventoryIntelligenceColdPage(Connection conn, String trimmedQuery, int offset, int limit) {
        List<Map<String, Object>> data = new ArrayList<>();
        InventoryIntelligenceSearchMode searchMode = resolveInventoryIntelligenceSearchMode(trimmedQuery);
        String riskExpr = inventoryIntelligenceColdRiskExpression("i");
        String riskSortExpr = inventoryIntelligenceColdRiskSortExpression("i");

        StringBuilder sql = new StringBuilder(
                "WITH combined_stock AS (" +
                "    SELECT i.id, i.name, i.net_content, i.pack_size, i.current_stock, i.reorder_level, i.is_active, i.tenant_id, i.ratio " +
                "    FROM item i WHERE NOT EXISTS (SELECT 1 FROM item_variant iv WHERE iv.item_id = i.id) " +
                "    UNION ALL " +
                "    SELECT i.id, i.name || ' [' || iv.variant_name || ']' as name, i.net_content, i.pack_size, iv.current_stock, iv.reorder_level, iv.is_active, iv.tenant_id, i.ratio " +
                "    FROM item_variant iv JOIN item i ON iv.item_id = i.id" +
                ") " +
                "SELECT i.id, i.name, i.net_content, COALESCE(i.ratio, 1) as ratio, COALESCE(i.current_stock, 0) as current_stock, " +
                " COALESCE(i.current_stock, 0)::numeric AS stock, " +
                "COALESCE(i.reorder_level, 0)::numeric AS reorder_level, " +
                "0::numeric AS ads, 999::numeric AS doc, " +
                riskExpr + " AS risk, " +
                "GREATEST(COALESCE(i.reorder_level, 0)::numeric - COALESCE(i.current_stock, 0)::numeric, 0) AS suggestion " +
                "FROM combined_stock i WHERE i.is_active = true AND i.tenant_id = ? ");
        if (searchMode == InventoryIntelligenceSearchMode.NAME) {
            sql.append("AND LOWER(i.name) LIKE ? ");
        } else if (searchMode == InventoryIntelligenceSearchMode.RISK) {
            sql.append("AND ").append(riskExpr).append(" ILIKE ? ");
        }
        sql.append("ORDER BY ").append(riskSortExpr).append(", i.name LIMIT ? OFFSET ?");

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = 1;
            ps.setInt(index++, TenantContext.getCurrentTenantId());
            if (searchMode == InventoryIntelligenceSearchMode.NAME) {
                ps.setString(index++, "%" + trimmedQuery.toLowerCase() + "%");
            } else if (searchMode == InventoryIntelligenceSearchMode.RISK) {
                ps.setString(index++, "%" + trimmedQuery + "%");
            }
            ps.setInt(index++, positiveOrDefault(limit, 100));
            ps.setInt(index, Math.max(offset, 0));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    data.add(mapInventoryIntelligenceRow(rs));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving cold-cache inventory intelligence page", e);
        }
        return data;
    }

    private int getInventoryIntelligenceColdCount(Connection conn, String trimmedQuery) {
        InventoryIntelligenceSearchMode searchMode = resolveInventoryIntelligenceSearchMode(trimmedQuery);
        String riskExpr = inventoryIntelligenceColdRiskExpression("i");

        StringBuilder sql = new StringBuilder(
                "WITH combined_stock AS (" +
                "    SELECT i.id, i.name, i.net_content, i.current_stock, i.reorder_level, i.is_active, i.tenant_id, i.ratio " +
                "    FROM item i WHERE NOT EXISTS (SELECT 1 FROM item_variant iv WHERE iv.item_id = i.id) " +
                "    UNION ALL " +
                "    SELECT i.id, i.name || ' [' || iv.variant_name || ']' as name, i.net_content, iv.current_stock, iv.reorder_level, iv.is_active, iv.tenant_id, i.ratio " +
                "    FROM item_variant iv JOIN item i ON iv.item_id = i.id" +
                ") " +
                "SELECT COUNT(*) FROM combined_stock i WHERE i.is_active = true AND i.tenant_id = ? ");
        
        if (searchMode == InventoryIntelligenceSearchMode.NAME) {
            sql.append("AND LOWER(i.name) LIKE ? ");
        } else if (searchMode == InventoryIntelligenceSearchMode.RISK) {
            sql.append("AND ").append(riskExpr).append(" ILIKE ? ");
        }

        try (PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int index = 1;
            ps.setInt(index++, TenantContext.getCurrentTenantId());
            if (searchMode == InventoryIntelligenceSearchMode.NAME) {
                ps.setString(index++, "%" + trimmedQuery.toLowerCase() + "%");
            } else if (searchMode == InventoryIntelligenceSearchMode.RISK) {
                ps.setString(index++, "%" + trimmedQuery + "%");
            }
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting cold-cache inventory intelligence rows", e);
        }
        return 0;
    }

    private InventoryIntelligenceSummary getInventoryIntelligenceColdSummary(Connection conn) {
        String sql = "WITH combined_stock AS (" +
                "    SELECT i.id, i.net_content, i.pack_size, i.current_stock, i.reorder_level, i.is_active, i.tenant_id, i.ratio " +
                "    FROM item i WHERE NOT EXISTS (SELECT 1 FROM item_variant iv WHERE iv.item_id = i.id) " +
                "    UNION ALL " +
                "    SELECT iv.id, i.net_content, i.pack_size, iv.current_stock, iv.reorder_level, iv.is_active, iv.tenant_id, i.ratio " +
                "    FROM item_variant iv JOIN item i ON iv.item_id = i.id" +
                ") " +
                "SELECT " +
                "COUNT(*) FILTER (WHERE COALESCE(i.current_stock, 0)::numeric <= 0 " +
                "    OR (COALESCE(i.current_stock, 0)::numeric <= COALESCE(i.reorder_level, 0)::numeric AND COALESCE(i.reorder_level, 0) > 0)) AS risk_count, " +
                "COUNT(*) FILTER (WHERE COALESCE(i.current_stock, 0)::numeric <= COALESCE(i.reorder_level, 0)::numeric AND COALESCE(i.reorder_level, 0) > 0) AS reorder_count " +
                "FROM combined_stock i WHERE i.is_active = true AND i.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return new InventoryIntelligenceSummary(rs.getInt("risk_count"), rs.getInt("reorder_count"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving cold-cache inventory intelligence summary", e);
        }
        return new InventoryIntelligenceSummary(0, 0);
    }

    private boolean hasInventoryAnalyticsCache(Connection conn) throws SQLException {
        String sql = "SELECT 1 FROM item_analytics WHERE tenant_id = ? LIMIT 1";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    private int countActiveItems(Connection conn) {
        String sql = "SELECT COUNT(*) FROM item WHERE is_active = true AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting active items", e);
        }
        return 0;
    }

    private int countActiveItemsByName(Connection conn, String trimmedQuery) {
        String sql = "SELECT COUNT(*) FROM item WHERE is_active = true AND tenant_id = ? AND LOWER(name) LIKE ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            ps.setString(2, "%" + trimmedQuery.toLowerCase() + "%");
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            logger.error("Error counting active items by name", e);
        }
        return 0;
    }

    private Map<String, Object> mapInventoryIntelligenceRow(ResultSet rs) throws SQLException {
        Map<String, Object> map = new HashMap<>();
        map.put("id", JdbcUtil.safeGetInt(rs, "id"));
        map.put("name", JdbcUtil.safeGetString(rs, "name"));
        map.put("stock", JdbcUtil.safeGetBigDecimal(rs, "stock"));
        map.put("ads", JdbcUtil.safeGetBigDecimal(rs, "ads"));
        map.put("reorder_level", JdbcUtil.safeGetBigDecimal(rs, "reorder_level"));
        map.put("doc", JdbcUtil.safeGetBigDecimal(rs, "doc"));
        map.put("risk", JdbcUtil.safeGetString(rs, "risk"));
        map.put("suggestion", JdbcUtil.safeGetBigDecimal(rs, "suggestion"));
        
        // UI support fields
        map.put("ratio", JdbcUtil.safeGetBigDecimal(rs, "ratio"));
        map.put("net_content", JdbcUtil.safeGetString(rs, "net_content"));
        map.put("current_stock", JdbcUtil.safeGetInt(rs, "current_stock"));
        return map;
    }

    private String inventoryIntelligenceBaseCte(InventoryIntelligenceSearchMode searchMode) {
        StringBuilder sql = new StringBuilder("WITH base AS (");
        sql.append(" SELECT i.id, i.name, i.net_content, COALESCE(i.ratio, 1) as ratio, COALESCE(i.current_stock, 0) as current_stock, ");
        sql.append("        COALESCE(i.current_stock, 0)::numeric AS stock, ");
        sql.append("        COALESCE(i.reorder_level, 0)::numeric AS reorder_level, ");
        sql.append("        COALESCE(ia.average_daily_sales, 0)::numeric AS ads, ");
        sql.append("        CASE WHEN COALESCE(ia.average_daily_sales, 0) > 0 ");
        sql.append("             THEN ROUND((COALESCE(i.current_stock, 0)::numeric / ia.average_daily_sales), 1) ");
        sql.append("             ELSE 999::numeric END AS doc ");
        sql.append(" FROM item i ");
        sql.append(" LEFT JOIN item_analytics ia ON i.id = ia.item_id AND ia.tenant_id = i.tenant_id ");
        sql.append(" WHERE i.is_active = true AND i.tenant_id = ? ");
        if (searchMode == InventoryIntelligenceSearchMode.NAME) {
            sql.append(" AND LOWER(i.name) LIKE ? ");
        }
        sql.append(")");
        return sql.toString();
    }

    private String inventoryIntelligenceRiskExpression(String alias) {
        return "CASE " +
                "WHEN " + alias + ".stock <= 0 THEN 'Out of Stock' " +
                "WHEN " + alias + ".ads <= 0 THEN CASE WHEN " + alias + ".stock <= " + alias + ".reorder_level AND " + alias + ".reorder_level > 0 THEN 'High' ELSE 'No Movement' END " +
                "WHEN " + alias + ".doc < 3 THEN 'CRITICAL' " +
                "WHEN " + alias + ".stock <= " + alias + ".reorder_level OR " + alias + ".doc < 7 THEN 'High' " +
                "WHEN " + alias + ".doc < 15 THEN 'Medium' " +
                "ELSE 'Low' END";
    }

    private String inventoryIntelligenceSuggestionExpression(String alias) {
        return "GREATEST(GREATEST(CASE WHEN " + alias + ".ads > 0 THEN CEIL(" + alias + ".ads * 21) ELSE 0 END, " +
                alias + ".reorder_level) - " + alias + ".stock, 0)";
    }

    private String inventoryIntelligenceColdRiskExpression(String alias) {
        return "CASE " +
                "WHEN COALESCE(" + alias + ".stock, 0) <= 0 THEN 'Out of Stock' " +
                "WHEN COALESCE(" + alias + ".stock, 0) <= COALESCE(" + alias + ".reorder_level, 0) " +
                "     AND COALESCE(" + alias + ".reorder_level, 0) > 0 THEN 'High' " +
                "ELSE 'No Movement' END";
    }

    private String inventoryIntelligenceColdRiskSortExpression(String alias) {
        return "CASE " +
                "WHEN COALESCE(" + alias + ".stock, 0) <= 0 THEN 0 " +
                "WHEN COALESCE(" + alias + ".stock, 0) <= COALESCE(" + alias + ".reorder_level, 0) " +
                "     AND COALESCE(" + alias + ".reorder_level, 0) > 0 THEN 2 " +
                "ELSE 4 END";
    }

    private String inventoryIntelligenceColdSuggestionExpression(String alias) {
        return "GREATEST(COALESCE(" + alias + ".reorder_level, 0)::numeric - COALESCE(" + alias + ".stock, 0)::numeric, 0)";
    }

    private int bindInventoryIntelligenceBase(PreparedStatement ps, String trimmedQuery, InventoryIntelligenceSearchMode searchMode) throws SQLException {
        int index = 1;
        ps.setInt(index++, TenantContext.getCurrentTenantId());
        if (searchMode == InventoryIntelligenceSearchMode.NAME) {
            String q = "%" + trimmedQuery.toLowerCase() + "%";
            ps.setString(index++, q);
        }
        return index;
    }

    private int bindInventoryIntelligenceOuterSearch(PreparedStatement ps, int index, String trimmedQuery,
            InventoryIntelligenceSearchMode searchMode) throws SQLException {
        if (searchMode == InventoryIntelligenceSearchMode.RISK) {
            ps.setString(index++, "%" + trimmedQuery + "%");
        }
        return index;
    }

    private InventoryIntelligenceSearchMode resolveInventoryIntelligenceSearchMode(String trimmedQuery) {
        if (trimmedQuery == null || trimmedQuery.isBlank()) {
            return InventoryIntelligenceSearchMode.NONE;
        }

        String normalized = trimmedQuery.toLowerCase();
        if ("out of stock".contains(normalized) || "critical".contains(normalized) || "high".contains(normalized)
                || "medium".contains(normalized) || "low".contains(normalized) || "movement".contains(normalized)
                || "stock".contains(normalized)) {
            return InventoryIntelligenceSearchMode.RISK;
        }
        return InventoryIntelligenceSearchMode.NAME;
    }

    private enum InventoryIntelligenceSearchMode {
        NONE,
        NAME,
        RISK
    }

    /**
     * Refreshes the analytics cache by pre-calculating metrics for all active items.
     * Recommended to run once daily or on app startup.
     */
    public boolean refreshAnalyticsCache() {
        int tenantId = TenantContext.getCurrentTenantId();
        // Note: The logic for risk and suggestion is complex for SQL-only efficiently.
        // We will fetch and update in Java for precision, or use a multi-stage SQL.
        // For now, let's do a robust Java-based refresh since it's a background task.
        
        List<Map<String, Object>> freshMetrics = calculateLiveAnalytics(); // Internal private method
        
        String upsertSql = "INSERT INTO item_analytics (item_id, tenant_id, average_daily_sales, days_of_cover, inventory_risk, suggested_reorder, last_updated) " +
                           "VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP) " +
                           "ON CONFLICT (item_id) DO UPDATE SET " +
                           "average_daily_sales = EXCLUDED.average_daily_sales, " +
                           "days_of_cover = EXCLUDED.days_of_cover, " +
                           "inventory_risk = EXCLUDED.inventory_risk, " +
                           "suggested_reorder = EXCLUDED.suggested_reorder, " +
                           "last_updated = EXCLUDED.last_updated";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(upsertSql)) {
            conn.setAutoCommit(false);
            for (Map<String, Object> m : freshMetrics) {
                ps.setInt(1, (Integer) m.get("id"));
                ps.setInt(2, tenantId);
                ps.setBigDecimal(3, (BigDecimal) m.get("ads"));
                ps.setBigDecimal(4, (BigDecimal) m.get("doc"));
                ps.setString(5, (String) m.get("risk"));
                ps.setBigDecimal(6, (BigDecimal) m.get("suggestion"));
                ps.addBatch();
            }
            ps.executeBatch();
            conn.commit();
            return true;
        } catch (SQLException e) {
            logger.error("Error refreshing analytics cache", e);
            return false;
        }
    }

    private List<Map<String, Object>> calculateLiveAnalytics() {
        List<Map<String, Object>> data = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT i.id, i.name, i.net_content, COALESCE(i.current_stock, 0) as current_stock, COALESCE(i.reorder_level, 0) as reorder_level, " +
                     "COALESCE(s.ads_net_qty, 0) as ads_net_qty, " +
                     "COALESCE(i.current_stock, 0)::numeric as stock_net_qty, " +
                     "COALESCE(i.reorder_level, 0)::numeric as reorder_level_net_qty " +
                     "FROM item i " +
                     "LEFT JOIN (" +
                     "    SELECT item_id, GREATEST(SUM(net_qty) / 90.0, 0) as ads_net_qty " +
                     "    FROM (" +
                     "        SELECT si.item_id, (((COALESCE(si.quantity, 0) + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, i.ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric as net_qty " +
                     "        FROM sales_item si " +
                     "        JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                     "        JOIN item i ON si.item_id = i.id AND i.tenant_id = si.tenant_id " +
                     "        WHERE sinv.invoice_date >= (CURRENT_DATE - INTERVAL '89 days') " +
                     "        AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                     "        AND i.tenant_id = ? AND si.tenant_id = ? AND sinv.tenant_id = ? " +
                     "        UNION ALL " +
                     "        SELECT sri.item_id, -((((COALESCE(sri.quantity, 0) + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, i.ratio, 1)) + COALESCE(sri.loose_quantity, 0))::numeric) as net_qty " +
                     "        FROM sales_return_item sri " +
                     "        JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                     "        LEFT JOIN sales_item si ON si.id = sri.sales_item_id AND si.tenant_id = sri.tenant_id " +
                     "        JOIN item i ON sri.item_id = i.id AND i.tenant_id = sri.tenant_id " +
                     "        WHERE sr.return_date >= (CURRENT_DATE - INTERVAL '89 days') AND sri.tenant_id = ? " +
                     "    ) combined " +
                     "    GROUP BY item_id" +
                     ") s ON i.id = s.item_id " +
                     "WHERE i.is_active = true AND i.tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, tenantId);
            ps.setInt(3, tenantId);
            ps.setInt(4, tenantId);
            ps.setInt(5, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    BigDecimal stock = JdbcUtil.safeGetBigDecimal(rs, "stock_net_qty");
                    BigDecimal ads = JdbcUtil.safeGetBigDecimal(rs, "ads_net_qty");
                    BigDecimal reorderLevel = JdbcUtil.safeGetBigDecimal(rs, "reorder_level_net_qty");

                    BigDecimal doc = ads.compareTo(BigDecimal.ZERO) > 0 ? 
                                     stock.divide(ads, 1, RoundingMode.HALF_UP) : BigDecimal.valueOf(999);
                
                    Map<String, Object> map = new HashMap<>();
                    map.put("id", JdbcUtil.safeGetInt(rs, "id"));
                    map.put("ads", ads);
                    map.put("doc", doc);
                    map.put("risk", classifyInventoryRisk(stock, ads, reorderLevel, doc));
                    map.put("suggestion", calculateSuggestedReorder(stock, ads, reorderLevel));
                    data.add(map);
                }
            }
        } catch (SQLException e) { logger.error("Calculation error", e); }
        return data;
    }

    /**
     * Replicates the complex multiplier logic from Item model for background analytics.
     */
    private BigDecimal calculateMultiplier(BigDecimal ratio, String netContent) {
        BigDecimal baseRatio = ratio != null && ratio.compareTo(BigDecimal.ZERO) > 0 ? ratio : BigDecimal.ONE;
        if (netContent == null || netContent.isBlank()) return baseRatio;

        String upperContent = netContent.toUpperCase(java.util.Locale.ENGLISH);
        if (upperContent.contains("ML") || upperContent.contains(" L") || 
            upperContent.contains("GM") || upperContent.contains("KG")) return baseRatio;

        // Try to match formats like "1x15 TABS" or "10 * 15"
        java.util.regex.Matcher m1 = java.util.regex.Pattern.compile("(?:\\d+\\s*[xX*]\\s*)(\\d+(?:\\.\\d+)?)").matcher(upperContent);
        if (m1.find()) {
            try { return baseRatio.multiply(new BigDecimal(m1.group(1))); } catch (Exception e) {}
        }

        // Try to match formats like "15 TABS"
        java.util.regex.Matcher m2 = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)\\s*(TAB|CAP|PC|PILL|SUPP|VAG)").matcher(upperContent);
        if (m2.find()) {
            try { return baseRatio.multiply(new BigDecimal(m2.group(1))); } catch (Exception e) {}
        }

        // Fallback to the first number
        java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(upperContent);
        if (matcher.find()) {
            try {
                BigDecimal firstMatch = new BigDecimal(matcher.group(1));
                if (firstMatch.compareTo(BigDecimal.ONE) == 0 && matcher.find()) {
                    return baseRatio.multiply(new BigDecimal(matcher.group(1)));
                }
                return baseRatio.multiply(firstMatch);
            } catch (Exception e) {}
        }
        return baseRatio;
    }



    public List<Map<String, Object>> getDoctorPerformance(int days) {
        int effectiveDays = positiveOrDefault(days, 30);
        LocalDate endDate = LocalDate.now();
        LocalDate startDate = endDate.minusDays(effectiveDays - 1L);
        return getDoctorPerformance(startDate, endDate);
    }

    public List<Map<String, Object>> getDoctorPerformance(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> data = new ArrayList<>();
        LocalDate safeEnd = endDate != null ? endDate : LocalDate.now();
        LocalDate safeStart = startDate != null ? startDate : safeEnd.minusDays(29);
        if (safeStart.isAfter(safeEnd)) {
            LocalDate temp = safeStart;
            safeStart = safeEnd;
            safeEnd = temp;
        }

        String sql = "SELECT MIN(TRIM(doctor_name)) as doctor_name, COUNT(id) as visit_count, " +
                     "SUM(COALESCE(taxable_amount, 0)) as total_taxable, " +
                     "SUM(COALESCE(tax_amount, 0)) as total_tax, " +
                     "SUM(COALESCE(net_amount, 0)) as total_net, " +
                     "AVG(net_amount) as avg_value " +
                     "FROM sales_invoice " +
                     "WHERE invoice_date >= ? AND invoice_date <= ? " +
                     "AND TRIM(COALESCE(doctor_name, '')) != '' " +
                     "AND LOWER(TRIM(doctor_name)) != 'self' " +
                     "AND tenant_id = ? " +
                     "AND (status IS NULL OR status != 'Cancelled') " +
                     "GROUP BY LOWER(TRIM(doctor_name)) " +
                     "ORDER BY total_net DESC";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setTimestamp(1, Timestamp.valueOf(safeStart.atStartOfDay()));
            ps.setTimestamp(2, Timestamp.valueOf(safeEnd.atTime(23, 59, 59)));
            ps.setInt(3, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("doctor", JdbcUtil.safeGetString(rs, "doctor_name"));
                    map.put("visits", JdbcUtil.safeGetInt(rs, "visit_count"));
                    map.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    map.put("apv", JdbcUtil.safeGetBigDecimal(rs, "avg_value"));
                    data.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving doctor performance", e);
        }
        return data;
    }

    /**
     * Comprehensive movement analysis for all active items within a user-selected date range.
     * Classifies every item as FAST, SLOW, or NON-MOVING based on average daily sales.
     */
    public List<Map<String, Object>> getMovementAnalysis(LocalDate startDate, LocalDate endDate) {
        return getMovementAnalysisPage(startDate, endDate, 0, Integer.MAX_VALUE);
    }

    public int getMovementAnalysisCount() {
        String sql = "SELECT COUNT(*) FROM item WHERE is_active = true AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            logger.error("Error counting movement items", e);
        }
        return 0;
    }

    public List<Map<String, Object>> getMovementAnalysisPage(LocalDate startDate, LocalDate endDate, int offset, int limit) {
        List<Map<String, Object>> results = new ArrayList<>();
        long daysInRange = Math.max(ChronoUnit.DAYS.between(startDate, endDate) + 1, 1);

        String sql = "SELECT i.name, i.net_content, i.current_stock, i.reorder_level, " +
                     "COALESCE(s.pieces, 0) as total_qty_sold, " +
                     "COALESCE(s.total_taxable, 0) as total_taxable, " +
                     "COALESCE(s.total_tax, 0) as total_tax, " +
                     "COALESCE(s.total_net, 0) as total_net " +
                     "FROM item i " +
                     "LEFT JOIN (" +
                      "SELECT sitem.item_id, SUM(sitem.quantity * COALESCE(i.ratio, 1) + COALESCE(sitem.loose_quantity, 0)) as pieces, " +
                      "SUM(sitem.taxable_value) as total_taxable, SUM(sitem.tax_amount) as total_tax, SUM(sitem.net_amount) as total_net " +
                      "FROM sales_item sitem " +
                      "JOIN item i ON sitem.item_id = i.id " +
                      "JOIN sales_invoice si ON sitem.sales_id = si.id AND si.tenant_id = sitem.tenant_id " +
                      "WHERE si.invoice_date BETWEEN ? AND ? AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled') " +
                      "GROUP BY sitem.item_id " +
                      "UNION ALL " +
                      "SELECT sritem.item_id, -SUM(sritem.quantity * COALESCE(i.ratio, 1) + COALESCE(sritem.loose_quantity, 0)) as pieces, " +
                      "-SUM(sritem.taxable_value) as total_taxable, -SUM(sritem.tax_amount) as total_tax, -SUM(sritem.net_amount) as total_net " +
                      "FROM sales_return_item sritem " +
                      "JOIN item i ON sritem.item_id = i.id " +
                      "JOIN sales_return sr ON sritem.return_id = sr.id AND sr.tenant_id = sritem.tenant_id " +
                      "WHERE sr.return_date BETWEEN ? AND ? AND sr.tenant_id = ? " +
                      "GROUP BY sritem.item_id " +
                     ") s ON i.id = s.item_id " +
                     "WHERE i.is_active = true AND i.tenant_id = ? " +
                     "ORDER BY total_qty_sold DESC LIMIT ? OFFSET ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(startDate.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(endDate.atTime(23, 59, 59));
            ps.setTimestamp(1, startTs);
            ps.setTimestamp(2, endTs);
            ps.setInt(3, tenantId);
            ps.setTimestamp(4, startTs);
            ps.setTimestamp(5, endTs);
            ps.setInt(6, tenantId);
            ps.setInt(7, tenantId);
            ps.setInt(8, limit);
            ps.setInt(9, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> row = new HashMap<>();
                    row.put("name", JdbcUtil.safeGetString(rs, "name"));
                    BigDecimal qtySold = JdbcUtil.safeGetBigDecimal(rs, "total_qty_sold");
                    BigDecimal avgDailySales = qtySold.divide(
                            BigDecimal.valueOf(daysInRange), 2, RoundingMode.HALF_UP);
                    row.put("current_stock", JdbcUtil.safeGetBigDecimal(rs, "current_stock"));
                    row.put("qty_sold", qtySold);
                    row.put("avg_daily_sales", avgDailySales);
                    row.put("status", avgDailySales.compareTo(BigDecimal.ONE) >= 0
                            ? "FAST MOVING"
                            : avgDailySales.compareTo(BigDecimal.ZERO) > 0
                                    ? "SLOW MOVING" : "NON-MOVING");
                    row.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    row.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    row.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    results.add(row);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating movement analysis page", e);
        }
        return results;
    }

    public List<Map<String, Object>> getReorderList() {
        List<Map<String, Object>> items = new ArrayList<>();
        String brandOrMfgExpr = com.saitech.pos.util.FeatureFlags.isPharmacy()
                ? "COALESCE(m.name, b.name)"
                : "COALESCE(b.name, m.name)";
        boolean withVariants = com.saitech.pos.util.Capabilities.supportsVariants();
        String sql;
        if (withVariants) {
            sql = "SELECT * FROM (" +
                  "  SELECT i.name || ' (' || COALESCE(NULLIF(TRIM(iv.variant_name), ''), CONCAT_WS(' / ', NULLIF(iv.size, ''), NULLIF(iv.color, ''))) || ')' AS name, " +
                  "         COALESCE(iv.current_stock, 0) AS current_stock, " +
                  "         COALESCE(iv.reorder_level, i.reorder_level, 0) AS reorder_level, " +
                  "         c.name AS category, " + brandOrMfgExpr + " AS manufacturer, " +
                  "         GREATEST(COALESCE(iv.reorder_level, i.reorder_level, 0) - COALESCE(iv.current_stock, 0), 0) AS suggested_order, " +
                  "         CASE WHEN COALESCE(iv.current_stock, 0) <= 0 THEN 'URGENT' " +
                  "              WHEN COALESCE(iv.current_stock, 0) <= (COALESCE(iv.reorder_level, i.reorder_level, 0) / 2.0) THEN 'HIGH' " +
                  "              ELSE 'NORMAL' END AS priority " +
                  "  FROM item_variant iv " +
                  "  JOIN item i ON iv.item_id = i.id AND iv.tenant_id = i.tenant_id " +
                  "  LEFT JOIN category c ON i.category_id = c.id AND c.tenant_id = i.tenant_id " +
                  "  LEFT JOIN manufacturer m ON i.manufacturer_id = m.id AND m.tenant_id = i.tenant_id " +
                  "  LEFT JOIN brand b ON i.brand_id = b.id AND b.tenant_id = i.tenant_id " +
                  "  WHERE i.is_active = true AND COALESCE(iv.is_active, true) = true " +
                  "    AND COALESCE(iv.current_stock, 0) <= COALESCE(iv.reorder_level, i.reorder_level, 0) " +
                  "    AND i.tenant_id = ? " +
                  "  UNION ALL " +
                  "  SELECT i.name, i.current_stock, i.reorder_level, " +
                  "         c.name AS category, " + brandOrMfgExpr + " AS manufacturer, " +
                  "         GREATEST(i.reorder_level - i.current_stock, 0) AS suggested_order, " +
                  "         CASE WHEN i.current_stock <= 0 THEN 'URGENT' " +
                  "              WHEN i.current_stock <= (i.reorder_level / 2.0) THEN 'HIGH' " +
                  "              ELSE 'NORMAL' END AS priority " +
                  "  FROM item i " +
                  "  LEFT JOIN category c ON i.category_id = c.id AND c.tenant_id = i.tenant_id " +
                  "  LEFT JOIN manufacturer m ON i.manufacturer_id = m.id AND m.tenant_id = i.tenant_id " +
                  "  LEFT JOIN brand b ON i.brand_id = b.id AND b.tenant_id = i.tenant_id " +
                  "  WHERE i.is_active = true AND i.current_stock <= i.reorder_level " +
                  "    AND i.tenant_id = ? " +
                  "    AND NOT EXISTS (SELECT 1 FROM item_variant iv2 WHERE iv2.item_id = i.id AND iv2.tenant_id = i.tenant_id AND COALESCE(iv2.is_active, true) = true) " +
                  ") reorder_all ORDER BY name ASC";
        } else {
            sql = "SELECT i.name, i.current_stock, i.reorder_level, " +
                  "c.name AS category, " + brandOrMfgExpr + " AS manufacturer, " +
                  "GREATEST(i.reorder_level - i.current_stock, 0) AS suggested_order, " +
                  "CASE WHEN i.current_stock <= 0 THEN 'URGENT' " +
                  "     WHEN i.current_stock <= (i.reorder_level / 2.0) THEN 'HIGH' " +
                  "     ELSE 'NORMAL' END AS priority " +
                  "FROM item i " +
                  "LEFT JOIN category c ON i.category_id = c.id AND c.tenant_id = i.tenant_id " +
                  "LEFT JOIN manufacturer m ON i.manufacturer_id = m.id AND m.tenant_id = i.tenant_id " +
                  "LEFT JOIN brand b ON i.brand_id = b.id AND b.tenant_id = i.tenant_id " +
                  "WHERE i.is_active = true AND i.current_stock <= i.reorder_level " +
                  "AND i.tenant_id = ? " +
                  "ORDER BY i.name ASC";
        }

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            ps.setInt(1, tenantId);
            if (withVariants) {
                ps.setInt(2, tenantId);
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("name", JdbcUtil.safeGetString(rs, "name"));
                    map.put("stock", JdbcUtil.safeGetInt(rs, "current_stock"));
                    map.put("reorder_level", JdbcUtil.safeGetInt(rs, "reorder_level"));
                    map.put("category", JdbcUtil.safeGetString(rs, "category"));
                    map.put("manufacturer", JdbcUtil.safeGetString(rs, "manufacturer"));
                    map.put("suggested_order", JdbcUtil.safeGetInt(rs, "suggested_order"));
                    map.put("priority", JdbcUtil.safeGetString(rs, "priority"));
                    items.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving reorder list", e);
        }
        return items;
    }

    public List<Map<String, Object>> getReturnsRegister(LocalDate start, LocalDate end) {
        return getReturnsRegisterPage(start, end, 0, Integer.MAX_VALUE);
    }

    public int getReturnsRegisterCount(LocalDate start, LocalDate end) {
        String sSql = "SELECT COUNT(*) FROM sales_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?";
        String pSql = "SELECT COUNT(*) FROM purchase_return WHERE return_date >= ? AND return_date <= ? AND tenant_id = ?";
        
        int count = 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            try (PreparedStatement ps = conn.prepareStatement(sSql)) {
                ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
                ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
                ps.setInt(3, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) count += rs.getInt(1); }
            }
            try (PreparedStatement ps = conn.prepareStatement(pSql)) {
                ps.setTimestamp(1, Timestamp.valueOf(start.atStartOfDay()));
                ps.setTimestamp(2, Timestamp.valueOf(end.atTime(23, 59, 59)));
                ps.setInt(3, TenantContext.getCurrentTenantId());
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) count += rs.getInt(1); }
            }
        } catch (SQLException e) {
            logger.error("Error counting returns", e);
        }
        return count;
    }

    public List<Map<String, Object>> getReturnsRegisterPage(LocalDate start, LocalDate end, int offset, int limit) {
        List<Map<String, Object>> results = new ArrayList<>();
        String sql = "SELECT sr.return_no as no, si.invoice_no as ref_invoice, sr.return_date as date, " +
                     "  'SALE_RETURN' as type, sr.net_amount as total_net, " +
                     "  COALESCE(ret_agg.total_taxable, 0) as total_taxable, " +
                     "  COALESCE(ret_agg.total_tax, 0) as total_tax, sr.reason " +
                     "FROM sales_return sr " +
                     "JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                     "LEFT JOIN (" +
                     "  SELECT return_id, SUM(taxable_value) as total_taxable, SUM(tax_amount) as total_tax " +
                     "  FROM sales_return_item WHERE tenant_id = ? GROUP BY return_id" +
                     ") ret_agg ON sr.id = ret_agg.return_id " +
                     "WHERE sr.return_date BETWEEN ? AND ? AND sr.tenant_id = ? " +
                     "ORDER BY sr.return_date DESC, sr.return_no DESC LIMIT ? OFFSET ?";
        
        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(start.atStartOfDay());
            Timestamp endTs = Timestamp.valueOf(end.atTime(23, 59, 59));
            
            ps.setInt(1, tenantId); // for subquery
            ps.setTimestamp(2, startTs);
            ps.setTimestamp(3, endTs);
            ps.setInt(4, tenantId);
            ps.setInt(5, limit);
            ps.setInt(6, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("no", rs.getString("no"));
                    map.put("ref_invoice", rs.getString("ref_invoice"));
                    map.put("date", rs.getTimestamp("date").toLocalDateTime());
                    map.put("type", rs.getString("type"));
                    map.put("total_taxable", JdbcUtil.safeGetBigDecimal(rs, "total_taxable"));
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "total_net"));
                    map.put("reason", rs.getString("reason"));
                    results.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating returns register page", e);
        }
        return results;
    }

    public List<Map<String, Object>> getOutstandingCreditNotes() {
        return getCreditNotes(null, null);
    }

    public List<Map<String, Object>> getCreditNotes(LocalDate startDate, LocalDate endDate) {
        List<Map<String, Object>> notes = new ArrayList<>();
        StringBuilder sql = new StringBuilder(
                "SELECT sr.return_no, sr.return_date, COALESCE(c.name, 'Walk-in') as customer, " +
                "COALESCE(c.phone, '-') as phone, sr.net_amount as total_amount, " +
                "sr.redeemable_amount, sr.credit_status " +
                "FROM sales_return sr " +
                "LEFT JOIN sales_invoice si ON sr.sales_id = si.id AND si.tenant_id = sr.tenant_id " +
                "LEFT JOIN customer c ON si.customer_id = c.id AND c.tenant_id = si.tenant_id " +
                "WHERE sr.tenant_id = ? " +
                "AND (sr.refund_mode IS NULL OR UPPER(REPLACE(sr.refund_mode, ' ', '_')) = 'CREDIT_NOTE') ");

        if (startDate != null) {
            sql.append("AND sr.return_date >= ? ");
        }
        if (endDate != null) {
            sql.append("AND sr.return_date <= ? ");
        }
        sql.append("ORDER BY sr.return_date DESC");

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql.toString())) {
            int tenantId = TenantContext.getCurrentTenantId();
            int idx = 1;
            ps.setInt(idx++, tenantId);
            if (startDate != null) {
                ps.setTimestamp(idx++, Timestamp.valueOf(startDate.atStartOfDay()));
            }
            if (endDate != null) {
                ps.setTimestamp(idx++, Timestamp.valueOf(endDate.atTime(LocalTime.MAX)));
            }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("return_no", JdbcUtil.safeGetString(rs, "return_no"));
                    map.put("date", JdbcUtil.safeGetLocalDateTime(rs, "return_date"));
                    map.put("customer", JdbcUtil.safeGetString(rs, "customer"));
                    map.put("phone", JdbcUtil.safeGetString(rs, "phone"));
                    map.put("total_amount", JdbcUtil.safeGetBigDecimal(rs, "total_amount"));
                    BigDecimal redeemable = JdbcUtil.safeGetBigDecimal(rs, "redeemable_amount");
                    map.put("amount", redeemable);
                    String status = JdbcUtil.safeGetString(rs, "credit_status");
                    if (status == null || status.isBlank()) {
                        status = (redeemable != null && redeemable.compareTo(BigDecimal.ZERO) == 0) ? "Redeemed" : "Available";
                    }
                    map.put("status", status);
                    notes.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving credit notes", e);
        }
        return notes;
    }

    public int getProfitLossCount(LocalDateTime start, LocalDateTime end) {
        String sSql = "SELECT COUNT(*) FROM sales_invoice WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ? AND (status IS NULL OR status != 'Cancelled')";
        
        int count = 0;
        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();
            try (PreparedStatement ps = conn.prepareStatement(sSql)) {
                ps.setTimestamp(1, Timestamp.valueOf(start));
                ps.setTimestamp(2, Timestamp.valueOf(end));
                ps.setInt(3, tenantId);
                try (ResultSet rs = ps.executeQuery()) { if (rs.next()) count += rs.getInt(1); }
            }
        } catch (SQLException e) {
            logger.error("Error counting P&L records", e);
        }
        return count;
    }

    public List<Map<String, Object>> getProfitLossPage(LocalDateTime start, LocalDateTime end, int offset, int limit) {
        List<Map<String, Object>> results = new ArrayList<>();
        // FIX GAP 5: Include sales return lines so drill-down reconciles with P&L summary totals
        String sql = "SELECT ref, type, date, party, revenue, total_taxable, total_tax, cost FROM (" +
                      "  SELECT s.invoice_no as ref, 'SALE' as type, s.invoice_date as date, COALESCE(c.name, 'Walk-in') as party," +
                      "    s.net_amount as revenue, s.taxable_amount as total_taxable, s.tax_amount as total_tax," +
                      "    COALESCE(cost_agg.total_cost, 0) as cost" +
                      "  FROM sales_invoice s" +
                      "  LEFT JOIN customer c ON s.customer_id = c.id AND c.tenant_id = s.tenant_id" +
                      "  LEFT JOIN (" +
                      "    SELECT sales_id, SUM((((quantity + COALESCE(free_quantity, 0)) * COALESCE(unit_ratio, 1) + COALESCE(loose_quantity, 0))::numeric / NULLIF(COALESCE(unit_ratio, 1), 0)) * COALESCE(NULLIF(purchase_rate_at_sale, 0), NULLIF(purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = sales_item.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = sales_item.item_id), 0)) as total_cost" +
                      "    FROM sales_item WHERE tenant_id = ? GROUP BY sales_id" +
                      "  ) cost_agg ON s.id = cost_agg.sales_id" +
                      "  WHERE s.invoice_date >= ? AND s.invoice_date <= ? AND s.tenant_id = ?" +
                      "    AND (s.status IS NULL OR s.status != 'Cancelled')" +
                      "  UNION ALL" +
                      // FIX: sales_return has no taxable_amount/tax_amount columns — aggregate from sales_return_item
                      "  SELECT sr.return_no as ref, 'RETURN' as type, sr.return_date as date, COALESCE(c.name, 'Walk-in') as party," +
                      "    -sr.net_amount as revenue," +
                      "    -COALESCE(ret_agg.total_taxable, 0) as total_taxable," +
                      "    -COALESCE(ret_agg.total_tax, 0) as total_tax," +
                      "    -COALESCE(ret_agg.total_cost, 0) as cost" +
                      "  FROM sales_return sr" +
                      "  LEFT JOIN sales_invoice sinv ON sr.sales_id = sinv.id AND sinv.tenant_id = sr.tenant_id" +
                      "  LEFT JOIN customer c ON sinv.customer_id = c.id AND c.tenant_id = sinv.tenant_id" +
                      "  LEFT JOIN (" +
                      "    SELECT sri.return_id," +
                      "      SUM(COALESCE(sri.taxable_value, 0)) as total_taxable," +
                      "      SUM(COALESCE(sri.tax_amount, 0)) as total_tax," +
                      "      SUM((((sri.quantity + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, 1) + COALESCE(sri.loose_quantity, 0))::numeric / NULLIF(COALESCE(sri.unit_ratio, si.unit_ratio, 1), 0)) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0)) as total_cost" +
                      "    FROM sales_return_item sri" +
                      "    JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id" +
                      "    WHERE sri.tenant_id = ? GROUP BY sri.return_id" +
                      "  ) ret_agg ON sr.id = ret_agg.return_id" +
                      "  WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ?" +
                      ") combined ORDER BY date DESC, ref DESC LIMIT ? OFFSET ?";


        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            int tenantId = TenantContext.getCurrentTenantId();
            Timestamp startTs = Timestamp.valueOf(start);
            Timestamp endTs = Timestamp.valueOf(end);
            // Sales branch: cost_agg tenant, start, end, tenant
            ps.setInt(1, tenantId);
            ps.setTimestamp(2, startTs);
            ps.setTimestamp(3, endTs);
            ps.setInt(4, tenantId);
            // Return branch: ret_cost tenant, start, end, tenant
            ps.setInt(5, tenantId);
            ps.setTimestamp(6, startTs);
            ps.setTimestamp(7, endTs);
            ps.setInt(8, tenantId);
            // Pagination
            ps.setInt(9, limit);
            ps.setInt(10, offset);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("ref", rs.getString("ref"));
                    map.put("type", rs.getString("type"));
                    map.put("date", rs.getTimestamp("date").toLocalDateTime());
                    map.put("party", rs.getString("party"));
                    BigDecimal totalTaxable = JdbcUtil.safeGetBigDecimal(rs, "total_taxable");
                    BigDecimal cost = JdbcUtil.safeGetBigDecimal(rs, "cost");
                    map.put("total_taxable", totalTaxable);
                    map.put("total_tax", JdbcUtil.safeGetBigDecimal(rs, "total_tax"));
                    map.put("total_net", JdbcUtil.safeGetBigDecimal(rs, "revenue")); // net incl. GST (kept for reference)
                    map.put("cost", cost);
                    // Profit = Revenue (ex-GST) − COGS (ex-GST) — both on same basis
                    map.put("profit", totalTaxable.subtract(cost));
                    results.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating high-performance P&L page", e);
        }
        return results;
    }

    private BigDecimal calculateInvoiceCost(Connection conn, int salesId) throws SQLException {
        String sql = "SELECT SUM((((si.quantity + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, 1) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0)) FROM sales_item si WHERE si.sales_id = ? AND si.tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, salesId);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) return JdbcUtil.safeGetBigDecimal(rs, 1);
            }
        }
        return BigDecimal.ZERO;
    }

    public Map<String, BigDecimal> getProfitLossSummary(LocalDateTime start, LocalDateTime end) {
        Map<String, BigDecimal> summary = new HashMap<>();
        String salesSql = "SELECT COALESCE(SUM(si.net_amount), 0) - COALESCE((SELECT SUM(sr.net_amount) FROM sales_return sr " +
                          "WHERE sr.tenant_id = ? AND sr.return_date >= ? AND sr.return_date <= ?), 0) AS total_sales, " +
                          "COALESCE(SUM(si.discount_amount), 0) - COALESCE((SELECT SUM(sri.discount_amount) FROM sales_return_item sri " +
                          "JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                          "WHERE sr.tenant_id = ? AND sr.return_date >= ? AND sr.return_date <= ?), 0) AS total_discount FROM sales_invoice si " +
                          "WHERE si.invoice_date >= ? AND si.invoice_date <= ? AND si.tenant_id = ? AND (si.status IS NULL OR si.status != 'Cancelled')";
        String purchaseSql = "SELECT SUM(net_amount) as total_purchases FROM purchase_invoice " +
                             "WHERE invoice_date >= ? AND invoice_date <= ? AND tenant_id = ?";
        String profitSql = "WITH profit_base AS ( " +
                           "  SELECT si.taxable_value - (((((si.quantity + COALESCE(si.free_quantity, 0)) * COALESCE(si.unit_ratio, 1)) + COALESCE(si.loose_quantity, 0))::numeric / NULLIF(COALESCE(si.unit_ratio, 1), 0)) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0)) as profit " +
                           "  FROM sales_item si JOIN sales_invoice sinv ON si.sales_id = sinv.id AND sinv.tenant_id = si.tenant_id " +
                           "  WHERE sinv.invoice_date >= ? AND sinv.invoice_date <= ? AND sinv.tenant_id = ? " +
                           "    AND (sinv.status IS NULL OR sinv.status != 'Cancelled') " +
                           "  UNION ALL " +
                           "  SELECT -(sri.taxable_value - (((((sri.quantity + COALESCE(sri.free_quantity, 0)) * COALESCE(sri.unit_ratio, si.unit_ratio, 1)) + COALESCE(sri.loose_quantity, 0))::numeric / NULLIF(COALESCE(sri.unit_ratio, si.unit_ratio, 1), 0)) * COALESCE(NULLIF(si.purchase_rate_at_sale, 0), NULLIF(si.purchase_rate, 0), (SELECT ib.purchase_rate FROM item_batch ib WHERE ib.id = si.batch_id), (SELECT i.purchase_rate FROM item i WHERE i.id = si.item_id), 0))) as profit " +
                           "  FROM sales_return_item sri " +
                           "  JOIN sales_return sr ON sri.return_id = sr.id AND sr.tenant_id = sri.tenant_id " +
                           "  JOIN sales_item si ON sri.sales_item_id = si.id AND sri.tenant_id = si.tenant_id " +
                           "  WHERE sr.return_date >= ? AND sr.return_date <= ? AND sr.tenant_id = ? " +
                           ") SELECT COALESCE(SUM(profit), 0) as gross_profit FROM profit_base";

        try (Connection conn = DatabaseUtil.getConnection()) {
            int tenantId = TenantContext.getCurrentTenantId();
            try (PreparedStatement ps = conn.prepareStatement(salesSql)) {
                ps.setInt(1, tenantId);
                ps.setTimestamp(2, Timestamp.valueOf(start));
                ps.setTimestamp(3, Timestamp.valueOf(end));
                ps.setInt(4, tenantId);
                ps.setTimestamp(5, Timestamp.valueOf(start));
                ps.setTimestamp(6, Timestamp.valueOf(end));
                ps.setTimestamp(7, Timestamp.valueOf(start));
                ps.setTimestamp(8, Timestamp.valueOf(end));
                ps.setInt(9, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) {
                        summary.put("totalSales", JdbcUtil.safeGetBigDecimal(rs, "total_sales"));
                        summary.put("totalDiscount", JdbcUtil.safeGetBigDecimal(rs, "total_discount"));
                    }
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(purchaseSql)) {
                ps.setTimestamp(1, Timestamp.valueOf(start));
                ps.setTimestamp(2, Timestamp.valueOf(end));
                ps.setInt(3, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) summary.put("totalPurchases", JdbcUtil.safeGetBigDecimal(rs, "total_purchases"));
                }
            }
            try (PreparedStatement ps = conn.prepareStatement(profitSql)) {
                ps.setTimestamp(1, Timestamp.valueOf(start));
                ps.setTimestamp(2, Timestamp.valueOf(end));
                ps.setInt(3, tenantId);
                ps.setTimestamp(4, Timestamp.valueOf(start));
                ps.setTimestamp(5, Timestamp.valueOf(end));
                ps.setInt(6, tenantId);
                try (ResultSet rs = ps.executeQuery()) {
                    if (rs.next()) summary.put("grossProfit", JdbcUtil.safeGetBigDecimal(rs, "gross_profit"));
                }
            }
        } catch (SQLException e) {
            logger.error("Error generating P&L summary", e);
        }
        return summary;
    }

    private int positiveOrDefault(int value, int fallback) {
        return value > 0 ? value : fallback;
    }

    static String classifyInventoryRisk(BigDecimal stock, BigDecimal ads, BigDecimal reorderLevel, BigDecimal doc) {
        BigDecimal safeStock = stock != null ? stock : BigDecimal.ZERO;
        BigDecimal safeAds = ads != null ? ads : BigDecimal.ZERO;
        BigDecimal safeReorderLevel = reorderLevel != null ? reorderLevel : BigDecimal.ZERO;
        BigDecimal safeDoc = doc != null ? doc : BigDecimal.valueOf(999);

        if (safeStock.compareTo(BigDecimal.ZERO) <= 0) {
            return "Out of Stock";
        }
        if (safeAds.compareTo(BigDecimal.ZERO) <= 0) {
            return safeStock.compareTo(safeReorderLevel) <= 0 && safeReorderLevel.compareTo(BigDecimal.ZERO) > 0 ? "High" : "No Movement";
        }
        if (safeDoc.compareTo(BigDecimal.valueOf(3)) < 0) {
            return "CRITICAL";
        }
        if (safeStock.compareTo(safeReorderLevel) <= 0 || safeDoc.compareTo(BigDecimal.valueOf(7)) < 0) {
            return "High";
        }
        if (safeDoc.compareTo(BigDecimal.valueOf(15)) < 0) {
            return "Medium";
        }
        return "Low";
    }

    static BigDecimal calculateSuggestedReorder(BigDecimal stock, BigDecimal ads, BigDecimal reorderLevel) {
        BigDecimal safeStock = stock != null ? stock : BigDecimal.ZERO;
        BigDecimal safeAds = ads != null ? ads : BigDecimal.ZERO;
        BigDecimal safeReorderLevel = reorderLevel != null ? reorderLevel : BigDecimal.ZERO;
        BigDecimal demandTarget = safeAds.compareTo(BigDecimal.ZERO) > 0
                ? safeAds.multiply(BigDecimal.valueOf(21)).setScale(0, RoundingMode.CEILING)
                : BigDecimal.ZERO;
        BigDecimal targetStock = demandTarget.max(safeReorderLevel);
        BigDecimal suggestion = targetStock.subtract(safeStock);
        return suggestion.compareTo(BigDecimal.ZERO) > 0 ? suggestion.setScale(0, RoundingMode.CEILING) : BigDecimal.ZERO;
    }

    public List<Map<String, Object>> getVariantVelocityAnalysis(int days) {
        List<Map<String, Object>> analysis = new ArrayList<>();
        int effectiveDays = days > 0 ? days : 30;
        String sql = "SELECT iv.id as variant_id, iv.variant_name, i.name as item_name, iv.current_stock, " +
                "COALESCE(SUM(net_pieces), 0) as total_net_sold " +
                "FROM item_variant iv " +
                "JOIN item i ON iv.item_id = i.id " +
                "LEFT JOIN (" +
                "    SELECT variant_id, (quantity * COALESCE(unit_ratio, 1) + COALESCE(loose_quantity, 0)) as net_pieces, tenant_id " +
                "    FROM sales_item " +
                "    WHERE variant_id IS NOT NULL " +
                "    UNION ALL " +
                "    SELECT variant_id, -(quantity * COALESCE(unit_ratio, 1) + COALESCE(loose_quantity, 0)) as net_pieces, tenant_id " +
                "    FROM sales_return_item " +
                "    WHERE variant_id IS NOT NULL" +
                ") sales_data ON sales_data.variant_id = iv.id AND sales_data.tenant_id = iv.tenant_id " +
                "WHERE iv.tenant_id = ? AND iv.is_active = true " +
                "GROUP BY iv.id, iv.variant_name, i.name, iv.current_stock " +
                "ORDER BY total_net_sold DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                BigDecimal divisor = BigDecimal.valueOf(effectiveDays);
                while (rs.next()) {
                    Map<String, Object> map = new HashMap<>();
                    map.put("variant_id", rs.getInt("variant_id"));
                    map.put("name", rs.getString("item_name") + " [" + rs.getString("variant_name") + "]");
                    map.put("stock", rs.getInt("current_stock"));
                    BigDecimal totalSold = rs.getBigDecimal("total_net_sold");
                    BigDecimal avgDaily = totalSold.divide(divisor, 2, RoundingMode.HALF_UP);
                    map.put("avg_daily_sales", avgDaily);
                    
                    BigDecimal daysOfCover = BigDecimal.valueOf(999); // Placeholder for infinity
                    if (avgDaily.compareTo(BigDecimal.ZERO) > 0) {
                        daysOfCover = BigDecimal.valueOf(rs.getInt("current_stock"))
                                .divide(avgDaily, 1, RoundingMode.HALF_UP);
                    }
                    map.put("days_of_cover", daysOfCover);
                    analysis.add(map);
                }
            }
        } catch (SQLException e) {
            logger.error("Error retrieving variant velocity analysis", e);
        }
        return analysis;
    }
}
