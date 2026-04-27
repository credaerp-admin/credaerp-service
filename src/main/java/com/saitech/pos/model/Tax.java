package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class Tax {
    private int id;
    private String name;
    private BigDecimal percentage;
    private String taxType;
    private boolean isDefault;
    private String description;
    private String createdAt;
}
