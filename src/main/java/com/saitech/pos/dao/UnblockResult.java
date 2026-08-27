package com.saitech.pos.dao;

public class UnblockResult {
    public boolean success;
    public String orderNo;
    public String customerName;
    public int unblockedQty;
    public int aoId;
    public int aoiId;
    
    public UnblockResult(boolean success, String orderNo, String customerName, int unblockedQty) {
        this.success = success;
        this.orderNo = orderNo;
        this.customerName = customerName;
        this.unblockedQty = unblockedQty;
    }
}
