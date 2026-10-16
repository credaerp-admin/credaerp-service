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
     *
     * <p><b>Unit conventions used throughout this method:</b></p>
     * <ul>
     *   <li>{@code item_batch.quantity} / {@code item.current_stock} = <em>base units</em> (e.g. tablets)</li>
     *   <li>{@code item_batch.purchase_rate} / {@code item.purchase_rate} = <em>per-pack rate</em> (e.g. Rs.15/strip)</li>
     *   <li>All financial calculations (GL value, WAC) must use <em>pack count × per-pack rate</em>.</li>
     * </ul>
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
        
        // WAC formula for item.purchase_rate (kept in per-pack units):
        //   new_rate = (existing_packs * existing_rate + new_packs * new_rate)
        //            / (existing_packs + new_packs)
        // Since item.current_stock is in base-units and item.purchase_rate is per-pack,
        // we convert the denominator: existing_packs = existing_current_stock / pack_size.
        // To avoid complex SQL division, we pass pack_count as the WAC qty parameters.
        // See bindParams below.
        String sqlUpdateMasterStock = "UPDATE item SET " +
                "purchase_rate = CASE WHEN COALESCE(current_stock, 0) + ? > 0 THEN ((COALESCE(current_stock, 0) * COALESCE(purchase_rate, 0)) + (? * ?)) / (COALESCE(current_stock, 0) + ?) ELSE ? END, " +
                "current_stock = COALESCE(current_stock, 0) + ?, mrp = COALESCE(NULLIF(?, 0), mrp), " +
                "pack_size = CASE WHEN ? > 1 THEN ? ELSE COALESCE(NULLIF(pack_size, 0), 1) END, " +
                "ratio = CASE WHEN ? > 1 THEN ? ELSE COALESCE(NULLIF(ratio, 0), 1) END WHERE id = ? AND tenant_id = ?";
                
        BigDecimal totalValue = BigDecimal.ZERO;

        try (PreparedStatement psUpdateMaster = conn.prepareStatement(sqlUpdateMasterStock);
             PreparedStatement psLedger = conn.prepareStatement(InventoryLedgerDAO.SQL_INSERT)) {
             
            for (PurchaseItem item : items) {
                // StockEntryController converts user-entered pack-count → base units before calling here.
                // (e.g. user enters 45 strips → controller stores 45×15=675 as item.quantity)
                // item_batch.purchase_rate is the per-PACK rate entered by the user (e.g. Rs.15/strip).
                // Do NOT call getTotalPieces() here — that would double-multiply.
                int totalStockPieces = item.getQuantity();  // base units
                BigDecimal batchRate = item.getPurchaseRate() != null ? item.getPurchaseRate() : BigDecimal.ZERO; // per-pack rate
                
                // Set default effective batch no if not provided
                if (item.getBatchNo() == null || item.getBatchNo().trim().isEmpty()) {
                    item.setBatchNo("OPEN-" + System.currentTimeMillis());
                }
                
                int batchId = purchaseDAO.upsertItemBatch(conn, item, null, tenantId, totalStockPieces, batchRate);
                
                BigDecimal packSize = item.getPackSize();
                if (packSize == null || packSize.compareTo(BigDecimal.ONE) <= 0) {
                    // Defensively look up existing pack_size from DB to avoid wiping it out
                    String q = "SELECT pack_size, ratio, net_content FROM item WHERE id = ? AND tenant_id = ?";
                    try (PreparedStatement psQ = conn.prepareStatement(q)) {
                        psQ.setInt(1, item.getItemId());
                        psQ.setInt(2, tenantId);
                        try (java.sql.ResultSet rsQ = psQ.executeQuery()) {
                            if (rsQ.next()) {
                                BigDecimal dbPs = rsQ.getBigDecimal("pack_size");
                                BigDecimal dbRatio = rsQ.getBigDecimal("ratio");
                                String netContent = rsQ.getString("net_content");
                                if (dbPs != null && dbPs.compareTo(BigDecimal.ONE) > 0) {
                                    packSize = dbPs;
                                } else if (dbRatio != null && dbRatio.compareTo(BigDecimal.ONE) > 0) {
                                    packSize = dbRatio;
                                } else if (netContent != null && !netContent.isBlank()) {
                                    java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+(?:\\.\\d+)?)").matcher(netContent);
                                    if (m.find()) {
                                        try { packSize = new BigDecimal(m.group(1)); } catch (Exception ignored) {}
                                    }
                                }
                            }
                        }
                    } catch (Exception ex) {
                        logger.warn("Could not look up existing pack_size for item {}", item.getItemId(), ex);
                    }
                }
                if (packSize == null || packSize.compareTo(BigDecimal.ONE) < 0) {
                    packSize = BigDecimal.ONE;
                }

                // Pack count = base-units / pack_size  (e.g. 675 tablets / 15 = 45 strips)
                // Financial value = pack_count × per_pack_rate  (e.g. 45 × Rs.15 = Rs.675)
                BigDecimal packCount = new BigDecimal(totalStockPieces)
                        .divide(packSize, 4, java.math.RoundingMode.HALF_UP);

                // Update Master Stock.
                // The WAC formula in SQL uses totalStockPieces (base units) for the current_stock
                // increment but packCount for the financial (rate) weighting, keeping
                // item.purchase_rate in consistent per-pack units.
                //
                // SQL params (13 total):
                //  1 = totalStockPieces  → current_stock += base units
                //  2 = packCount         → WAC numerator: new packs
                //  3 = batchRate         → WAC numerator: new rate per pack
                //  4 = packCount         → WAC denominator: new packs
                //  5 = batchRate         → fallback rate when existing_stock = 0
                //  6 = totalStockPieces  → current_stock increment
                //  7 = mrp
                //  8 = packSize          → case check
                //  9 = packSize          → pack_size value
                // 10 = packSize          → case check
                // 11 = packSize          → ratio value
                // 12 = itemId
                // 13 = tenantId
                int packCountInt = packCount.intValue() > 0 ? packCount.intValue() : 1;
                psUpdateMaster.setInt(1, totalStockPieces);
                psUpdateMaster.setInt(2, packCountInt);
                psUpdateMaster.setBigDecimal(3, batchRate);
                psUpdateMaster.setInt(4, packCountInt);
                psUpdateMaster.setBigDecimal(5, batchRate);
                psUpdateMaster.setInt(6, totalStockPieces);
                psUpdateMaster.setBigDecimal(7, item.getMrp() != null ? item.getMrp() : BigDecimal.ZERO);
                psUpdateMaster.setBigDecimal(8, packSize);
                psUpdateMaster.setBigDecimal(9, packSize);
                psUpdateMaster.setBigDecimal(10, packSize);
                psUpdateMaster.setBigDecimal(11, packSize);
                psUpdateMaster.setInt(12, item.getItemId());
                psUpdateMaster.setInt(13, tenantId);
                
                if (psUpdateMaster.executeUpdate() == 0) {
                    throw new SQLException("Failed to update master stock for item " + item.getItemId());
                }

                // Inventory Ledger (type: OPENING_BALANCE)
                InventoryLedgerDAO.bindLedgerBatch(psLedger, 1, item.getItemId(), batchId, null,
                        item.getBatchNo(), "OPENING_BALANCE", migrationUuid, totalStockPieces, batchRate);
                psLedger.executeUpdate();
                
                // GL value = pack_count × per_pack_rate  (e.g. 45 strips × Rs.15 = Rs.675)
                // NOT base_units × per_pack_rate (that gives 675 × 15 = Rs.10125 — wrong!)
                totalValue = totalValue.add(packCount.multiply(batchRate));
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
