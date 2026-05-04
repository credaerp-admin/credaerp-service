package com.saitech.pos.util;

import com.saitech.pos.model.BusinessCapabilities;
import com.saitech.pos.model.BusinessVertical;

/**
 * Central capability facade.
 *
 * <p>Use this instead of branching on vertical name where the decision is
 * really about behavior.</p>
 */
public final class Capabilities {
    private Capabilities() {
    }

    public static BusinessCapabilities current() {
        BusinessVertical vertical = FeatureFlags.getVertical();
        return vertical != null ? vertical.getCapabilities() : BusinessVertical.PHARMACY.getCapabilities();
    }

    public static boolean supportsVariants() {
        return current().supportsVariants();
    }

    public static boolean requiresBatchTracking() {
        return current().requiresBatchTracking();
    }

    public static boolean requiresExpiryTracking() {
        return current().requiresExpiryTracking();
    }

    public static boolean supportsCustomerCreditLimit() {
        return current().supportsCustomerCreditLimit();
    }

    public static boolean supportsPartyPricing() {
        return current().supportsPartyPricing();
    }

    public static boolean supportsDeliveryChallan() {
        return current().supportsDeliveryChallan();
    }

    public static boolean supportsDispatchAllocation() {
        return current().supportsDispatchAllocation();
    }

    public static boolean supportsBillToShipTo() {
        return current().supportsBillToShipTo();
    }

    public static boolean supportsExchangeWorkflow() {
        return current().supportsExchangeWorkflow();
    }
}
