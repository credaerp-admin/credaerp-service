package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Vendor {
    private int id;
    private String name;
    private String legalName;
    private String contactPerson;
    private String phone;
    private String email;
    private String address;
    private String gstNo;
    private String stateCode;
    private String gstRegistrationType;
    private String vendorType;       // REGULAR, COMPOSITION, UNREGISTERED, SEZ, CONSUMER
    private boolean itcBlocked;      // True if composition or unregistered
    private String rcmApplicableCategories; // Comma-separated RCM categories
    private String registrationNo;
    private boolean isRegistered;
    private java.math.BigDecimal openingBalance;
    private java.math.BigDecimal outstandingBalance;
    private java.math.BigDecimal creditLimit;
    private java.math.BigDecimal compositionRate;
    private String createdAt;
}
