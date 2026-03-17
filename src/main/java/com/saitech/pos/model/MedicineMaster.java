package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class MedicineMaster {
    private int id;
    private String brandName;
    private String genericName;
    private String hsnCode;
    private String categoryName;
    private String manufacturerName;
    private String drugSchedule;
    
    @Override
    public String toString() {
        return (genericName != null ? genericName : "") + (brandName != null ? " (" + brandName + ")" : "");
    }
}
