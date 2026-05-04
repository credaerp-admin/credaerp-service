package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Unit {
    private int id;
    private String unitCode;
    private String name;
    private String symbol;
    private String description;
    private boolean isLooseUnit;
    private boolean isPackingUnit;
    private String uqcCode;
    private String createdAt;
}