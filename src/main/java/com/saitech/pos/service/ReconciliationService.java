package com.saitech.pos.service;

import com.saitech.pos.dao.ItemDAO;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.JdbcUtil;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;

public class ReconciliationService {
    private static final Logger logger = LoggerFactory.getLogger(ReconciliationService.class);
    private final ItemDAO itemDAO = new ItemDAO();

    public static class ReconciliationDiscrepancy {
        public int batchId;
        public int itemId;
        public String itemName;
        public String batchNo;
        public int currentBatchStock;
        public int ledgerStock;

        public ReconciliationDiscrepancy(int batchId, int itemId, String itemName, String batchNo, int currentBatchStock, int ledgerStock) {
            this.batchId = batchId;
            this.itemId = itemId;
            this.itemName = itemName;
            this.batchNo = batchNo;
            this.currentBatchStock = currentBatchStock;
            this.ledgerStock = ledgerStock;
        }
    }

    /**
     * Finds discrepancies between item_batch quantities and the inventory_ledger sum.
     */
    public List<ReconciliationDiscrepancy> findDiscrepancies() {
        List<ReconciliationDiscrepancy> discrepancies = new ArrayList<>();
        int tenantId = TenantContext.getCurrentTenantId();

        String sql = "SELECT ib.id as batch_id, ib.item_id, i.name as item_name, ib.batch_no, ib.quantity as current_stock, " +
                     "COALESCE((SELECT SUM(il.quantity_change) FROM inventory_ledger il WHERE il.batch_id = ib.id), 0) as ledger_stock " +
                     "FROM item_batch ib " +
                     "JOIN item i ON ib.item_id = i.id " +
                     "WHERE ib.tenant_id = ? " +
                     "AND ib.quantity != COALESCE((SELECT SUM(il.quantity_change) FROM inventory_ledger il WHERE il.batch_id = ib.id), 0)";

        try (Connection conn = DatabaseUtil.getConnection();
             PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    discrepancies.add(new ReconciliationDiscrepancy(
                            rs.getInt("batch_id"),
                            rs.getInt("item_id"),
                            rs.getString("item_name"),
                            rs.getString("batch_no"),
                            rs.getInt("current_stock"),
                            rs.getInt("ledger_stock")
                    ));
                }
            }
        } catch (SQLException e) {
            logger.error("Error finding stock discrepancies", e);
        }
        return discrepancies;
    }

    /**
     * Auto-corrects discrepancies by bringing item_batch quantity in line with the ledger.
     */
    public boolean autoCorrectDiscrepancies(int userId) {
        List<ReconciliationDiscrepancy> discrepancies = findDiscrepancies();
        if (discrepancies.isEmpty()) {
            return true;
        }

        List<com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem> adjustments = new ArrayList<>();
        for (ReconciliationDiscrepancy d : discrepancies) {
            com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem item = new com.saitech.pos.controller.StockAdjustmentController.AdjustmentItem();
            item.setBatchId(d.batchId);
            item.setItemId(d.itemId);
            item.setBatchNo(d.batchNo);
            item.setSystemStock(d.currentBatchStock);
            item.setPhysicalStock(d.ledgerStock); // We force it to the ledger's true value
            item.setDifference(d.ledgerStock - d.currentBatchStock);
            adjustments.add(item);
        }

        return itemDAO.saveStockAdjustments(adjustments, "System Ledger Auto-Reconciliation", "RECONCILE-" + System.currentTimeMillis(), userId);
    }
}
