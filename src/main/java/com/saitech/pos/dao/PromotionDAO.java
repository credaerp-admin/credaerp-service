package com.saitech.pos.dao;

import com.saitech.pos.model.PromotionOffer;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

public class PromotionDAO {
    private static final Logger logger = LoggerFactory.getLogger(PromotionDAO.class);

    public List<PromotionOffer> getAllOffers() {
        List<PromotionOffer> list = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM promotion_offer WHERE tenant_id = ? ORDER BY id DESC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PromotionOffer offer = mapOffer(rs);
                    loadTargets(conn, offer, tenantId);
                    list.add(offer);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching promotion offers", e);
        }
        return list;
    }

    public List<PromotionOffer> getActiveOffers(LocalDate forDate) {
        List<PromotionOffer> list = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "SELECT * FROM promotion_offer WHERE tenant_id = ? AND is_active = true " +
                "AND start_date <= ? AND (end_date IS NULL OR end_date >= ?) " +
                "ORDER BY priority DESC, id ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setDate(2, Date.valueOf(forDate));
            ps.setDate(3, Date.valueOf(forDate));
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    PromotionOffer offer = mapOffer(rs);
                    loadTargets(conn, offer, tenantId);
                    list.add(offer);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching active promotion offers for date {}", forDate, e);
        }
        return list;
    }

    public boolean saveOffer(PromotionOffer offer) {
        int tenantId = TenantContext.getCurrentTenantId();
        offer.setTenantId(tenantId);

        String sqlInsert = "INSERT INTO promotion_offer (" +
                "name, description, offer_type, applies_to, buy_quantity, get_quantity, " +
                "discount_percent, flat_discount_amount, min_bill_amount, start_date, end_date, " +
                "start_time, end_time, applicable_days, is_active, priority, stackable, tenant_id) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id";

        String sqlUpdate = "UPDATE promotion_offer SET " +
                "name = ?, description = ?, offer_type = ?, applies_to = ?, buy_quantity = ?, get_quantity = ?, " +
                "discount_percent = ?, flat_discount_amount = ?, min_bill_amount = ?, start_date = ?, end_date = ?, " +
                "start_time = ?, end_time = ?, applicable_days = ?, is_active = ?, priority = ?, stackable = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection()) {
            conn.setAutoCommit(false);
            try {
                if (offer.getId() > 0) {
                    try (PreparedStatement ps = conn.prepareStatement(sqlUpdate)) {
                        bindOfferParameters(ps, offer);
                        ps.setInt(18, offer.getId());
                        ps.setInt(19, tenantId);
                        ps.executeUpdate();
                    }
                } else {
                    try (PreparedStatement ps = conn.prepareStatement(sqlInsert)) {
                        bindOfferParameters(ps, offer);
                        ps.setInt(18, tenantId);
                        try (ResultSet rs = ps.executeQuery()) {
                            if (rs.next()) {
                                offer.setId(rs.getInt(1));
                            }
                        }
                    }
                }

                // Replace targets
                saveTargets(conn, offer, tenantId);

                conn.commit();
                return true;
            } catch (SQLException ex) {
                conn.rollback();
                throw ex;
            } finally {
                conn.setAutoCommit(true);
            }
        } catch (SQLException e) {
            logger.error("Error saving promotion offer {}", offer.getName(), e);
            return false;
        }
    }

    public boolean updateOfferStatus(int offerId, boolean active) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "UPDATE promotion_offer SET is_active = ?, updated_at = CURRENT_TIMESTAMP " +
                "WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setBoolean(1, active);
            ps.setInt(2, offerId);
            ps.setInt(3, tenantId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error updating offer status for id {}", offerId, e);
            return false;
        }
    }

    public boolean deleteOffer(int offerId) {
        int tenantId = TenantContext.getCurrentTenantId();
        String sql = "DELETE FROM promotion_offer WHERE id = ? AND tenant_id = ?";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, offerId);
            ps.setInt(2, tenantId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logger.error("Error deleting offer id {}", offerId, e);
            return false;
        }
    }

    private void bindOfferParameters(PreparedStatement ps, PromotionOffer offer) throws SQLException {
        ps.setString(1, offer.getName());
        ps.setString(2, offer.getDescription());
        ps.setString(3, offer.getOfferType() != null ? offer.getOfferType().name() : PromotionOffer.OfferType.BOGO.name());
        ps.setString(4, offer.getAppliesTo() != null ? offer.getAppliesTo().name() : PromotionOffer.AppliesTo.SPECIFIC_ITEM.name());
        ps.setInt(5, Math.max(1, offer.getBuyQuantity()));
        ps.setInt(6, Math.max(0, offer.getGetQuantity()));
        ps.setBigDecimal(7, offer.getDiscountPercent() != null ? offer.getDiscountPercent() : BigDecimal.ZERO);
        ps.setBigDecimal(8, offer.getFlatDiscountAmount() != null ? offer.getFlatDiscountAmount() : BigDecimal.ZERO);
        ps.setBigDecimal(9, offer.getMinBillAmount() != null ? offer.getMinBillAmount() : BigDecimal.ZERO);
        ps.setDate(10, offer.getStartDate() != null ? Date.valueOf(offer.getStartDate()) : Date.valueOf(LocalDate.now()));
        ps.setDate(11, offer.getEndDate() != null ? Date.valueOf(offer.getEndDate()) : null);
        ps.setTime(12, offer.getStartTime() != null ? Time.valueOf(offer.getStartTime()) : null);
        ps.setTime(13, offer.getEndTime() != null ? Time.valueOf(offer.getEndTime()) : null);
        ps.setString(14, offer.getApplicableDays() != null && !offer.getApplicableDays().isBlank() ? offer.getApplicableDays() : "ALL");
        ps.setBoolean(15, offer.isActive());
        ps.setInt(16, offer.getPriority());
        ps.setBoolean(17, offer.isStackable());
    }

    private void saveTargets(Connection conn, PromotionOffer offer, int tenantId) throws SQLException {
        String deleteSql = "DELETE FROM promotion_offer_target WHERE offer_id = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(deleteSql)) {
            ps.setInt(1, offer.getId());
            ps.setInt(2, tenantId);
            ps.executeUpdate();
        }

        if (offer.getAppliesTo() == PromotionOffer.AppliesTo.ALL_ITEMS
                || offer.getTargetIds() == null || offer.getTargetIds().isEmpty()) {
            return;
        }

        String targetType = switch (offer.getAppliesTo()) {
            case CATEGORY -> "CATEGORY";
            case BRAND -> "BRAND";
            default -> "ITEM";
        };

        String insertSql = "INSERT INTO promotion_offer_target (offer_id, target_type, target_id, tenant_id) " +
                "VALUES (?, ?, ?, ?) ON CONFLICT DO NOTHING";

        try (PreparedStatement ps = conn.prepareStatement(insertSql)) {
            for (Integer targetId : offer.getTargetIds()) {
                if (targetId != null && targetId > 0) {
                    ps.setInt(1, offer.getId());
                    ps.setString(2, targetType);
                    ps.setInt(3, targetId);
                    ps.setInt(4, tenantId);
                    ps.addBatch();
                }
            }
            ps.executeBatch();
        }
    }

    private void loadTargets(Connection conn, PromotionOffer offer, int tenantId) {
        if (offer.getAppliesTo() == PromotionOffer.AppliesTo.ALL_ITEMS) {
            offer.setTargetIds(List.of());
            offer.setTargetDisplayNames("All Store Items");
            return;
        }
        String sql = "SELECT pot.target_id, " +
                "CASE pot.target_type " +
                "  WHEN 'CATEGORY' THEN (SELECT c.name FROM category c WHERE c.id = pot.target_id AND c.tenant_id = pot.tenant_id) " +
                "  WHEN 'BRAND' THEN (SELECT b.name FROM brand b WHERE b.id = pot.target_id AND b.tenant_id = pot.tenant_id) " +
                "  ELSE (SELECT i.name FROM item i WHERE i.id = pot.target_id AND i.tenant_id = pot.tenant_id) " +
                "END AS target_name " +
                "FROM promotion_offer_target pot WHERE pot.offer_id = ? AND pot.tenant_id = ? ORDER BY pot.id ASC";
        List<Integer> targets = new ArrayList<>();
        List<String> names = new ArrayList<>();
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, offer.getId());
            ps.setInt(2, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    targets.add(rs.getInt("target_id"));
                    String tName = rs.getString("target_name");
                    if (tName != null && !tName.isBlank()) {
                        names.add(tName);
                    }
                }
            }
        } catch (SQLException e) {
            logger.error("Error loading targets for offer {}", offer.getId(), e);
        }
        offer.setTargetIds(targets);
        offer.setTargetDisplayNames(String.join(", ", names));
    }

    private PromotionOffer mapOffer(ResultSet rs) throws SQLException {
        PromotionOffer o = new PromotionOffer();
        o.setId(rs.getInt("id"));
        o.setName(rs.getString("name"));
        o.setDescription(rs.getString("description"));
        try {
            o.setOfferType(PromotionOffer.OfferType.valueOf(rs.getString("offer_type")));
        } catch (Exception ignored) {
            o.setOfferType(PromotionOffer.OfferType.BOGO);
        }
        try {
            o.setAppliesTo(PromotionOffer.AppliesTo.valueOf(rs.getString("applies_to")));
        } catch (Exception ignored) {
            o.setAppliesTo(PromotionOffer.AppliesTo.SPECIFIC_ITEM);
        }
        o.setBuyQuantity(rs.getInt("buy_quantity"));
        o.setGetQuantity(rs.getInt("get_quantity"));
        o.setDiscountPercent(JdbcUtil.safeGetBigDecimal(rs, "discount_percent"));
        o.setFlatDiscountAmount(JdbcUtil.safeGetBigDecimal(rs, "flat_discount_amount"));
        o.setMinBillAmount(JdbcUtil.safeGetBigDecimal(rs, "min_bill_amount"));

        Date startD = rs.getDate("start_date");
        if (startD != null) o.setStartDate(startD.toLocalDate());
        Date endD = rs.getDate("end_date");
        if (endD != null) o.setEndDate(endD.toLocalDate());

        Time startT = rs.getTime("start_time");
        if (startT != null) o.setStartTime(startT.toLocalTime());
        Time endT = rs.getTime("end_time");
        if (endT != null) o.setEndTime(endT.toLocalTime());

        o.setApplicableDays(rs.getString("applicable_days"));
        o.setActive(rs.getBoolean("is_active"));
        try {
            o.setPriority(rs.getInt("priority"));
            o.setStackable(rs.getBoolean("stackable"));
        } catch (SQLException ignored) {
            // Backward compatibility before V126 migration runs
        }
        o.setTenantId(rs.getInt("tenant_id"));
        return o;
    }
}
