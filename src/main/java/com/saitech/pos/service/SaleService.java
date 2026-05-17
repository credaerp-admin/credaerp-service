package com.saitech.pos.service;

import com.saitech.pos.dao.*;
import com.saitech.pos.model.*;
import com.saitech.pos.util.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.Connection;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * Service class responsible for orchestrating Sale transactions.
 * Extracted from SaleDAO to enforce Single Responsibility and clean transaction boundaries.
 */
public class SaleService {
    private static final Logger logger = LoggerFactory.getLogger(SaleService.class);

    private final SaleDAO saleDAO = new SaleDAO();
    private final CustomerLedgerDAO customerLedgerDAO = new CustomerLedgerDAO();
    private final AuditDAO auditDAO = new AuditDAO();

    /**
     * Processes a new sale, coordinating stock deduction, ledger updates, and audit logging.
     * Guarantees Atomicity using a manual JDBC transaction.
     */
    public int processSale(SaleInvoice invoice, boolean printRequested) {
        if (invoice == null || invoice.getItems() == null || invoice.getItems().isEmpty()) {
            logger.warn("Validation failed: invoice must have at least one item.");
            return 0;
        }

        // Delegate transaction orchestration
        try (Connection conn = DatabaseUtil.getConnection()) {
            boolean originalAutoCommit = conn.getAutoCommit();
            conn.setAutoCommit(false);

            try {
                int invoiceId = saleDAO.saveSaleTransaction(conn, invoice);

                if (invoiceId <= 0) {
                    conn.rollback();
                    return 0;
                }

                conn.commit();

                // Post-commit async notifications
                try (Statement notifyStmt = conn.createStatement()) {
                    notifyStmt.execute("NOTIFY dashboard_refresh");
                } catch (Exception e) {
                    logger.warn("pg_notify failed: {}", e.getMessage());
                }

                invoice.setId(invoiceId);

                // Publish Event to UI
                com.saitech.pos.util.EventBus.publish(new com.saitech.pos.event.SaleCompletedEvent(invoiceId, invoice.getNetAmount(), invoice));

                // Cache Invalidation
                com.saitech.pos.util.DashboardCache.invalidate(TenantContext.getCurrentTenantId());
                com.saitech.pos.util.QueryResultCache.getInstance().invalidateTenant(TenantContext.getCurrentTenantId());

                return invoiceId;

            } catch (Throwable t) {
                logger.error("Critical error orchestrating sale invoice", t);
                conn.rollback();
                return 0;
            } finally {
                conn.setAutoCommit(originalAutoCommit);
            }
        } catch (SQLException e) {
            logger.error("Failed to obtain database connection for sale", e);
            return 0;
        }
    }
}
