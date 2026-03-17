package com.saitech.pos.dao;

import com.saitech.pos.model.Shortage;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ShortageDAO {
    private static final Logger logger = LoggerFactory.getLogger(ShortageDAO.class);

    public void addToShortage(int itemId, int requestedQty) {
        String sql = "INSERT INTO shortage (item_id, requested_qty, tenant_id) VALUES (?, ?, ?)";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, itemId);
            ps.setInt(2, requestedQty);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Database error in ShortageDAO", e);
        }
    }

    public List<Shortage> getPendingShortages() {
        List<Shortage> list = new ArrayList<>();
        String sql = "SELECT s.*, i.name as item_name FROM shortage s " +
                "JOIN item i ON s.item_id = i.id " +
                "WHERE s.status = 'Pending' AND s.tenant_id = ? ORDER BY s.created_at DESC";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                Shortage item = new Shortage();
                item.setId(rs.getInt("id"));
                item.setItemId(rs.getInt("item_id"));
                item.setItemName(rs.getString("item_name"));
                item.setRequestedQty(rs.getInt("requested_qty"));
                item.setStatus(rs.getString("status"));
                item.setCreatedAt(rs.getTimestamp("created_at").toLocalDateTime());
                list.add(item);
                }
            }
        } catch (SQLException e) {
            logger.error("Database error in ShortageDAO", e);
        }
        return list;
    }

    public void updateStatus(int id, String status) {
        String sql = "UPDATE shortage SET status = ? WHERE id = ? AND tenant_id = ?";
        try (Connection conn = DatabaseUtil.getConnection();
                PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, status);
            ps.setInt(2, id);
            ps.setInt(3, TenantContext.getCurrentTenantId());
            ps.executeUpdate();
        } catch (SQLException e) {
            logger.error("Database error in ShortageDAO", e);
        }
    }

}
