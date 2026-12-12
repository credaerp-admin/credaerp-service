package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class CompanySettings {
    private int id;
    private String pharmacyName;
    private String businessVertical = "PHARMACY";
    private String address;
    private String city;
    private String state;
    private String pincode;
    private String phone;
    private String email;
    private String website;
    private String dlNo1;
    private String dlNo2;
    private String gstin;
    private String fssai;
    private String panNo;
    private String stateCode;
    private String logoPath;
    private String invoicePrefix;
    private String purchasePrefix;
    private String returnPrefix;
    private int financialYearStart;
    private String receiptFooter;
    private String termsConditions;
    private boolean gstRegistered;
    private String createdAt;
    private String updatedAt;

    // Printer Settings
    private String defaultPrinterName;
    private String paperSize; // e.g., "Thermal 80mm", "A4"
    /** AUTO, LANDSCAPE, or PORTRAIT; applies to PDF-backed hard-copy printing. */
    private String printOrientation = "AUTO";
    private int printFontSize = 11;
    private boolean silentPrint = false;
    private boolean printLogo = true;
    private boolean printGst = true;
    private boolean printLicense = true;
    private boolean printDoctor = true;

    // Integrated Payment Settings
    private boolean pedEnabled = false;
    private String pedProvider = "Manual";
    private String pedConnectionMode = "CLOUD"; // CLOUD or LOCAL
    private String pedIpAddress = "localhost";
    private String pedConfig;
    
    // PhonePe Cloud API Credentials
    private String phonepeMerchantId;
    private String phonepeTerminalId;
    private String phonepeSaltKey;
    private int phonepeSaltIndex = 1;

    // Backward-compatible fields used by existing CompanyProfileController & SettingsDAO
    private String addressLine1;
    private String addressLine2;
    private String mobile;
    private String gstNo;
    private String drugLicenseNo;
    private String fssaiNo;
    private String cinNo;
    private String footerMessage;
    private boolean showGstOnBill;
    private boolean showLicenseOnBill;
    private boolean loyaltyEnabled = false;
    private int loyaltyPointsPer100 = 1;
    private int loyaltyMinimumRedeemPoints = 100;
    private java.math.BigDecimal loyaltyValuePerPoint = java.math.BigDecimal.ONE;
    
    // E-Invoice
    private boolean eInvoiceEnabled = false;

    // Multi-vertical GST compliance
    private boolean gstModeEnabled = true;
    private boolean rcmEnabled = false;
    private boolean autoBlockCompositionItc = true;
    private boolean compositionScheme = false;
    /** GST filing scheme: MONTHLY | QRMP | COMPOSITION */
    private String gstFilingScheme = "MONTHLY";
    /** Previous FY aggregate turnover in INR — drives eligible scheme UI */
    private java.math.BigDecimal annualAggregateTurnover = java.math.BigDecimal.ZERO;
    
    // Inventory Valuation
    private String valuationMethod = "WEIGHTED_AVERAGE";

    // Gemini API Key for OCR
    private String geminiApiKey;
    private String geminiModel = "gemini-3.6-flash";
    private boolean whatsappEnabled = true;

    // Day Closure & Shift Management Enforcement (false = optional by default)
    private boolean dayClosureEnforced = false;

    // Apparel / Clothing Dynamic GST Slab Settings
    private boolean apparelGstSlabEnabled = true;
    private java.math.BigDecimal apparelSlabThreshold = new java.math.BigDecimal("2500.00");
    private java.math.BigDecimal apparelLowerTaxPercent = new java.math.BigDecimal("5.00");
    private java.math.BigDecimal apparelHigherTaxPercent = new java.math.BigDecimal("12.00");

    // Retail / Wholesale Clothing Registration Fields
    private String udyamNo;
    private String tradeLicenseNo;

    /**
     * Get formatted full address for invoice printing
     */
    public String getFullAddress() {
        StringBuilder sb = new StringBuilder();
        // Prefer the address field, fallback to addressLine1 + addressLine2
        if (address != null && !address.isEmpty()) {
            sb.append(address);
        } else {
            if (addressLine1 != null) sb.append(addressLine1);
            if (addressLine2 != null) sb.append(", ").append(addressLine2);
        }
        if (city != null) sb.append(", ").append(city);
        if (state != null) sb.append(", ").append(state);
        if (pincode != null) sb.append(" - ").append(pincode);
        return sb.toString();
    }

    /**
     * Get combined regulatory line for documents and reports.
     */
    public String getRegulatoryLine() {
        java.util.List<String> parts = new java.util.ArrayList<>();
        String gstinVal = getEffectiveGstin();
        if (gstinVal != null && !gstinVal.isBlank()) {
            parts.add("GSTIN: " + gstinVal);
        }
        String dl1 = getEffectiveDl();
        String dl2 = getEffectiveDl2();
        if (dl1 != null && !dl1.isBlank() && dl2 != null && !dl2.isBlank()) {
            parts.add("DL No.: " + dl1 + ", " + dl2);
        } else if (dl1 != null && !dl1.isBlank()) {
            parts.add("DL No.: " + dl1);
        } else if (dl2 != null && !dl2.isBlank()) {
            parts.add("DL No.: " + dl2);
        }
        String fssaiVal = getEffectiveFssai();
        if (fssaiVal != null && !fssaiVal.isBlank()) {
            parts.add("FSSAI: " + fssaiVal);
        }
        String panVal = getEffectivePan();
        if (panVal != null && !panVal.isBlank()) {
            parts.add("PAN: " + panVal);
        }
        String cinVal = getEffectiveCin();
        if (cinVal != null && !cinVal.isBlank()) {
            parts.add("CIN: " + cinVal);
        }
        return String.join("  |  ", parts);
    }

    /** GSTIN — strips any accidental "GSTIN:" prefix from the stored value. */
    public String getEffectiveGstin() {
        String raw = gstin != null ? gstin : gstNo;
        if (raw == null || raw.isBlank()) return null;
        return raw.replaceAll("(?i)^GSTIN\\s*:\\s*", "").trim();
    }

    /** Drug License — prefers dlNo1, then dlNo2, then legacy drugLicenseNo. Strips existing "DL" prefixes. */
    public String getEffectiveDl() {
        String raw = dlNo1 != null ? dlNo1 : (dlNo2 != null ? dlNo2 : drugLicenseNo);
        if (raw == null || raw.isBlank()) return null;
        return raw.replaceAll("(?i)^(DL\\s*(No\\.?)?\\s*:\\s*)", "").trim();
    }

    /** DL No. 2 for dual-license pharmacies. */
    public String getEffectiveDl2() {
        if (dlNo1 == null && dlNo2 == null) return null; // only relevant when dlNo1 exists
        if (dlNo2 == null || dlNo2.isBlank()) return null;
        return dlNo2.replaceAll("(?i)^(DL\\s*(No\\.?)?\\s*[2]?\\s*:\\s*)", "").trim();
    }

    /** FSSAI — strips any accidental "FSSAI:" prefix. */
    public String getEffectiveFssai() {
        String raw = fssai != null ? fssai : fssaiNo;
        if (raw == null || raw.isBlank()) return null;
        return raw.replaceAll("(?i)^FSSAI\\s*:\\s*", "").trim();
    }

    /** CIN — strips any accidental "CIN:" prefix. */
    public String getEffectiveCin() {
        if (cinNo == null || cinNo.isBlank()) return null;
        return cinNo.replaceAll("(?i)^CIN\\s*:\\s*", "").trim();
    }

    /** PAN — strips any accidental "PAN:" prefix. */
    public String getEffectivePan() {
        if (panNo == null || panNo.isBlank()) return null;
        return panNo.replaceAll("(?i)^PAN\\s*:\\s*", "").trim();
    }

    /**
     * Get effective receipt footer
     */
    public String getEffectiveFooter() {
        return receiptFooter != null ? receiptFooter : footerMessage;
    }

    /**
     * Get the business name (alias for pharmacyName for backward compatibility).
     */
    public String getBusinessName() {
        return pharmacyName;
    }

    /**
     * Set the business name (also sets pharmacyName for backward compatibility).
     */
    public void setBusinessName(String name) {
        this.pharmacyName = name;
    }

    public CompanySettings copy() {
        CompanySettings copy = new CompanySettings();
        copy.setId(id);
        copy.setPharmacyName(pharmacyName);
        copy.setBusinessVertical(businessVertical);
        copy.setAddress(address);
        copy.setCity(city);
        copy.setState(state);
        copy.setPincode(pincode);
        copy.setPhone(phone);
        copy.setEmail(email);
        copy.setWebsite(website);
        copy.setDlNo1(dlNo1);
        copy.setDlNo2(dlNo2);
        copy.setGstin(gstin);
        copy.setFssai(fssai);
        copy.setPanNo(panNo);
        copy.setStateCode(stateCode);
        copy.setLogoPath(logoPath);
        copy.setInvoicePrefix(invoicePrefix);
        copy.setPurchasePrefix(purchasePrefix);
        copy.setReturnPrefix(returnPrefix);
        copy.setFinancialYearStart(financialYearStart);
        copy.setReceiptFooter(receiptFooter);
        copy.setTermsConditions(termsConditions);
        copy.setGstRegistered(gstRegistered);
        copy.setCreatedAt(createdAt);
        copy.setUpdatedAt(updatedAt);
        copy.setDefaultPrinterName(defaultPrinterName);
        copy.setPaperSize(paperSize);
        copy.setPrintOrientation(printOrientation);
        copy.setPrintFontSize(printFontSize);
        copy.setSilentPrint(silentPrint);
        copy.setPrintLogo(printLogo);
        copy.setPrintGst(printGst);
        copy.setPrintLicense(printLicense);
        copy.setPrintDoctor(printDoctor);
        copy.setPedEnabled(pedEnabled);
        copy.setPedProvider(pedProvider);
        copy.setPedConnectionMode(pedConnectionMode);
        copy.setPedIpAddress(pedIpAddress);
        copy.setPedConfig(pedConfig);
        copy.setPhonepeMerchantId(phonepeMerchantId);
        copy.setPhonepeTerminalId(phonepeTerminalId);
        copy.setPhonepeSaltKey(phonepeSaltKey);
        copy.setPhonepeSaltIndex(phonepeSaltIndex);
        copy.setAddressLine1(addressLine1);
        copy.setAddressLine2(addressLine2);
        copy.setMobile(mobile);
        copy.setGstNo(gstNo);
        copy.setDrugLicenseNo(drugLicenseNo);
        copy.setFssaiNo(fssaiNo);
        copy.setCinNo(cinNo);
        copy.setFooterMessage(footerMessage);
        copy.setShowGstOnBill(showGstOnBill);
        copy.setShowLicenseOnBill(showLicenseOnBill);
        copy.setLoyaltyEnabled(loyaltyEnabled);
        copy.setLoyaltyPointsPer100(loyaltyPointsPer100);
        copy.setLoyaltyMinimumRedeemPoints(loyaltyMinimumRedeemPoints);
        copy.setLoyaltyValuePerPoint(loyaltyValuePerPoint);
        copy.setEInvoiceEnabled(eInvoiceEnabled);
        copy.setGstModeEnabled(gstModeEnabled);
        copy.setRcmEnabled(rcmEnabled);
        copy.setAutoBlockCompositionItc(autoBlockCompositionItc);
        copy.setCompositionScheme(compositionScheme);
        copy.setGstFilingScheme(gstFilingScheme);
        copy.setAnnualAggregateTurnover(annualAggregateTurnover);
        copy.setValuationMethod(valuationMethod);
        copy.setGeminiApiKey(geminiApiKey);
        copy.setGeminiModel(geminiModel);
        copy.setWhatsappEnabled(whatsappEnabled);
        copy.setApparelGstSlabEnabled(apparelGstSlabEnabled);
        copy.setApparelSlabThreshold(apparelSlabThreshold);
        copy.setApparelLowerTaxPercent(apparelLowerTaxPercent);
        copy.setApparelHigherTaxPercent(apparelHigherTaxPercent);
        copy.setUdyamNo(udyamNo);
        copy.setTradeLicenseNo(tradeLicenseNo);
        return copy;
    }

    public String getGstFilingScheme() { return gstFilingScheme; }
    public void setGstFilingScheme(String gstFilingScheme) {
        this.gstFilingScheme = (gstFilingScheme != null) ? gstFilingScheme : "MONTHLY";
    }

    public java.math.BigDecimal getAnnualAggregateTurnover() { return annualAggregateTurnover; }
    public void setAnnualAggregateTurnover(java.math.BigDecimal annualAggregateTurnover) {
        this.annualAggregateTurnover = (annualAggregateTurnover != null) ? annualAggregateTurnover : java.math.BigDecimal.ZERO;
    }

    public boolean isCompositionScheme() { return compositionScheme; }
    public void setCompositionScheme(boolean compositionScheme) { this.compositionScheme = compositionScheme; }
}
