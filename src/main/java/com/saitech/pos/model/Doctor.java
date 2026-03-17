package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Doctor {
    private int id;
    private String name;
    private String specialization;
    private String registrationNo;
    private String phone;
    private String email;
    private String address;
    private String clinicName;
    private String createdAt;
}