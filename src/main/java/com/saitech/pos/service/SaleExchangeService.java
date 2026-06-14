package com.saitech.pos.service;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.service.ScheduledDrugRegisterService;
import com.saitech.pos.util.DatabaseUtil;
import com.saitech.pos.util.SessionManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.sql.Connection;

public class SaleExchangeService {
    private static final Logger logger = LoggerFactory.getLogger(SaleExchangeService.class);
    private final SaleDAO saleDAO;

    public SaleExchangeService() {
        this.saleDAO = new SaleDAO();
    }

    /**
     * Executes the exchange workflow:
     * 1. Creates a credit note (SaleReturn) for the returned items.
     * 2. Creates a new sales invoice (SaleInvoice) for the issued items.
     * 3. Links the two transactions.
     */
    public ExchangeResult processExchange(SaleReturn returnTransaction, SaleInvoice newSaleTransaction) throws Exception {
        try {
            // 1. Save Return (Credit Note)
            boolean returnSaved = saleDAO.saveReturn(returnTransaction, false);
            if (!returnSaved || returnTransaction.getId() <= 0) {
                throw new RuntimeException("Failed to save return transaction.");
            }

            // 2. Link new sale to the exchange
            newSaleTransaction.setExchangeLinkedInvoiceId(returnTransaction.getId());
            // Carry over the customer from return if not set
            if (newSaleTransaction.getCustomerId() <= 0 && returnTransaction.getCustomerId() > 0) {
                newSaleTransaction.setCustomerId(returnTransaction.getCustomerId());
            }

            // 3. Save New Sale
            int newSaleId = saleDAO.saveSale(newSaleTransaction);
            if (newSaleId <= 0) {
                // Warning: In a fully ACID system we would rollback the return here.
                // CredaERP DAOs manage their own connections, so we throw to alert the user.
                throw new RuntimeException("Return was created (ID: " + returnTransaction.getId() + ") but new sale failed to save.");
            }
            newSaleTransaction.setId(newSaleId);

            // ── Statutory register: void original H1/X entries, post new ones ──
            // Must be done inside a shared connection for atomicity.
            // SaleDAO manages its own connections, so we use a best-effort
            // post-commit register update here, logging failures clearly.
            try (Connection regConn = DatabaseUtil.getConnection()) {
                regConn.setAutoCommit(false);
                try {
                    int userId = SessionManager.getCurrentUser() != null
                            ? SessionManager.getCurrentUser().getId() : 1;
                    ScheduledDrugRegisterService.postExchangeEntries(
                            regConn, newSaleTransaction, newSaleId,
                            returnTransaction.getSalesId(), userId);
                    regConn.commit();
                } catch (Exception regEx) {
                    regConn.rollback();
                    logger.error("COMPLIANCE ALERT: Exchange register entries failed for new sale ID {} " +
                            "(original invoice: {}). Manual correction required.",
                            newSaleId, returnTransaction.getSalesId(), regEx);
                }
            }

            logger.info("Successfully processed exchange. Return ID: {}, New Sale ID: {}",
                    returnTransaction.getId(), newSaleId);
            return new ExchangeResult(returnTransaction, newSaleTransaction);

        } catch (Exception e) {
            logger.error("Error processing exchange", e);
            throw e;
        }
    }

    public static class ExchangeResult {
        public final SaleReturn saleReturn;
        public final SaleInvoice saleInvoice;

        public ExchangeResult(SaleReturn saleReturn, SaleInvoice saleInvoice) {
            this.saleReturn = saleReturn;
            this.saleInvoice = saleInvoice;
        }
    }
}
