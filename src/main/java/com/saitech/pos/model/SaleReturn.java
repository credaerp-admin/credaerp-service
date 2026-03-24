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
    private LocalDateTime returnDate;
    private BigDecimal totalAmount;
    private BigDecimal taxAmount;
    private BigDecimal cgstAmount;
    private BigDecimal sgstAmount;
    private BigDecimal netAmount;
    private BigDecimal roundOff;
    private BigDecimal redeemableAmount;
    private String creditStatus;
    private String reason;
    private int createdBy;
    private List<SaleReturnItem> items;
}
