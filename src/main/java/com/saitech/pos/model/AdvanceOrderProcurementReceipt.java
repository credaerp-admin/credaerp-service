package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;

import java.time.LocalDate;
import java.time.LocalDateTime;

@Data
@NoArgsConstructor
public class AdvanceOrderProcurementReceipt {
    private long id;
    private int advanceOrderId;
    private int advanceOrderItemId;
    private Integer shortageId;
    private Integer purchaseInvoiceId;
    private Integer batchId;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantityReceived;
    private Integer vendorId;
    private String vendorName;
    private LocalDateTime receivedAt;
}
