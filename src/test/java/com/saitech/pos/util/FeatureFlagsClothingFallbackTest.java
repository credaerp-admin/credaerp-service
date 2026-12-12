package com.saitech.pos.util;

import com.saitech.pos.model.BusinessProfile;
import com.saitech.pos.model.BusinessVertical;
import com.saitech.pos.model.DeliveryChallanItem;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Phase 8 hardening tests:
 * - Verifies FeatureFlags.initWithFallback(null, CLOTHING) resolves to CLOTHING (not PHARMACY)
 * - Verifies CLOTHING capabilities (Delivery Challan, Party Pricing) and pharmacy gates
 * - Verifies DeliveryChallanItem pending quantity calculation
 */
class FeatureFlagsClothingFallbackTest {

    @AfterEach
    void resetFlags() {
        FeatureFlags.initWithFallback(null, BusinessVertical.CLOTHING);
    }

    @Test
    void initWithFallback_nullProfile_usesClothingNotPharmacy() {
        FeatureFlags.initWithFallback(null, BusinessVertical.CLOTHING);

        assertEquals(BusinessVertical.CLOTHING, FeatureFlags.getVertical());
        assertFalse(FeatureFlags.isPharmacy(), "Null profile with CLOTHING fallback must not resolve to PHARMACY");
        assertTrue(Capabilities.supportsDeliveryChallan(), "CLOTHING vertical must support Delivery Challan");
        assertTrue(Capabilities.supportsPartyPricing(), "CLOTHING vertical must support Party Pricing");
        assertFalse(FeatureFlags.isDrugScheduleEnabled(), "CLOTHING vertical must disable pharmacy drug schedules");
        assertFalse(FeatureFlags.isDoctorEnabled(), "CLOTHING vertical must disable doctor master");
    }

    @Test
    void initWithFallback_nullProfileAndNullFallback_defaultsSafelyToClothing() {
        BusinessProfile emptyProfile = new BusinessProfile();
        emptyProfile.setVertical(null);

        FeatureFlags.initWithFallback(emptyProfile, null);

        assertEquals(BusinessVertical.CLOTHING, FeatureFlags.getVertical());
        assertFalse(FeatureFlags.isPharmacy());
    }

    @Test
    void deliveryChallanItem_getPendingQty_calculatesAndFloorsAtZero() {
        DeliveryChallanItem item = DeliveryChallanItem.builder()
                .qty(new BigDecimal("10"))
                .invoicedQty(new BigDecimal("4"))
                .returnedQty(new BigDecimal("2"))
                .build();
        assertEquals(0, new BigDecimal("4").compareTo(item.getPendingQty()));

        DeliveryChallanItem overSettled = DeliveryChallanItem.builder()
                .qty(new BigDecimal("5"))
                .invoicedQty(new BigDecimal("4"))
                .returnedQty(new BigDecimal("3"))
                .build();
        assertEquals(0, BigDecimal.ZERO.compareTo(overSettled.getPendingQty()));
    }
}
