package com.saitech.pos.dao;

import com.saitech.pos.util.SessionManager;
import com.saitech.pos.util.TenantContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

/**
 * strict inventory ledger tracing for all stock movements.
 */
public class InventoryLedgerDAO {
    private static final Logger logger = LoggerFactory.getLogger(InventoryLedgerDAO.class);

    public static final String SQL_INSERT = 
        "INSERT INTO inventory_ledger (item_id, batch_id, variant_id, batch_no, transaction_type, reference_no, quantity_change, user_id, tenant_id, unit_cost, total_value) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";

    /**
     * Binds ledger parameters to a prepared statement created with SQL_INSERT.
     * To be used inside existing DAOs transaction loops via addBatch().
     */
    public static void bindLedgerBatch(PreparedStatement ps, int paramStartIndex, int itemId, String batchNo, 
                                       String transactionType, String referenceNo, int quantityChange, java.math.BigDecimal unitCost) throws SQLException {
        bindLedgerBatch(ps, paramStartIndex, itemId, null, null, batchNo, transactionType, referenceNo, quantityChange, unitCost);
    }

    public static void bindLedgerBatch(PreparedStatement ps, int paramStartIndex, int itemId, Integer batchId,
                                       String batchNo, String transactionType, String referenceNo, 
                                       int quantityChange, java.math.BigDecimal unitCost) throws SQLException {
        bindLedgerBatch(ps, paramStartIndex, itemId, batchId, null, batchNo, transactionType, referenceNo, quantityChange, unitCost);
    }

    public static void bindLedgerBatch(PreparedStatement ps, int paramStartIndex, int itemId, Integer batchId, Integer variantId,
                                       String batchNo, String transactionType, String referenceNo,
                                       int quantityChange, java.math.BigDecimal unitCost) throws SQLException {
        ps.setInt(paramStartIndex++, itemId);
        if (batchId != null && batchId > 0) {
            ps.setInt(paramStartIndex++, batchId);
        } else {
            ps.setNull(paramStartIndex++, Types.INTEGER);
        }
        if (variantId != null && variantId > 0) {
            ps.setInt(paramStartIndex++, variantId);
        } else {
            ps.setNull(paramStartIndex++, Types.INTEGER);
        }
        ps.setString(paramStartIndex++, batchNo);
        ps.setString(paramStartIndex++, transactionType);
        ps.setString(paramStartIndex++, referenceNo);
        ps.setInt(paramStartIndex++, quantityChange);
        if (SessionManager.getCurrentUser() != null) {
            ps.setInt(paramStartIndex++, SessionManager.getCurrentUser().getId());
        } else {
            ps.setNull(paramStartIndex++, Types.INTEGER);
        }
        ps.setInt(paramStartIndex++, TenantContext.getCurrentTenantId());
        
        java.math.BigDecimal cost = unitCost != null ? unitCost : java.math.BigDecimal.ZERO;
        ps.setBigDecimal(paramStartIndex++, cost);
        ps.setBigDecimal(paramStartIndex++, cost.multiply(new java.math.BigDecimal(quantityChange)));
    }

    /**
     * Binds ledger parameters for a variant-only transaction (no specific batch).
     */
    public static void bindLedgerVariant(PreparedStatement ps, int paramStartIndex, int itemId, Integer variantId,
                                         String transactionType, String referenceNo, int quantityChange, java.math.BigDecimal unitCost) throws SQLException {
        bindLedgerBatch(ps, paramStartIndex, itemId, null, variantId, null, transactionType, referenceNo, quantityChange, unitCost);
    }

    /**
     * Safely migrates inventory_ledger rows older than 5 years to the archive table to preserve dashboard performance.
     */
    public static void archiveOldData() {
        String columns = "id, item_id, batch_id, batch_no, transaction_type, reference_no, quantity_change, user_id, tenant_id, created_at";
        String insertSql = "INSERT INTO inventory_ledger_archive (" + columns + ") " +
                          "SELECT " + columns + " FROM inventory_ledger " +
                          "WHERE created_at < CURRENT_TIMESTAMP - INTERVAL '5 years'";
        String deleteSql = "DELETE FROM inventory_ledger WHERE created_at < CURRENT_TIMESTAMP - INTERVAL '5 years'";

        try (Connection conn = com.saitech.pos.util.DatabaseUtil.getConnection()) {
            boolean prev = conn.getAutoCommit();
            conn.setAutoCommit(false);
            try (PreparedStatement insertPs = conn.prepareStatement(insertSql);
                 PreparedStatement deletePs = conn.prepareStatement(deleteSql)) {
                 
                int archived = insertPs.executeUpdate();
                if (archived > 0) {
                    deletePs.executeUpdate();
                    logger.info("Successfully archived {} inventory ledger rows older than 5 years.", archived);
                }
                conn.commit();
            } catch (SQLException e) {
                conn.rollback();
                logger.error("Error during inventory ledger archiving via transaction", e);
            } finally {
                conn.setAutoCommit(prev);
            }
        } catch (SQLException e) {
            logger.error("Connection error during inventory ledger archiving", e);
        }
    }
}
