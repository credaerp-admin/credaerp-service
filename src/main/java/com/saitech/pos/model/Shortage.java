package com.saitech.pos.model;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Shortage {
    private int id;
    private int itemId;
    private String itemName;
    private int vendorId;
    private String vendorName;
    private int requestedQty;
    private String status;
    private LocalDateTime createdAt;
}
