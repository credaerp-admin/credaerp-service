package com.saitech.pos.service;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.Vendor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Comprehensive GST Compliance Test Suite
 *
 * Tests all 6 mandatory scenarios:
 * 1. Registered vendor purchase → ITC allowed
 * 2. Unregistered vendor purchase → ITC blocked
 * 3. RCM applicable case → appears in 3B
 * 4. Composition vendor → no ITC
 * 5. B2C sales → appears in B2CS
 * 6. GST disabled user → no GST flow triggered
 */
class GstComplianceServiceTest {

    private GstComplianceService service;
    private CompanySettings settings;

    @BeforeEach
    void setUp() {
        service = new GstComplianceService();
        settings = new CompanySettings();
        settings.setGstRegistered(true);
        settings.setGstModeEnabled(true);
        settings.setRcmEnabled(true);
        settings.setAutoBlockCompositionItc(true);
        settings.setStateCode("19"); // West Bengal
    }

    // ======================================================
    // SCENARIO 1: Registered Vendor Purchase → ITC Allowed
    // ======================================================
    @Nested
    @DisplayName("Scenario 1: Registered Vendor - ITC Allowed")
    class RegisteredVendorITC {

        @Test
        @DisplayName("Regular registered vendor should allow ITC")
        void testRegularVendorItcAllowed() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            boolean itcEligible = service.determineItcEligibility(vendor, false);

            assertTrue(itcEligible, "ITC should be ALLOWED for registered vendor");
            assertEquals("REGULAR", service.resolveVendorType(vendor));
            assertNull(service.getItcBlockedReason(vendor), "No ITC block reason for registered vendor");
        }

        @Test
        @DisplayName("SEZ vendor should allow ITC")
        void testSezVendorItcAllowed() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "SEZ", "SEZ");

            boolean itcEligible = service.determineItcEligibility(vendor, false);

            assertTrue(itcEligible, "ITC should be ALLOWED for SEZ vendor");
            assertEquals("SEZ", service.resolveVendorType(vendor));
        }

        @Test
        @DisplayName("Purchase invoice should have correct compliance defaults")
        void testPurchaseInvoiceComplianceDefaults() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-001", new BigDecimal("10000"),
                    new BigDecimal("1800"), false);
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            service.applyComplianceDefaults(invoice, vendor, settings);

            assertTrue(invoice.isGstApplicable(), "GST should be applicable");
            assertTrue(invoice.isItcEligible(), "ITC should be eligible");
            assertFalse(invoice.isRcmApplicable(), "RCM should not apply for regular vendor");
            assertEquals("ELIGIBLE", invoice.getItcEligibility());
            assertNull(invoice.getItcBlockedReason(), "No block reason for registered vendor");
            assertEquals("27ABCDE1234F1Z5", invoice.getVendorGstinAtEntry());
            assertEquals("REGULAR", invoice.getVendorTypeAtEntry());
        }

        @Test
        @DisplayName("GSTR-3B reporting class should be ITC_AVAILABLE for regular purchase")
        void testGstr3bReportingClassRegular() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-001", new BigDecimal("10000"),
                    new BigDecimal("1800"), false);
            invoice.setItcEligible(true);
            invoice.setItcEligibility("ELIGIBLE");

            String reportClass = service.getGstr3bReportingClass(invoice);

            assertEquals("ITC_AVAILABLE", reportClass, "Should be reported in 4(A)(5) itc_avl");
        }
    }

    // ======================================================
    // SCENARIO 2: Unregistered Vendor Purchase → ITC Blocked
    // ======================================================
    @Nested
    @DisplayName("Scenario 2: Unregistered Vendor - ITC Blocked")
    class UnregisteredVendorITC {

        @Test
        @DisplayName("Vendor without GSTIN should block ITC")
        void testUnregisteredVendorItcBlocked() {
            Vendor vendor = createVendor(null, "UNREGISTERED", "UNREGISTERED");

            boolean itcEligible = service.determineItcEligibility(vendor, false);

            assertFalse(itcEligible, "ITC should be BLOCKED for unregistered vendor");
            assertEquals("UNREGISTERED", service.resolveVendorType(vendor));
            assertNotNull(service.getItcBlockedReason(vendor), "Should have ITC block reason");
            assertTrue(service.getItcBlockedReason(vendor).contains("unregistered"),
                    "Block reason should mention unregistered");
        }

        @Test
        @DisplayName("Vendor with empty GSTIN should block ITC")
        void testEmptyGstinVendorItcBlocked() {
            Vendor vendor = createVendor("", "UNREGISTERED", "UNREGISTERED");

            boolean itcEligible = service.determineItcEligibility(vendor, false);

            assertFalse(itcEligible, "ITC should be BLOCKED for empty GSTIN vendor");
        }

        @Test
        @DisplayName("Purchase from unregistered vendor should have ITC blocked")
        void testPurchaseInvoiceItcBlocked() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-002", new BigDecimal("10000"),
                    new BigDecimal("1800"), false);
            Vendor vendor = createVendor(null, "UNREGISTERED", "UNREGISTERED");

            service.applyComplianceDefaults(invoice, vendor, settings);

            assertFalse(invoice.isGstApplicable(), "GST applicability depends on buyer");
            assertFalse(invoice.isItcEligible(), "ITC must NOT be eligible");
            assertEquals("INELIGIBLE", invoice.getItcEligibility());
            assertNotNull(invoice.getItcBlockedReason(), "Should have block reason");
        }

        @Test
        @DisplayName("GSTR-3B reporting class should be ITC_INELIGIBLE")
        void testGstr3bReportingClassIneligible() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-002", new BigDecimal("10000"),
                    new BigDecimal("1800"), false);
            invoice.setItcEligible(false);
            invoice.setItcEligibility("INELIGIBLE");

            String reportClass = service.getGstr3bReportingClass(invoice);

            assertEquals("ITC_INELIGIBLE", reportClass, "Should be reported in 4(D) itc_inelg");
        }

        @Test
        @DisplayName("Items should inherit ITC ineligibility")
        void testItemsInheritItcIneligibility() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-002", new BigDecimal("10000"),
                    new BigDecimal("1800"), false);
            PurchaseItem item1 = new PurchaseItem();
            PurchaseItem item2 = new PurchaseItem();
            invoice.setItems(Arrays.asList(item1, item2));
            Vendor vendor = createVendor(null, "UNREGISTERED", "UNREGISTERED");

            service.applyComplianceDefaults(invoice, vendor, settings);

            for (PurchaseItem item : invoice.getItems()) {
                assertEquals("INELIGIBLE", item.getItcEligibility(),
                        "Each item should inherit ITC ineligibility");
            }
        }
    }

    // ======================================================
    // SCENARIO 3: RCM Applicable Case → Appears in 3B
    // ======================================================
    @Nested
    @DisplayName("Scenario 3: RCM Applicable - Reported in GSTR-3B")
    class RcmApplicableCase {

        @Test
        @DisplayName("RCM should apply for goods transport agency category")
        void testRcmForGoodsTransport() {
            Vendor vendor = createVendor(null, "UNREGISTERED", "UNREGISTERED");

            boolean rcmApplicable = service.determineRcmApplicability(vendor, "goods_transport_agency", settings);

            assertTrue(rcmApplicable, "RCM should apply for goods transport agency");
        }

        @Test
        @DisplayName("RCM should apply for legal services")
        void testRcmForLegalServices() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            boolean rcmApplicable = service.determineRcmApplicability(vendor, "legal_services", settings);

            assertTrue(rcmApplicable, "RCM should apply for legal services");
        }

        @Test
        @DisplayName("RCM should NOT apply for unregistered vendor outside notified categories")
        void testRcmNotApplicableForGeneralPurchase() {
            Vendor vendor = createVendor(null, "UNREGISTERED", "UNREGISTERED");

            boolean rcmApplicable = service.determineRcmApplicability(vendor, "general_goods", settings);

            assertFalse(rcmApplicable, "RCM should NOT apply for general goods from unregistered vendor");
        }

        @Test
        @DisplayName("RCM disabled in settings should override all")
        void testRcmDisabledInSettings() {
            settings.setRcmEnabled(false);
            Vendor vendor = createVendor(null, "UNREGISTERED", "UNREGISTERED");

            boolean rcmApplicable = service.determineRcmApplicability(vendor, "goods_transport_agency", settings);

            assertFalse(rcmApplicable, "RCM should be false when disabled in settings");
        }

        @Test
        @DisplayName("RCM purchase should have correct GSTR-3B reporting class")
        void testRcmGstr3bReportingClass() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-003", new BigDecimal("10000"),
                    new BigDecimal("1800"), true); // reverseCharge = true
            invoice.setRcmApplicable(true);
            invoice.setItcEligible(true);

            String reportClass = service.getGstr3bReportingClass(invoice);

            assertEquals("RCM", reportClass, "RCM purchase should be reported in 3.1(d) isup_rev");
        }

        @Test
        @DisplayName("RCM tax payable should be calculated correctly")
        void testRcmTaxPayableCalculation() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-003", new BigDecimal("10000"),
                    new BigDecimal("1800"), true);
            invoice.setCgstAmount(new BigDecimal("900"));
            invoice.setSgstAmount(new BigDecimal("900"));

            BigDecimal rcmTax = service.calculateRcmTaxPayable(invoice);

            assertEquals(new BigDecimal("1800"), rcmTax, "RCM tax = CGST + SGST");
        }

        @Test
        @DisplayName("RCM purchase from registered vendor for security services")
        void testRcmRegisteredVendorSecurity() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            boolean rcmApplicable = service.determineRcmApplicability(vendor, "security_services", settings);

            assertTrue(rcmApplicable, "RCM should apply for security services even from registered vendor");
        }
    }

    // ======================================================
    // SCENARIO 4: Composition Vendor → No ITC
    // ======================================================
    @Nested
    @DisplayName("Scenario 4: Composition Vendor - No ITC")
    class CompositionVendorCase {

        @Test
        @DisplayName("Composition vendor should block ITC")
        void testCompositionVendorItcBlocked() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "COMPOSITION", "COMPOSITION");

            boolean itcEligible = service.determineItcEligibility(vendor, false);

            assertFalse(itcEligible, "ITC should be BLOCKED for composition dealer");
            assertEquals("COMPOSITION", service.resolveVendorType(vendor));
            assertTrue(service.getItcBlockedReason(vendor).contains("Composition"),
                    "Block reason should mention composition");
        }

        @Test
        @DisplayName("Composition vendor is NOT treated as registered for ITC")
        void testCompositionNotRegistered() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "COMPOSITION", "COMPOSITION");

            assertFalse(service.isVendorRegistered(vendor),
                    "Composition dealer should NOT be considered registered for ITC purposes");
            assertTrue(service.isCompositionVendor(vendor));
        }

        @Test
        @DisplayName("Purchase from composition vendor should have ITC blocked")
        void testPurchaseFromCompositionVendor() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-004", new BigDecimal("10000"),
                    new BigDecimal("0"), false); // Composition doesn't charge tax
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "COMPOSITION", "COMPOSITION");

            service.applyComplianceDefaults(invoice, vendor, settings);

            assertFalse(invoice.isItcEligible(), "ITC must NOT be eligible for composition vendor");
            assertEquals("INELIGIBLE", invoice.getItcEligibility());
            assertNotNull(invoice.getItcBlockedReason());
            assertEquals("COMPOSITION", invoice.getVendorTypeAtEntry());
        }

        @Test
        @DisplayName("Composition vendor invoice treated as tax-inclusive expense")
        void testCompositionTaxInclusiveExpense() {
            PurchaseInvoice invoice = createPurchaseInvoice("PUR-004", new BigDecimal("10000"),
                    new BigDecimal("0"), false);
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "COMPOSITION", "COMPOSITION");

            service.applyComplianceDefaults(invoice, vendor, settings);

            // No tax charged by composition dealer
            assertEquals(BigDecimal.ZERO, invoice.getTaxAmount(),
                    "Composition dealer doesn't charge separate tax");
            assertFalse(invoice.isItcEligible(), "No ITC available");
        }
    }

    // ======================================================
    // SCENARIO 5: B2C Sales → Appears in B2CS
    // ======================================================
    @Nested
    @DisplayName("Scenario 5: B2C Sales Classification")
    class B2cSalesClassification {

        @Test
        @DisplayName("Intra-state B2C always goes to B2CS regardless of amount")
        void testIntraStateB2cAlwaysB2cs() {
            BigDecimal highValue = new BigDecimal("500000");
            String posStateCode = "19"; // Same as company state
            String companyStateCode = "19";

            boolean isB2cl = service.isB2cl(highValue, posStateCode, companyStateCode, LocalDate.now());

            assertFalse(isB2cl, "Intra-state B2C should always be B2CS, never B2CL");
        }

        @Test
        @DisplayName("Interstate B2C below threshold goes to B2CS")
        void testInterStateB2cBelowThreshold() {
            BigDecimal lowValue = new BigDecimal("50000");
            String posStateCode = "27"; // Maharashtra (different from WB 19)
            String companyStateCode = "19";

            boolean isB2cl = service.isB2cl(lowValue, posStateCode, companyStateCode, LocalDate.now());

            assertFalse(isB2cl, "Interstate B2C below threshold should be B2CS");
        }

        @Test
        @DisplayName("Interstate B2C above threshold goes to B2CL (post Aug 2024)")
        void testInterStateB2cAboveThresholdNew() {
            BigDecimal highValue = new BigDecimal("200000");
            String posStateCode = "27";
            String companyStateCode = "19";
            LocalDate invoiceDate = LocalDate.of(2025, 1, 15);

            boolean isB2cl = service.isB2cl(highValue, posStateCode, companyStateCode, invoiceDate);

            assertTrue(isB2cl, "Interstate B2C above ₹1L (post Aug 2024) should be B2CL");
        }

        @Test
        @DisplayName("Interstate B2C above old threshold goes to B2CL (pre Aug 2024)")
        void testInterStateB2cAboveThresholdOld() {
            BigDecimal highValue = new BigDecimal("300000");
            String posStateCode = "27";
            String companyStateCode = "19";
            LocalDate invoiceDate = LocalDate.of(2024, 6, 15);

            boolean isB2cl = service.isB2cl(highValue, posStateCode, companyStateCode, invoiceDate);

            assertTrue(isB2cl, "Interstate B2C above ₹2.5L (pre Aug 2024) should be B2CL");
        }

        @Test
        @DisplayName("Interstate B2C between ₹1L-₹2.5L after Aug 2024 goes to B2CL")
        void testInterStateB2cBetweenThresholds() {
            BigDecimal midValue = new BigDecimal("150000");
            String posStateCode = "27";
            String companyStateCode = "19";
            LocalDate invoiceDate = LocalDate.of(2025, 3, 1);

            boolean isB2cl = service.isB2cl(midValue, posStateCode, companyStateCode, invoiceDate);

            assertTrue(isB2cl, "Interstate B2C between ₹1L-₹2.5L after Aug 2024 should be B2CL");
        }
    }

    // ======================================================
    // SCENARIO 6: GST Disabled → No GST Flow
    // ======================================================
    @Nested
    @DisplayName("Scenario 6: GST Disabled - No GST Flow")
    class GstDisabledCase {

        @Test
        @DisplayName("GST disabled should bypass all GST logic")
        void testGstDisabledBypassesAllLogic() {
            settings.setGstRegistered(false);
            settings.setGstModeEnabled(false);

            assertFalse(service.isGstEnabled(settings), "GST should be disabled");

            PurchaseInvoice invoice = createPurchaseInvoice("PUR-005", new BigDecimal("10000"),
                    new BigDecimal("0"), false);
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            service.applyComplianceDefaults(invoice, vendor, settings);

            assertFalse(invoice.isGstApplicable(), "GST should NOT be applicable when disabled");
            assertFalse(invoice.isReverseCharge(), "No RCM when GST disabled");
            assertEquals("INELIGIBLE", invoice.getItcEligibility(), "ITC should be INELIGIBLE when GST disabled");
        }

        @Test
        @DisplayName("GST disabled but vendor is registered → still bypass")
        void testGstDisabledRegisteredVendor() {
            settings.setGstRegistered(false);
            settings.setGstModeEnabled(false);

            PurchaseInvoice invoice = createPurchaseInvoice("PUR-006", new BigDecimal("10000"),
                    new BigDecimal("0"), false);
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            service.applyComplianceDefaults(invoice, vendor, settings);

            assertFalse(invoice.isGstApplicable(), "GST should be bypassed regardless of vendor status");
        }

        @Test
        @DisplayName("GST disabled → isGstEnabled returns false")
        void testIsGstEnabledReturnsFalse() {
            settings.setGstRegistered(true);
            settings.setGstModeEnabled(false);

            assertFalse(service.isGstEnabled(settings),
                    "GST mode disabled should return false even if registered");
        }

        @Test
        @DisplayName("GST disabled → settings null should default to enabled")
        void testNullSettingsDefaultsToEnabled() {
            assertTrue(service.isGstEnabled(null),
                    "Null settings should default to GST enabled (safe default)");
        }
    }

    // ======================================================
    // ADDITIONAL EDGE CASES
    // ======================================================
    @Nested
    @DisplayName("Edge Cases and Boundary Conditions")
    class EdgeCases {

        @Test
        @DisplayName("Null vendor should be treated as unregistered")
        void testNullVendorTreatedAsUnregistered() {
            boolean itcEligible = service.determineItcEligibility(null, false);

            assertFalse(itcEligible, "Null vendor should block ITC (treated as unregistered)");
            assertEquals("UNREGISTERED", service.resolveVendorType(null));
        }

        @Test
        @DisplayName("Vendor type derived from GSTIN when registration type is empty")
        void testVendorTypeDerivedFromGstin() {
            Vendor vendor = new Vendor();
            vendor.setGstNo("27ABCDE1234F1Z5");
            vendor.setGstRegistrationType("");

            String vendorType = service.resolveVendorType(vendor);

            assertEquals("REGULAR", vendorType, "Should derive REGULAR from valid GSTIN");
        }

        @Test
        @DisplayName("Vendor type derived as UNREGISTERED when GSTIN is null")
        void testVendorTypeDerivedAsUnregistered() {
            Vendor vendor = new Vendor();
            vendor.setGstNo(null);
            vendor.setGstRegistrationType("");

            String vendorType = service.resolveVendorType(vendor);

            assertEquals("UNREGISTERED", vendorType, "Should derive UNREGISTERED from null GSTIN");
        }

        @Test
        @DisplayName("Consumer vendor type blocks ITC")
        void testConsumerVendorBlocksItc() {
            Vendor vendor = createVendor(null, "CONSUMER", "CONSUMER");

            boolean itcEligible = service.determineItcEligibility(vendor, false);

            assertFalse(itcEligible, "Consumer vendor should block ITC");
            assertEquals("CONSUMER", service.resolveVendorType(vendor));
        }

        @Test
        @DisplayName("Multiple RCM categories should all trigger RCM")
        void testMultipleRcmCategories() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");
            String[] rcmCategories = {
                    "goods_transport_agency",
                    "security_services",
                    "legal_services",
                    "sponsorship",
                    "government_services",
                    "director_services",
                    "insurance_agent",
                    "recovery_agent",
                    "manpower_supply",
                    "rent_a_cab"
            };

            for (String category : rcmCategories) {
                boolean rcmApplicable = service.determineRcmApplicability(vendor, category, settings);
                assertTrue(rcmApplicable, "RCM should apply for category: " + category);
            }
        }

        @Test
        @DisplayName("Non-RCM category should not trigger RCM")
        void testNonRcmCategory() {
            Vendor vendor = createVendor("27ABCDE1234F1Z5", "REGISTERED", "REGULAR");

            boolean rcmApplicable = service.determineRcmApplicability(vendor, "regular_goods", settings);

            assertFalse(rcmApplicable, "RCM should NOT apply for regular goods");
        }
    }

    // ======================================================
    // HELPER METHODS
    // ======================================================

    private Vendor createVendor(String gstNo, String registrationType, String vendorType) {
        Vendor vendor = new Vendor();
        vendor.setId(1);
        vendor.setName("Test Vendor");
        vendor.setGstNo(gstNo);
        vendor.setGstRegistrationType(registrationType);
        vendor.setVendorType(vendorType);
        vendor.setStateCode("27");
        return vendor;
    }

    private PurchaseInvoice createPurchaseInvoice(String invoiceNo, BigDecimal totalAmount,
                                                   BigDecimal taxAmount, boolean reverseCharge) {
        PurchaseInvoice invoice = new PurchaseInvoice();
        invoice.setInvoiceNo(invoiceNo);
        invoice.setInvoiceDate(LocalDate.now());
        invoice.setTotalAmount(totalAmount);
        invoice.setTaxAmount(taxAmount);
        invoice.setCgstAmount(taxAmount.divide(BigDecimal.valueOf(2)));
        invoice.setSgstAmount(taxAmount.divide(BigDecimal.valueOf(2)));
        invoice.setIgstAmount(BigDecimal.ZERO);
        invoice.setNetAmount(totalAmount.add(taxAmount));
        invoice.setReverseCharge(reverseCharge);
        return invoice;
    }
}
