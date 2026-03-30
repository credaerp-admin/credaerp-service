package com.saitech.pos.model;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Model class for tracking items near or past expiry.
 * Used for managing expiry returns and stock reconciliation.
 */
public class ExpiryItem {
    private int batchId;
    private int itemId;
    private String itemName;
    private String batchNo;
    private LocalDate expiryDate;
    private int quantity;
    private BigDecimal mrp;
    private boolean selected;

    // Getters and Setters
    public int getBatchId() { return batchId; }
    public void setBatchId(int batchId) { this.batchId = batchId; }

    public int getItemId() { return itemId; }
    public void setItemId(int itemId) { this.itemId = itemId; }

    public String getItemName() { return itemName; }
    public void setItemName(String itemName) { this.itemName = itemName; }

    public String getBatchNo() { return batchNo; }
    public void setBatchNo(String batchNo) { this.batchNo = batchNo; }

    public LocalDate getExpiryDate() { return expiryDate; }
    public void setExpiryDate(LocalDate expiryDate) { this.expiryDate = expiryDate; }

    public int getQuantity() { return quantity; }
    public void setQuantity(int quantity) { this.quantity = quantity; }

    public BigDecimal getMrp() { return mrp; }
    public void setMrp(BigDecimal mrp) { this.mrp = mrp; }

    public boolean isSelected() { return selected; }
    public void setSelected(boolean selected) { this.selected = selected; }
}
