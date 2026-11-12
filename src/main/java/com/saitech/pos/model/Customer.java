package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Customer {
    private int id;
    private String salutation;
    private String name;
    private String legalName;
    private String phone;
    private String email;
    private String address;
    private String pincode;
    private String doctorName;
    private String gstNo;
    private String stateCode;
    private String gstRegistrationType;
    private java.math.BigDecimal creditLimit;
    private java.math.BigDecimal creditBalance;
    private int loyaltyPoints;
    private java.math.BigDecimal currentBalance;
    private String createdAt;
}
