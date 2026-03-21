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
    private boolean loyaltyEnabled = true;
    private int loyaltyPointsPer100 = 1;
    private int loyaltyMinimumRedeemPoints = 100;
    private java.math.BigDecimal loyaltyValuePerPoint = java.math.BigDecimal.ONE;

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
}
