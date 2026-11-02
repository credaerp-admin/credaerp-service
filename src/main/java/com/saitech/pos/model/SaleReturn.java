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
public class SaleReturn {
    private int id;
    private String returnNo;
    private int salesId;
    private String salesInvoiceNo;
    private int customerId;
    private String customerPhone;
    private LocalDateTime returnDate;
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private BigDecimal taxAmount = BigDecimal.ZERO;
    private BigDecimal cgstAmount = BigDecimal.ZERO;
    private BigDecimal sgstAmount = BigDecimal.ZERO;
    private BigDecimal igstAmount = BigDecimal.ZERO;
    private BigDecimal netAmount = BigDecimal.ZERO;
    private BigDecimal roundOff = BigDecimal.ZERO;
    private BigDecimal redeemableAmount = BigDecimal.ZERO;
    private String refundMode; // CASH, CREDIT_NOTE, UPI
    private BigDecimal refundAmount = BigDecimal.ZERO;
    private String creditStatus;
    private String reason;
    private int createdBy;
    private String createdByUsername;
    private List<SaleReturnItem> items;
}
