package com.saitech.pos.model;

/**
 * Immutable capability descriptor for a business vertical.
 *
 * <p>This keeps feature activation capability-driven instead of scattering
 * vertical-name checks across the codebase.</p>
 */
public final class BusinessCapabilities {
    private final boolean supportsVariants;
    private final boolean requiresBatchTracking;
    private final boolean requiresExpiryTracking;
    private final boolean supportsCustomerCreditLimit;
    private final boolean supportsPartyPricing;
    private final boolean supportsDeliveryChallan;
    private final boolean supportsDispatchAllocation;
    private final boolean supportsBillToShipTo;
    private final boolean supportsExchangeWorkflow;

    public BusinessCapabilities(
            boolean supportsVariants,
            boolean requiresBatchTracking,
            boolean requiresExpiryTracking,
            boolean supportsCustomerCreditLimit,
            boolean supportsPartyPricing,
            boolean supportsDeliveryChallan,
            boolean supportsDispatchAllocation,
            boolean supportsBillToShipTo,
            boolean supportsExchangeWorkflow) {
        this.supportsVariants = supportsVariants;
        this.requiresBatchTracking = requiresBatchTracking;
        this.requiresExpiryTracking = requiresExpiryTracking;
        this.supportsCustomerCreditLimit = supportsCustomerCreditLimit;
        this.supportsPartyPricing = supportsPartyPricing;
        this.supportsDeliveryChallan = supportsDeliveryChallan;
        this.supportsDispatchAllocation = supportsDispatchAllocation;
        this.supportsBillToShipTo = supportsBillToShipTo;
        this.supportsExchangeWorkflow = supportsExchangeWorkflow;
    }

    public boolean supportsVariants() {
        return supportsVariants;
    }

    public boolean requiresBatchTracking() {
        return requiresBatchTracking;
    }

    public boolean requiresExpiryTracking() {
        return requiresExpiryTracking;
    }

    public boolean supportsCustomerCreditLimit() {
        return supportsCustomerCreditLimit;
    }

    public boolean supportsPartyPricing() {
        return supportsPartyPricing;
    }

    public boolean supportsDeliveryChallan() {
        return supportsDeliveryChallan;
    }

    public boolean supportsDispatchAllocation() {
        return supportsDispatchAllocation;
    }

    public boolean supportsBillToShipTo() {
        return supportsBillToShipTo;
    }

    public boolean supportsExchangeWorkflow() {
        return supportsExchangeWorkflow;
    }
}
