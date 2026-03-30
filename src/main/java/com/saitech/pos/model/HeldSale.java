package com.saitech.pos.model;

import lombok.Data;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Data
public class HeldSale {
    private int id;
    private String holdNo;
    private int customerId;
    private String customerName;
    private String customerPhone;
    private String doctorName;
    private String paymentMode;
    private String appliedCreditNoteNo;
    private BigDecimal appliedCreditAmount = BigDecimal.ZERO;
    private List<SalePayment> payments = new ArrayList<>();
    private int itemCount;
    private BigDecimal totalAmount = BigDecimal.ZERO;
    private String notes;
    private int createdBy;
    private LocalDateTime heldAt;
    private List<SaleItem> items = new ArrayList<>();
}
