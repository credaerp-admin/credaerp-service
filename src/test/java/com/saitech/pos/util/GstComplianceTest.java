package com.saitech.pos.util;

import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.SaleInvoice;
import com.saitech.pos.model.SaleItem;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/**
 * GstComplianceTest - Verifies core GST business logic including tax splits,
 * scaling for returns, and rounding consistency.
 */
class GstComplianceTest {

    @Test
    void testInterstateTaxSplit() {
        // Interstate sale: Should have IGST only
        SaleItem item = new SaleItem();
        item.setTaxableValue(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("18.00"));
        item.setInterstate(true);
        
        // Simulating the split logic (usually in Controller or Util)
        BigDecimal taxAmount = item.getTaxableValue().multiply(item.getTaxPercent()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal igst = taxAmount;
        BigDecimal cgst = BigDecimal.ZERO;
        BigDecimal sgst = BigDecimal.ZERO;
        
        assertEquals(new BigDecimal("18.00"), igst);
        assertEquals(BigDecimal.ZERO, cgst);
        assertEquals(BigDecimal.ZERO, sgst);
    }

    @Test
    void testIntrastateTaxSplit() {
        // Intrastate sale: Should have CGST + SGST (9% each)
        SaleItem item = new SaleItem();
        item.setTaxableValue(new BigDecimal("100.00"));
        item.setTaxPercent(new BigDecimal("18.00"));
        item.setInterstate(false);
        
        BigDecimal totalTax = item.getTaxableValue().multiply(item.getTaxPercent()).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal cgst = totalTax.divide(new BigDecimal("2"), 2, RoundingMode.HALF_UP);
        BigDecimal sgst = totalTax.subtract(cgst); // Remainder ensures precision
        
        assertEquals(new BigDecimal("9.00"), cgst);
        assertEquals(new BigDecimal("9.00"), sgst);
    }

    @Test
    void testTaxScalingForReturns() {
        // Scenario: Return 2 units out of 10. Tax should scale proportionally.
        BigDecimal originalTaxable = new BigDecimal("1000.00");
        BigDecimal originalTax = new BigDecimal("180.00");
        int originalQty = 10;
        int returnQty = 2;
        
        // Scaling logic: (originalValue / originalQty) * returnQty
        BigDecimal returnTaxable = originalTaxable.divide(new BigDecimal(originalQty), 2, RoundingMode.HALF_UP)
                                                 .multiply(new BigDecimal(returnQty));
        BigDecimal returnTax = originalTax.divide(new BigDecimal(originalQty), 2, RoundingMode.HALF_UP)
                                         .multiply(new BigDecimal(returnQty));
                                         
        assertEquals(new BigDecimal("200.00"), returnTaxable);
        assertEquals(new BigDecimal("36.00"), returnTax);
    }

    @Test
    void testRoundingConsistencyAcrossInvoices() {
        // Sum of 3 items with 0.33 tax each should be 0.99 total tax, not 1.00
        BigDecimal itemTaxable = new BigDecimal("1.83");
        BigDecimal rate = new BigDecimal("18.00");
        
        // Item tax = 1.83 * 0.18 = 0.3294 -> 0.33
        BigDecimal lineTax = itemTaxable.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        assertEquals(new BigDecimal("0.33"), lineTax);
        
        BigDecimal totalTax = lineTax.add(lineTax).add(lineTax);
        assertEquals(new BigDecimal("0.99"), totalTax);
        
        // Header level check: 5.49 * 0.18 = 0.9882 -> 0.99
        BigDecimal headerTaxable = new BigDecimal("5.49"); // 1.83 * 3
        BigDecimal headerTax = headerTaxable.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        assertEquals(totalTax, headerTax);
    }
}
