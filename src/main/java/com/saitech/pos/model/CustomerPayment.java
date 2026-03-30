package com.saitech.pos.model;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

public class CustomerPayment {
    private int id;
    private String receiptNo;
    private int customerId;
    private String customerName;
    private Integer salesInvoiceId;
    private String salesInvoiceNo;
    private LocalDate paymentDate;
    private BigDecimal amount = BigDecimal.ZERO;
    private String paymentMode;
    private String notes;
    private LocalDateTime createdAt;
    private int tenantId;

    public int getId() { return id; }
    public void setId(int id) { this.id = id; }

    public String getReceiptNo() { return receiptNo; }
    public void setReceiptNo(String receiptNo) { this.receiptNo = receiptNo; }

    public int getCustomerId() { return customerId; }
    public void setCustomerId(int customerId) { this.customerId = customerId; }

    public String getCustomerName() { return customerName; }
    public void setCustomerName(String customerName) { this.customerName = customerName; }

    public Integer getSalesInvoiceId() { return salesInvoiceId; }
    public void setSalesInvoiceId(Integer salesInvoiceId) { this.salesInvoiceId = salesInvoiceId; }

    public String getSalesInvoiceNo() { return salesInvoiceNo; }
    public void setSalesInvoiceNo(String salesInvoiceNo) { this.salesInvoiceNo = salesInvoiceNo; }

    public LocalDate getPaymentDate() { return paymentDate; }
    public void setPaymentDate(LocalDate paymentDate) { this.paymentDate = paymentDate; }

    public BigDecimal getAmount() { return amount; }
    public void setAmount(BigDecimal amount) { this.amount = amount; }

    public String getPaymentMode() { return paymentMode; }
    public void setPaymentMode(String paymentMode) { this.paymentMode = paymentMode; }

    public String getNotes() { return notes; }
    public void setNotes(String notes) { this.notes = notes; }

    public LocalDateTime getCreatedAt() { return createdAt; }
    public void setCreatedAt(LocalDateTime createdAt) { this.createdAt = createdAt; }

    public int getTenantId() { return tenantId; }
    public void setTenantId(int tenantId) { this.tenantId = tenantId; }
}
