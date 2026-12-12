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
        this(new SaleDAO());
    }

    /** Visible for transaction-boundary tests and controlled service wiring. */
    SaleExchangeService(SaleDAO saleDAO) {
        this.saleDAO = saleDAO;
    }

    /**
     * Executes the exchange workflow:
     * 1. Creates a credit note (SaleReturn) for the returned items.
     * 2. Creates a new sales invoice (SaleInvoice) for the issued items.
     * 3. Links the two transactions.
     */
    public ExchangeResult processExchange(SaleReturn returnTransaction, SaleInvoice newSaleTransaction) throws Exception {
        try (Connection exchangeConn = DatabaseUtil.getConnection()) {
            exchangeConn.setAutoCommit(false);
            try {
                // 1. Save Return (Credit Note)
                boolean returnSaved = saleDAO.saveReturnTransaction(exchangeConn, returnTransaction, false);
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
                int newSaleId = saleDAO.saveSaleTransaction(exchangeConn, newSaleTransaction);
                if (newSaleId <= 0) {
                    throw new RuntimeException("Return was created (ID: " + returnTransaction.getId() + ") but new sale failed to save.");
                }
                newSaleTransaction.setId(newSaleId);

                // ── Statutory register: void original H1/X entries, post new ones ──
                int userId = SessionManager.getCurrentUser() != null
                        ? SessionManager.getCurrentUser().getId() : 1;
                ScheduledDrugRegisterService.postExchangeEntries(
                        exchangeConn, newSaleTransaction, newSaleId,
                        returnTransaction.getSalesId(), userId);
                exchangeConn.commit();
                SaleDAO.invalidateSaleCachesAfterCommit();

                logger.info("Successfully processed exchange. Return ID: {}, New Sale ID: {}",
                        returnTransaction.getId(), newSaleId);
                return new ExchangeResult(returnTransaction, newSaleTransaction);
            } catch (Exception e) {
                try {
                    exchangeConn.rollback();
                } catch (Exception rollbackError) {
                    e.addSuppressed(rollbackError);
                }
                throw e;
            }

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
