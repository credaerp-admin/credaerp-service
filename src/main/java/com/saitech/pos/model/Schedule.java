package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Schedule {
    private int id;
    private String name;
    private String description;
    private boolean prescriptionRequired;
    private String createdAt;
}