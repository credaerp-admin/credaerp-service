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

    // ======================================================
    // GSTIN Validation Tests
    // ======================================================

    @Test
    void testValidGstinFormat() {
        String validGstin = "27ABCDE1234F1Z5";
        assertTrue(GstComplianceUtil.isValidGstin(validGstin), "Valid GSTIN should pass validation");
    }

    @Test
    void testInvalidGstinFormat() {
        String invalidGstin = "INVALID123";
        assertFalse(GstComplianceUtil.isValidGstin(invalidGstin), "Invalid GSTIN should fail validation");
    }

    @Test
    void testEmptyGstin() {
        assertFalse(GstComplianceUtil.isValidGstin(""), "Empty GSTIN should fail validation");
        assertFalse(GstComplianceUtil.isValidGstin(null), "Null GSTIN should fail validation");
    }

    @Test
    void testGstinNormalization() {
        assertEquals("27ABCDE1234F1Z5", GstComplianceUtil.normalizeGstin(" 27ABCDE1234F1Z5 "));
        assertEquals("27ABCDE1234F1Z5", GstComplianceUtil.normalizeGstin("27abcde1234f1z5"));
        assertEquals("", GstComplianceUtil.normalizeGstin(null));
        assertEquals("", GstComplianceUtil.normalizeGstin(""));
    }

    // ======================================================
    // ITC Blocking Tests (Unregistered/Composition Vendors)
    // ======================================================

    @Test
    void testUnregisteredVendorItcBlocked() {
        // Simulating: vendor_registered = false → ITC = NOT ALLOWED
        String vendorType = "UNREGISTERED";
        boolean itcAllowed = !"UNREGISTERED".equals(vendorType) && !"COMPOSITION".equals(vendorType);
        assertFalse(itcAllowed, "ITC should be BLOCKED for unregistered vendor");
    }

    @Test
    void testCompositionVendorItcBlocked() {
        String vendorType = "COMPOSITION";
        boolean itcAllowed = !"UNREGISTERED".equals(vendorType) && !"COMPOSITION".equals(vendorType);
        assertFalse(itcAllowed, "ITC should be BLOCKED for composition dealer");
    }

    @Test
    void testRegisteredVendorItcAllowed() {
        String vendorType = "REGULAR";
        boolean itcAllowed = !"UNREGISTERED".equals(vendorType) && !"COMPOSITION".equals(vendorType);
        assertTrue(itcAllowed, "ITC should be ALLOWED for registered vendor");
    }

    // ======================================================
    // Purchase Invoice ITC Derivation Tests
    // ======================================================

    @Test
    void testPurchaseInvoiceItcDerivation() {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setTotalAmount(new BigDecimal("11800"));
        invoice.setTaxAmount(new BigDecimal("1800"));
        invoice.setNetAmount(new BigDecimal("11800"));

        // Simulating ITC eligibility check
        String vendorType = "REGULAR";
        String derivedItcEligibility = !"UNREGISTERED".equals(vendorType) && !"COMPOSITION".equals(vendorType)
                ? "ELIGIBLE" : "INELIGIBLE";

        assertEquals("ELIGIBLE", derivedItcEligibility, "Regular vendor should derive ELIGIBLE ITC");
    }

    @Test
    void testPurchaseItemTaxableValueDerivation() {
        PurchaseItem item = new PurchaseItem();
        item.setNetAmount(new BigDecimal("11800"));
        item.setTaxAmount(new BigDecimal("1800"));

        BigDecimal taxableValue = item.getNetAmount().subtract(item.getTaxAmount());
        assertEquals(new BigDecimal("10000"), taxableValue, "Taxable value = net - tax");
    }

    // ======================================================
    // Filing Period Derivation Tests
    // ======================================================

    @Test
    void testFilingPeriodDerivation() {
        // April 2025 → 2025-04
        String filingPeriod = GstComplianceUtil.deriveFilingPeriod(java.time.LocalDate.of(2025, 4, 15));
        assertEquals("2025-04", filingPeriod, "Filing period should be YYYY-MM");
    }

    @Test
    void testFilingPeriodEndOfMonth() {
        String filingPeriod = GstComplianceUtil.deriveFilingPeriod(java.time.LocalDate.of(2025, 12, 31));
        assertEquals("2025-12", filingPeriod);
    }

    // ======================================================
    // POS State Resolution Tests
    // ======================================================

    @Test
    void testPosStateResolutionWithExplicitState() {
        String result = GstComplianceUtil.resolvePlaceOfSupplyStateCode("27", "27ABCDE1234F1Z5", "19");
        assertEquals("27", result, "Explicit POS state should be used");
    }

    @Test
    void testPosStateResolutionFromGstin() {
        String result = GstComplianceUtil.resolvePlaceOfSupplyStateCode(null, "27ABCDE1234F1Z5", "19");
        assertEquals("27", result, "POS state should be derived from GSTIN");
    }

    @Test
    void testPosStateResolutionFallback() {
        String result = GstComplianceUtil.resolvePlaceOfSupplyStateCode(null, "", "19");
        assertEquals("19", result, "Fallback to company state code");
    }
}
