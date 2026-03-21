package com.saitech.pos.model;

import lombok.AllArgsConstructor;
import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

@Data
@NoArgsConstructor
@AllArgsConstructor
public class PurchaseReturn {
    private int id;
    private String returnNo;
    private int purchaseId;
    private int vendorId;
    private String vendorName;
    private LocalDateTime returnDate;
    private BigDecimal totalAmount;
    private BigDecimal taxAmount;
    private BigDecimal netAmount;
    private String reason;
    private int createdBy;
    private List<PurchaseReturnItem> items;
    private boolean updateInventory = true; // Default to true for physical returns
}
