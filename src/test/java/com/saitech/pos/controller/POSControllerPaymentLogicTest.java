package com.saitech.pos.controller;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.assertEquals;

class POSControllerPaymentLogicTest {

    @Test
    void computeInvoiceNetAmountIgnoresAdvanceOrderPrepayment() {
        assertEquals(new BigDecimal("80.00"), POSController.computeInvoiceNetAmount(
                new BigDecimal("80.00"), BigDecimal.ZERO, BigDecimal.ZERO));
        assertEquals(new BigDecimal("75.00"), POSController.computeInvoiceNetAmount(
                new BigDecimal("80.00"), new BigDecimal("5.00"), BigDecimal.ZERO));
    }

    @Test
    void resetBillStateClearsActiveAdvanceAmount() throws Exception {
        POSController controller = new POSController();

        Field advanceField = POSController.class.getDeclaredField("activeAdvanceAmountPaid");
        advanceField.setAccessible(true);
        advanceField.set(controller, new BigDecimal("20.00"));

        Method resetBillState = POSController.class.getDeclaredMethod("resetBillState");
        resetBillState.setAccessible(true);
        resetBillState.invoke(controller);

        assertEquals(BigDecimal.ZERO, advanceField.get(controller));
    }
}
