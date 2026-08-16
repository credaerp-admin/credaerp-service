package com.saitech.pos.service;

import com.saitech.pos.model.CompanySettings;
import com.saitech.pos.model.PurchaseInvoice;
import com.saitech.pos.model.PurchaseItem;
import com.saitech.pos.model.Vendor;
import com.saitech.pos.util.GstComplianceUtil;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

/**
 * Core GST compliance service for multi-vertical POS.
 *
 * Handles:
 * - ITC eligibility determination based on vendor type
 * - RCM (Reverse Charge Mechanism) applicability
 * - Composition dealer handling
 * - Unregistered vendor handling
 * - GST mode ON/OFF for non-GST businesses
 *
 * CA Rules enforced:
 * 1. Unregistered vendor → No ITC, may trigger RCM
 * 2. Composition dealer → No ITC, treat as tax-inclusive expense
 * 3. RCM applicable → Tax payable by buyer, reported in GSTR-3B 3.1(d)
 * 4. GST disabled → Bypass all GST logic
 */
public class GstComplianceService {

    private static final Logger logger = LoggerFactory.getLogger(GstComplianceService.class);

    // RCM-applicable categories under GST Notification
    // Ref: Notification No. 13/2017-Central Tax (Rate) & subsequent amendments
    private static final Set<String> RCM_CATEGORIES = Set.of(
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
    );

    // Vendors below annual turnover threshold can be unregistered
    // If they cross ₹20L/₹40L threshold, mandatory registration
    private static final BigDecimal ANNUAL_THRESHOLD = new BigDecimal("4000000");

    // ======================================================
    // VENDOR TYPE RESOLUTION
    // ======================================================

    /**
     * Resolves vendor type based on GSTIN and registration type.
     * Returns one of: REGULAR, COMPOSITION, UNREGISTERED, SEZ, CONSUMER
     */
    public String resolveVendorType(Vendor vendor) {
        if (vendor == null) {
            return "UNREGISTERED";
        }

        String gstin = GstComplianceUtil.normalizeGstin(vendor.getGstNo());
        String existingType = vendor.getGstRegistrationType();

        // If already classified, respect it
        if (existingType != null && !existingType.trim().isEmpty()) {
            switch (existingType.toUpperCase()) {
                case "COMPOSITION": return "COMPOSITION";
                case "SEZ": return "SEZ";
                case "CONSUMER": return "CONSUMER";
                case "REGISTERED": return "REGULAR";
            }
        }

        // Derive from GSTIN
        if (gstin.isEmpty()) {
            return "UNREGISTERED";
        }

        return "REGULAR";
    }

    /**
     * Checks if vendor is registered (has valid GSTIN and is not composition/consumer).
     */
    public boolean isVendorRegistered(Vendor vendor) {
        String type = resolveVendorType(vendor);
        return "REGULAR".equals(type) || "SEZ".equals(type);
    }

    /**
     * Checks if vendor is a composition dealer.
     */
    public boolean isCompositionVendor(Vendor vendor) {
        return "COMPOSITION".equals(resolveVendorType(vendor));
    }

    // ======================================================
    // ITC ELIGIBILITY
    // ======================================================

    /**
     * Determines ITC eligibility for a purchase invoice.
     *
     * Rules:
     * - Unregistered vendor → ITC = NOT ALLOWED
     * - Composition vendor → ITC = NOT ALLOWED
     * - RCM applicable → ITC = ALLOWED (after paying RCM tax)
     * - Regular vendor → ITC = ALLOWED
     */
    public boolean determineItcEligibility(Vendor vendor, boolean rcmApplicable) {
        String vendorType = resolveVendorType(vendor);

        if ("UNREGISTERED".equals(vendorType)) {
            logItcDecision(vendor, false, "Vendor unregistered → ITC BLOCKED");
            return false;
        }

        if ("COMPOSITION".equals(vendorType)) {
            logItcDecision(vendor, false, "Composition dealer → ITC BLOCKED (Section 16(2)(c))");
            return false;
        }

        if ("CONSUMER".equals(vendorType)) {
            logItcDecision(vendor, false, "Consumer/end-user → ITC BLOCKED");
            return false;
        }

        if (rcmApplicable) {
            logItcDecision(vendor, true, "RCM applicable → ITC ALLOWED after RCM tax payment");
            return true;
        }

        logItcDecision(vendor, true, "Regular registered vendor → ITC ALLOWED");
        return true;
    }

    /**
     * Returns the reason why ITC is blocked.
     */
    public String getItcBlockedReason(Vendor vendor) {
        String vendorType = resolveVendorType(vendor);

        switch (vendorType) {
            case "UNREGISTERED":
                return "Vendor unregistered - no valid GSTIN";
            case "COMPOSITION":
                return "Composition dealer - ITC not allowed u/s 16(2)(c)";
            case "CONSUMER":
                return "Consumer/end-user purchase - no ITC";
            default:
                return null;
        }
    }

    // ======================================================
    // RCM (REVERSE CHARGE MECHANISM)
    // ======================================================

    /**
     * Determines if RCM applies to a purchase.
     *
     * RCM applies when:
     * 1. Purchasing from unregistered vendor AND category is in RCM list
     * 2. Specific notified categories (goods transport, legal, security, etc.)
     *
     * Note: For unregistered vendors, RCM is generally NOT applicable post-2020
     * notification unless specific category applies.
     */
    public boolean determineRcmApplicability(Vendor vendor, String purchaseCategory, CompanySettings settings) {
        if (settings != null && !settings.isRcmEnabled()) {
            logger.debug("[GST DEBUG] RCM disabled in settings → RCM = false");
            return false;
        }

        String vendorType = resolveVendorType(vendor);
        boolean categoryApplies = purchaseCategory != null && RCM_CATEGORIES.contains(purchaseCategory);

        // Registered vendors → RCM only for specific categories
        if ("REGULAR".equals(vendorType)) {
            if (categoryApplies) {
                logger.info("[GST DEBUG] RCM applied: Regular vendor, category '{}' is RCM-notified", purchaseCategory);
            }
            return categoryApplies;
        }

        // Unregistered vendors → RCM generally NOT applicable post-2020
        // Exception: specific categories still require RCM
        if ("UNREGISTERED".equals(vendorType)) {
            if (categoryApplies) {
                logger.info("[GST DEBUG] RCM applied: Unregistered vendor, category '{}' is RCM-notified", purchaseCategory);
            } else {
                logger.debug("[GST DEBUG] Unregistered vendor, category '{}' NOT in RCM list → RCM = false", purchaseCategory);
            }
            return categoryApplies;
        }

        // Composition → RCM may apply for notified categories
        if ("COMPOSITION".equals(vendorType)) {
            if (categoryApplies) {
                logger.info("[GST DEBUG] RCM applied: Composition vendor, category '{}' is RCM-notified", purchaseCategory);
            }
            return categoryApplies;
        }

        return false;
    }

    /**
     * Calculates RCM tax payable.
     * RCM tax = CGST + SGST (or IGST) on the taxable value
     */
    public BigDecimal calculateRcmTaxPayable(PurchaseInvoice invoice) {
        if (invoice == null || !invoice.isReverseCharge()) {
            return BigDecimal.ZERO;
        }

        BigDecimal cgst = invoice.getCgstAmount() != null ? invoice.getCgstAmount() : BigDecimal.ZERO;
        BigDecimal sgst = invoice.getSgstAmount() != null ? invoice.getSgstAmount() : BigDecimal.ZERO;
        BigDecimal igst = invoice.getIgstAmount() != null ? invoice.getIgstAmount() : BigDecimal.ZERO;

        return cgst.add(sgst).add(igst);
    }

    // ======================================================
    // GST MODE TOGGLE
    // ======================================================

    /**
     * Checks if GST is enabled for this business.
     * If GST is disabled, no tax calculation or filing should occur.
     */
    public boolean isGstEnabled(CompanySettings settings) {
        if (settings == null) {
            return true; // Default to enabled
        }
        // GST is active if mode is explicitly enabled, OR if the company is registered,
        // OR if the company has a GSTIN configured. The previous AND logic silently
        // killed ITC when only one flag was set (common misconfiguration).
        boolean hasGstin = settings.getGstin() != null && !settings.getGstin().trim().isEmpty();
        boolean enabled = settings.isGstModeEnabled() || settings.isGstRegistered() || hasGstin;
        logger.debug("[GST DEBUG] GST Mode: registered={}, mode_enabled={}, hasGstin={}, result={}",
                settings.isGstRegistered(), settings.isGstModeEnabled(), hasGstin, enabled);
        return enabled;
    }


    // ======================================================
    // PURCHASE INVOICE COMPLIANCE SETUP
    // ======================================================

    /**
     * Applies all GST compliance defaults to a purchase invoice before saving.
     * This is the central method called during purchase entry.
     */
    public void applyComplianceDefaults(PurchaseInvoice invoice, Vendor vendor, CompanySettings settings) {
        boolean gstEnabled = isGstEnabled(settings);

        // If GST disabled → bypass all GST logic
        if (!gstEnabled) {
            invoice.setGstApplicable(false);
            invoice.setReverseCharge(false);
            invoice.setItcEligibility("INELIGIBLE");
            logger.info("[GST DEBUG] GST disabled → bypassing all GST logic for invoice");
            return;
        }

        // Resolve vendor type
        String vendorType = resolveVendorType(vendor);

        // Snapshot vendor details for audit
        if (vendor != null) {
            invoice.setVendorGstinAtEntry(GstComplianceUtil.normalizeGstin(vendor.getGstNo()));
            invoice.setVendorTypeAtEntry(vendorType);
        }

        // Determine RCM
        String purchaseCategory = invoice.getPurchaseCategory();
        boolean rcmApplicable = determineRcmApplicability(vendor, purchaseCategory, settings);
        invoice.setRcmApplicable(rcmApplicable);
        invoice.setReverseCharge(rcmApplicable);

        // Set GST applicability based on vendor registry or RCM
        boolean gstApplicable = isVendorRegistered(vendor) || rcmApplicable;
        invoice.setGstApplicable(gstApplicable);

        // Calculate RCM tax payable
        if (rcmApplicable) {
            BigDecimal rcmTax = calculateRcmTaxPayable(invoice);
            invoice.setRcmTaxPayable(rcmTax);
        }

        // Determine ITC eligibility
        boolean itcEligible = determineItcEligibility(vendor, rcmApplicable);
        invoice.setItcEligible(itcEligible);
        invoice.setItcEligibility(itcEligible ? "ELIGIBLE" : "INELIGIBLE");

        // Set ITC blocked reason if applicable
        if (!itcEligible) {
            invoice.setItcBlockedReason(getItcBlockedReason(vendor));
        }

        // Apply ITC eligibility to individual items
        if (invoice.getItems() != null) {
            for (PurchaseItem item : invoice.getItems()) {
                if (item.getItcEligibility() == null || item.getItcEligibility().isEmpty() || "ELIGIBLE".equals(item.getItcEligibility())) {
                    if (rcmApplicable) {
                        item.setItcEligibility("RCM");
                    } else if (!itcEligible) {
                        item.setItcEligibility("INELIGIBLE");
                    } else {
                        item.setItcEligibility("ELIGIBLE");
                    }
                }
                if (!itcEligible) {
                    item.setBlockedReason(getItcBlockedReason(vendor));
                }
            }
        }

        logFullComplianceDecision(invoice, vendor, vendorType, rcmApplicable, itcEligible);
    }

    // ======================================================
    // GSTR-3B REPORTING CLASSIFICATION
    // ======================================================

    /**
     * Returns the GSTR-3B table code where this purchase should be reported.
     *
     * Mapping:
     * - Normal ITC-eligible purchase → 4(A)(5) - itc_avl
     * - RCM purchase → 3.1(d) - isup_rev (and 4(A)(3) for ITC)
     * - ITC blocked → 4(D) - itc_inelg
     */
    public String getGstr3bReportingClass(PurchaseInvoice invoice) {
        if (invoice == null) return "UNKNOWN";

        boolean rcm = invoice.isReverseCharge() || invoice.isRcmApplicable();
        String itcStatus = invoice.getItcEligibility() != null ? invoice.getItcEligibility() : "ELIGIBLE";

        if (rcm) {
            return "RCM"; // Reported in 3.1(d) isup_rev
        }

        switch (itcStatus) {
            case "ELIGIBLE":
                return "ITC_AVAILABLE"; // Reported in 4(A)(5) itc_avl
            case "INELIGIBLE":
            case "BLOCKED":
                return "ITC_INELIGIBLE"; // Reported in 4(D) itc_inelg
            case "REVERSED":
                return "ITC_REVERSED"; // Reported in 4(B) itc_rev
            default:
                return "ITC_AVAILABLE";
        }
    }

    // ======================================================
    // B2CS vs B2CL CLASSIFICATION (for sales)
    // ======================================================

    /**
     * Classifies a B2C sale as B2CS (small) or B2CL (large interstate).
     *
     * Rule: Interstate B2C > ₹2.5L → B2CL, else B2CS
     * Note: Threshold reduced from ₹2.5L to ₹1L from Aug 2024
     */
    public boolean isB2cl(BigDecimal invoiceValue, String placeOfSupplyStateCode,
                          String companyStateCode, LocalDate invoiceDate) {
        if (invoiceValue == null) return false;

        // Check if interstate. Guard against null state codes (e.g. unregistered customer or
        // incomplete company profile). Null → treated as same state (intra-state) → B2CS.
        if (placeOfSupplyStateCode == null || companyStateCode == null) {
            logger.debug("[GST DEBUG] B2C classification: one or both state codes null → defaulting to B2CS (intra-state)");
            return false;
        }
        boolean isInterstate = !placeOfSupplyStateCode.equals(companyStateCode);
        if (!isInterstate) {
            return false; // Intra-state B2C always goes to B2CS
        }

        // Interstate threshold check
        BigDecimal threshold = getB2clThreshold(invoiceDate);
        boolean exceeds = invoiceValue.compareTo(threshold) > 0;

        logger.debug("[GST DEBUG] B2C classification: interstate=true, value={}, threshold={}, result={}",
                invoiceValue, threshold, exceeds ? "B2CL" : "B2CS");

        return exceeds;
    }

    private BigDecimal getB2clThreshold(LocalDate invoiceDate) {
        LocalDate thresholdChangeDate = LocalDate.of(2024, 8, 1);
        // FIX T-1: Both isAfter() and isEqual() must be guarded by the null check.
        // Prior code: (invoiceDate != null && invoiceDate.isAfter(...)) || invoiceDate.isEqual(...)
        // caused NPE when invoiceDate was null because isEqual() ran outside the guard.
        if (invoiceDate != null && !invoiceDate.isBefore(thresholdChangeDate)) {
            // invoiceDate >= thresholdChangeDate (i.e., on or after Aug 1 2024)
            return new BigDecimal("100000"); // ₹1L threshold (Notification Aug 2024)
        }
        return new BigDecimal("250000"); // ₹2.5L threshold (pre-Aug 2024)
    }

    // ======================================================
    // LOGGING HELPERS
    // ======================================================

    private void logItcDecision(Vendor vendor, boolean eligible, String reason) {
        String vendorId = vendor != null ? String.valueOf(vendor.getId()) : "null";
        String vendorName = vendor != null ? vendor.getName() : "null";
        logger.info("[GST DEBUG] ITC Decision: vendor_id={}, vendor_name={}, eligible={}, reason={}",
                vendorId, vendorName, eligible, reason);
    }

    private void logFullComplianceDecision(PurchaseInvoice invoice, Vendor vendor,
                                           String vendorType, boolean rcmApplicable, boolean itcEligible) {
        String invNo = invoice != null ? invoice.getInvoiceNo() : "null";
        logger.info("[GST DEBUG] Compliance Decision: invoice={}, vendor_type={}, rcm={}, itc_eligible={}, " +
                        "gst_applicable={}, itc_blocked_reason={}",
                invNo, vendorType, rcmApplicable, itcEligible,
                invoice != null && invoice.isGstApplicable(),
                invoice != null ? invoice.getItcBlockedReason() : "null");
    }
}
