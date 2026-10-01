package com.saitech.pos.util;

import com.saitech.pos.model.SalePayment;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

class CashTenderUtilTest {
    @Test
    void calculatesChangeWithoutInflatingCashTender() {
        List<SalePayment> payments = List.of(new SalePayment("Cash", new BigDecimal("100.00"), null, null, null));

        CashTenderUtil.Result result = CashTenderUtil.calculate(payments, new BigDecimal("200.00"));

        assertEquals(new BigDecimal("100.00"), result.cashDue());
        assertEquals(new BigDecimal("200.00"), result.cashReceived());
        assertEquals(new BigDecimal("100.00"), result.changeDue());
        assertNull(CashTenderUtil.validationMessage(result));
    }

    @Test
    void rejectsInsufficientCash() {
        CashTenderUtil.Result result = CashTenderUtil.calculate(
                List.of(new SalePayment("Cash", new BigDecimal("100.00"), null, null, null)),
                new BigDecimal("50.00"));

        assertNotNull(CashTenderUtil.validationMessage(result));
    }

    @Test
    void rejectsCashReceivedWhenTenderHasNoCash() {
        CashTenderUtil.Result result = CashTenderUtil.calculate(
                List.of(new SalePayment("UPI", new BigDecimal("100.00"), null, null, null)),
                new BigDecimal("100.00"));

        assertNotNull(CashTenderUtil.validationMessage(result));
    }
}
