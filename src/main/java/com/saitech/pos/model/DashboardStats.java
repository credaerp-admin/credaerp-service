package com.saitech.pos.model;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Immutable data record for Dashboard statistics.
 * Optimized for Java 25 performance.
 */
public record DashboardStats(
    int totalItems,
    int lowStockItems,
    BigDecimal todaySale,
    BigDecimal todayPurchase,
    BigDecimal monthSale,
    BigDecimal monthPurchase,
    BigDecimal cashInHand,
    BigDecimal bankBalance,
    int totalCustomers,
    int totalVendors,
    Map<String, BigDecimal> monthlySales,
    Map<String, BigDecimal> paymentModeSplit,
    int expiredItems,
    int expiringSoonItems,
    BigDecimal grossProfit,
    BigDecimal expiryValueRisk,
    int heldSalesCount,
    BigDecimal heldSalesValue,
    int advanceOrdersActive,
    int advanceOrdersReady
) {
    /**
     * Default constructor for empty stats.
     */
    public DashboardStats() {
        this(0, 0, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, 
             BigDecimal.ZERO, BigDecimal.ZERO, 0, 0, Map.of(), Map.of(), 
             0, 0, BigDecimal.ZERO, BigDecimal.ZERO, 0, BigDecimal.ZERO, 0, 0);
    }
}