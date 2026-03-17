package com.saitech.pos.dao;

import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.TenantContext;
import java.math.BigDecimal;
import java.sql.*;
import java.time.LocalDate;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public class ExpiryDAO {
    private static final Logger logger = LoggerFactory.getLogger(ExpiryDAO.class);
    public List<com.saitech.pos.controller.ExpiryIssueController.ExpiryItem> getExpiredItems() {
        return getItemsExpiringInDays(0);
    }

    public List<com.saitech.pos.controller.ExpiryIssueController.ExpiryItem> getItemsExpiringInDays(int days) {
        java.util.List<com.saitech.pos.controller.ExpiryIssueController.ExpiryItem> list = new java.util.ArrayList<>();
        String sql = "SELECT ib.*, i.name as item_name FROM item_batch ib " +
                     "JOIN item i ON ib.item_id = i.id " +
                     "WHERE ib.expiry_date <= CURRENT_DATE + ? AND ib.quantity > 0 AND ib.tenant_id = ? " +
                     "ORDER BY ib.expiry_date ASC";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, days);
            ps.setInt(2, TenantContext.getCurrentTenantId());
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    com.saitech.pos.controller.ExpiryIssueController.ExpiryItem item = new com.saitech.pos.controller.ExpiryIssueController.ExpiryItem();
                    item.setBatchId(rs.getInt("id"));
                    item.setItemId(rs.getInt("item_id"));
                    item.setItemName(rs.getString("item_name"));
                    item.setBatchNo(rs.getString("batch_no"));
                    item.setExpiryDate(rs.getDate("expiry_date").toLocalDate());
                    item.setQuantity(rs.getInt("quantity"));
                    item.setMrp(rs.getBigDecimal("mrp"));
                    list.add(item);
                }
            }
        } catch (SQLException e) {
            logger.error("Error fetching expiring items", e);
        }
        return list;
    }


    public boolean processExpiryReturn(int vendorId, String creditNoteNo, String remarks, int userId, List<com.saitech.pos.controller.ExpiryIssueController.ExpiryItem> items) {
        Connection conn = null;
        try {
            conn = DatabaseUtil.getConnection();
            conn.setAutoCommit(false);

            String sqlBatch = "UPDATE item_batch SET quantity = 0 WHERE id = ? AND tenant_id = ?";
            String sqlItem = "UPDATE item SET current_stock = current_stock - ? WHERE id = ? AND tenant_id = ?";
            String sqlReturn = "INSERT INTO expiry_return (batch_id, item_id, quantity, mrp, total_value, " +
                    "vendor_id, credit_note_no, remarks, returned_by, return_date, tenant_id) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

            try (PreparedStatement psBatch = conn.prepareStatement(sqlBatch);
                 PreparedStatement psItem = conn.prepareStatement(sqlItem);
                 PreparedStatement psReturn = conn.prepareStatement(sqlReturn)) {

                int tenantId = TenantContext.getCurrentTenantId();

                for (com.saitech.pos.controller.ExpiryIssueController.ExpiryItem item : items) {
                    // 1. Update batch
                    psBatch.setInt(1, item.getBatchId());
                    psBatch.setInt(2, tenantId);
                    psBatch.addBatch();

                    // 2. Update master
                    psItem.setInt(1, item.getQuantity());
                    psItem.setInt(2, item.getItemId());
                    psItem.setInt(3, tenantId);
                    psItem.addBatch();

                    // 3. Record return
                    BigDecimal itemValue = item.getMrp().multiply(new BigDecimal(item.getQuantity()));
                    psReturn.setInt(1, item.getBatchId());
                    psReturn.setInt(2, item.getItemId());
                    psReturn.setInt(3, item.getQuantity());
                    psReturn.setBigDecimal(4, item.getMrp());
                    psReturn.setBigDecimal(5, itemValue);
                    psReturn.setInt(6, vendorId);
                    psReturn.setString(7, creditNoteNo);
                    psReturn.setString(8, remarks);
                    psReturn.setInt(9, userId);
                    psReturn.setDate(10, java.sql.Date.valueOf(LocalDate.now()));
                    psReturn.setInt(11, tenantId);
                    psReturn.addBatch();
                }

                psBatch.executeBatch();
                psItem.executeBatch();
                psReturn.executeBatch();
            }

            conn.commit();
            return true;
        } catch (SQLException e) {
            if (conn != null) {
                try { conn.rollback(); } catch (SQLException ex) { logger.error("Rollback failed", ex); }
            }
            logger.error("Error processing expiry return", e);
            return false;
        } finally {
            if (conn != null) {
                try { conn.setAutoCommit(true); conn.close(); } catch (SQLException e) {}
            }
        }
    }
}
