package com.saitech.pos.model;

import lombok.Data;
import lombok.NoArgsConstructor;
import java.math.BigDecimal;
import java.util.Map;

@Data
@NoArgsConstructor
public class DashboardStats {
    private int totalItems;
    private int lowStockItems;
    private BigDecimal todaySale;
    private BigDecimal todayPurchase;
    private BigDecimal monthSale;
    private BigDecimal monthPurchase;
    private BigDecimal cashInHand;
    private BigDecimal bankBalance;
    private int totalCustomers;
    private int totalVendors;
    private Map<String, BigDecimal> monthlySales;
    private Map<String, BigDecimal> paymentModeSplit;
    private int expiredItems;
    private int expiringSoonItems;
    private BigDecimal grossProfit;
    private BigDecimal expiryValueRisk;
    private int heldSalesCount;
    private BigDecimal heldSalesValue;
    private int advanceOrdersActive;  // Active (non-terminal) advance orders
    private int advanceOrdersReady;   // Orders in READY_FOR_PICKUP status
}