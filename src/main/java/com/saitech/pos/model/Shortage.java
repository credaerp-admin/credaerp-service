package com.saitech.pos.model;

import lombok.Data;
import java.time.LocalDateTime;

@Data
public class Shortage {
    private int id;
    private int itemId;
    /** Optional variant requested on the procurement plan. */
    private Integer variantId;
    private String itemName;
    private int vendorId;
    private String vendorName;
    private int requestedQty;
    private int fulfilledQty;
    private String orderRef;
    private LocalDateTime orderedAt;
    private LocalDateTime fulfilledAt;
    private Integer fulfilledPurchaseInvoiceId;
    private String status;
    private LocalDateTime createdAt;
}
