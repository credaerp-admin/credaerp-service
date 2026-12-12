package com.saitech.pos.service;

import com.saitech.pos.dao.SaleDAO;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleReturn;
import com.saitech.pos.util.DatabaseUtil;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.sql.Connection;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.Mockito.*;

class SaleExchangeServiceTest {

    @Test
    void replacementSaleFailureRollsBackReturnTransaction() throws Exception {
        SaleDAO saleDAO = mock(SaleDAO.class);
        Connection connection = mock(Connection.class);
        SaleReturn returnTransaction = new SaleReturn();
        returnTransaction.setId(7001);
        SaleInvoice replacement = new SaleInvoice();

        when(saleDAO.saveReturnTransaction(connection, returnTransaction, false)).thenReturn(true);
        when(saleDAO.saveSaleTransaction(connection, replacement)).thenReturn(0);

        try (MockedStatic<DatabaseUtil> database = mockStatic(DatabaseUtil.class)) {
            database.when(DatabaseUtil::getConnection).thenReturn(connection);

            assertThrows(RuntimeException.class,
                    () -> new SaleExchangeService(saleDAO).processExchange(returnTransaction, replacement));
        }

        verify(connection).setAutoCommit(false);
        verify(connection).rollback();
        verify(connection, never()).commit();
        verify(saleDAO, never()).saveSale(replacement);
    }
}
