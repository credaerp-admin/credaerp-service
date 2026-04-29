package com.saitech.pos.service;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
                // ArogyaPOS DAOs manage their own connections, so we throw to alert the user.
                throw new RuntimeException("Return was created (ID: " + returnTransaction.getId() + ") but new sale failed to save.");
            }
            newSaleTransaction.setId(newSaleId);

            logger.info("Successfully processed exchange. Return ID: {}, New Sale ID: {}", returnTransaction.getId(), newSaleId);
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
