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
     * Get regulatory line for receipt
     */
    public String getRegulatoryLine() {
        StringBuilder sb = new StringBuilder();
        // Prefer dlNo1, fallback to drugLicenseNo
        String dl = dlNo1 != null ? dlNo1 : (drugLicenseNo != null ? "DL No: " + drugLicenseNo : null);
        String gst = gstin != null ? gstin : (gstNo != null ? "GSTIN: " + gstNo : null);
        if (dl != null) sb.append(dl);
        if (gst != null) {
            if (sb.length() > 0) sb.append("   ");
            sb.append(gst);
        }
        return sb.toString();
    }

    /**
     * Get FSSAI — prefers fssai field, falls back to fssaiNo
     */
    public String getEffectiveFssai() {
        return fssai != null ? fssai : (fssaiNo != null ? "FSSAI: " + fssaiNo : null);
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
