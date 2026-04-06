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
        "INSERT INTO inventory_ledger (item_id, batch_id, batch_no, transaction_type, reference_no, quantity_change, user_id, tenant_id) " +
        "VALUES (?, ?, ?, ?, ?, ?, ?, ?)";

    /**
     * Binds ledger parameters to a prepared statement created with SQL_INSERT.
     * To be used inside existing DAOs transaction loops via addBatch().
     */
    public static void bindLedgerBatch(PreparedStatement ps, int paramStartIndex, int itemId, String batchNo, 
                                       String transactionType, String referenceNo, int quantityChange) throws SQLException {
        bindLedgerBatch(ps, paramStartIndex, itemId, null, batchNo, transactionType, referenceNo, quantityChange);
    }

    public static void bindLedgerBatch(PreparedStatement ps, int paramStartIndex, int itemId, Integer batchId,
                                       String batchNo, String transactionType, String referenceNo,
                                       int quantityChange) throws SQLException {
        ps.setInt(paramStartIndex++, itemId);
        if (batchId != null && batchId > 0) {
            ps.setInt(paramStartIndex++, batchId);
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
        ps.setInt(paramStartIndex, TenantContext.getCurrentTenantId());
    }
}
