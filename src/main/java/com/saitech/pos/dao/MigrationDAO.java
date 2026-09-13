package com.saitech.pos.dao;

import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;

public class MigrationDAO {
    private static final Logger logger = LoggerFactory.getLogger(MigrationDAO.class);

    /**
     * Safely imports opening stock bypassing GST and Vendor Ledgers.
     * Records to inventory ledger and creates a GL journal for Opening Balance Equity.
     */
    public boolean importOpeningStock(Connection conn, String migrationUuid, List<PurchaseItem> items) throws SQLException {
        if (items == null || items.isEmpty()) return true;
        
        int tenantId = TenantContext.getCurrentTenantId();
        
        // Ensure migration is idempotent
        if (isMigrationProcessed(conn, migrationUuid, tenantId)) {
            logger.warn("Migration UUID {} already processed. Skipping.", migrationUuid);
            return false;
        }

        // We need an instance of PurchaseDAO to reuse UPSERT batch logic, 
        // but we WILL NOT call savePurchase().
        PurchaseDAO purchaseDAO = new PurchaseDAO();
        
        String sqlUpdateMasterStock = "UPDATE item SET " +
                "purchase_rate = CASE WHEN COALESCE(current_stock, 0) + ? > 0 THEN ((COALESCE(current_stock, 0) * COALESCE(purchase_rate, 0)) + (? * ?)) / (COALESCE(current_stock, 0) + ?) ELSE ? END, " +
                "current_stock = COALESCE(current_stock, 0) + ?, mrp = COALESCE(NULLIF(?, 0), mrp), pack_size = ?, ratio = ? WHERE id = ? AND tenant_id = ?";
                
        BigDecimal totalValue = BigDecimal.ZERO;

        try (PreparedStatement psUpdateMaster = conn.prepareStatement(sqlUpdateMasterStock);
             PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {
             
            for (PurchaseItem item : items) {
                // CSV Quantity is already the NET base-unit count (e.g. 750 tablets, not 50 strips).
                // PackSize is set on the item only so billing/selling works correctly (1 strip = 15 tabs).
                // Do NOT call getTotalPieces() here — that would double-multiply.
                int totalStockPieces = item.getQuantity();
                BigDecimal batchRate = item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO;
                
                // Set default effective batch no if not provided
                if (item.getBatchNo() == null || item.getBatchNo().trim().isEmpty()) {
                    item.setBatchNo("OPEN-" + System.currentTimeMillis());
                }
                
                int batchId = purchaseDAO.upsertItemBatch(conn, item, null, tenantId, totalStockPieces, batchRate);
                
                BigDecimal packSize = item.getPackSize() != null && item.getPackSize().compareTo(BigDecimal.ZERO) > 0 ? item.getPackSize() : BigDecimal.ONE;

                // Update Master Stock
                psUpdateMaster.setInt(1, totalStockPieces);
                psUpdateMaster.setInt(2, totalStockPieces);
                psUpdateMaster.setBigDecimal(3, batchRate);
                psUpdateMaster.setInt(4, totalStockPieces);
                psUpdateMaster.setBigDecimal(5, batchRate);
                psUpdateMaster.setInt(6, totalStockPieces);
                psUpdateMaster.setBigDecimal(7, item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                psUpdateMaster.setBigDecimal(8, packSize);
                psUpdateMaster.setBigDecimal(9, packSize);
                psUpdateMaster.setInt(10, item.getItemId());
                psUpdateMaster.setInt(11, tenantId);
                
                if (psUpdateMaster.executeUpdate() == 0) {
                    throw new SQLException("Failed to update master stock for item " + item.getItemId());
                }

                // Inventory Ledger (type: OPENING_BALANCE)
                InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(), batchId, null,
                        item.getBatchNo(), "OPENING_BALANCE", migrationUuid, totalStockPieces, batchRate);
                psLedger.executeUpdate();
                
                totalValue = totalValue.add(batchRate.multiply(new BigDecimal(totalStockPieces)));
            }
        }
        
        // Post GL Entry (Debit Inventory, Credit Opening Balance Equity)
        postOpeningStockVoucher(conn, migrationUuid, totalValue, tenantId);
        
        // Log successful job
        recordMigrationJob(conn, migrationUuid, "OPENING_STOCK", "COMPLETED", items.size(), totalValue, tenantId);
        
        return true;
    }
    
    private void postOpeningStockVoucher(Connection conn, String migrationUuid, BigDecimal totalValue, int tenantId) throws SQLException {
        if (totalValue.compareTo(BigDecimal.ZERO) <= 0) return;
        
        // Fetch account IDs
        int inventoryAccId = getGlAccountId(conn, tenantId, "INVENTORY_ASSET");
        int equityAccId = getGlAccountId(conn, tenantId, "OPENING_BALANCE_EQUITY");
        
        if (inventoryAccId == 0 || equityAccId == 0) {
            logger.warn("GL Accounts for opening stock not found. Skipping voucher.");
            return;
        }
        
        String vSql = "INSERT INTO gl_voucher (tenant_id, voucher_date, voucher_type, narration, source_module, source_id, reference_no, status) VALUES (?, CURRENT_DATE, 'JOURNAL', 'Opening Stock Migration', 'MIGRATION', ?, ?, 'POSTED')";
        try (PreparedStatement ps = conn.prepareStatement(vSql, Statement.RETURN_GENERATED_KEYS)) {
            ps.setInt(1, tenantId);
            ps.setInt(2, Math.abs(migrationUuid.hashCode()));
            ps.setString(3, migrationUuid);
            ps.executeUpdate();
            
            int voucherId = 0;
            try (var rs = ps.getGeneratedKeys()) {
                if (rs.next()) voucherId = rs.getInt(1);
            }
            
            if (voucherId > 0) {
                String lSql = "INSERT INTO gl_voucher_line (tenant_id, voucher_id, line_no, account_id, debit, credit) VALUES (?, ?, ?, ?, ?, ?)";
                try (PreparedStatement psLine = conn.prepareStatement(lSql)) {
                    // Debit Inventory Asset
                    psLine.setInt(1, tenantId);
                    psLine.setInt(2, voucherId);
                    psLine.setInt(3, 1); // line_no 1
                    psLine.setInt(4, inventoryAccId);
                    psLine.setBigDecimal(5, totalValue);
                    psLine.setBigDecimal(6, BigDecimal.ZERO);
                    psLine.addBatch();
                    
                    // Credit Opening Balance Equity
                    psLine.setInt(1, tenantId);
                    psLine.setInt(2, voucherId);
                    psLine.setInt(3, 2); // line_no 2
                    psLine.setInt(4, equityAccId);
                    psLine.setBigDecimal(5, BigDecimal.ZERO);
                    psLine.setBigDecimal(6, totalValue);
                    psLine.addBatch();
                    
                    psLine.executeBatch();
                }
            }
        }
    }
    
    private int getGlAccountId(Connection conn, int tenantId, String code) throws SQLException {
        String sql = "SELECT id FROM gl_account WHERE code = ? AND tenant_id = ?";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, code);
            ps.setInt(2, tenantId);
            try (var rs = ps.executeQuery()) {
                if (rs.next()) return rs.getInt(1);
            }
        }
        return 0;
    }
    
    private boolean isMigrationProcessed(Connection conn, String uuid, int tenantId) throws SQLException {
        String sql = "SELECT 1 FROM migration_job WHERE migration_uuid = ? AND tenant_id = ? AND status = 'COMPLETED'";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setString(1, uuid);
            ps.setInt(2, tenantId);
            try (var rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }
    
    private void recordMigrationJob(Connection conn, String uuid, String type, String status, int count, BigDecimal value, int tenantId) throws SQLException {
        String sql = "INSERT INTO migration_job (tenant_id, migration_uuid, job_type, status, records_processed, total_value, completed_at) VALUES (?, ?, ?, ?, ?, ?, CURRENT_TIMESTAMP)";
        try (PreparedStatement ps = conn.prepareStatement(sql)) {
            ps.setInt(1, tenantId);
            ps.setString(2, uuid);
            ps.setString(3, type);
            ps.setString(4, status);
            ps.setInt(5, count);
            ps.setBigDecimal(6, value);
            ps.executeUpdate();
        }
    }
}
