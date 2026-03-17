package com.saitech.pos.model;

import lombok.Data;

@Data
public class DrugSchedule {
    private int id;
    private String name;
    private String warningMessage;
    private boolean isActive;
}
